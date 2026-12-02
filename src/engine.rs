//! Loads and serves the speech-to-text engine (transcribe.cpp, GGUF models).
//!
//! The engine is a process-wide singleton behind `Arc<Mutex<..>>`: a
//! transcribe.cpp session may only be used by one thread at a time, which the
//! mutex guarantees. Model selection is read from marker files in filesDir
//! (written by `ModelsActivity`): an imported GGUF if one is selected, the
//! bundled model otherwise — with the bundled model as fallback if the
//! imported one fails to load.

use once_cell::sync::Lazy;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Condvar, Mutex};

use jni::objects::JObject;
use jni::JNIEnv;

use crate::assets;
use crate::jni_util::JvmGlobalRef;

/// File in filesDir naming the imported GGUF (a file under `models/`) to use
/// instead of the bundled model. Absent or empty = bundled model.
const ACTIVE_MODEL_FILE: &str = "active_model";
/// File in filesDir with an optional language hint — a locale like `en-US`
/// or `auto`. Absent or empty = let the model autodetect.
const MODEL_LANGUAGE_FILE: &str = "model_language";
/// File in filesDir with the audio language the user pinned for the live
/// subtitle surface (`auto` = automatic). Deliberately separate from
/// `model_language`: pinning Chinese captions must not switch the voice
/// keyboard to Chinese. Only the subtitle run path reads it.
const SUBTITLE_SOURCE_LANGUAGE_FILE: &str = "subtitle_source_language";
/// File in filesDir with the device's BCP-47 locale, written by `App` on first
/// run. Used as the language hint when the user's choice is automatic but the
/// active model has no native language detection (Canary-family models): that
/// preserves the old "transcribe in the phone's system language" default.
/// Models with native detection (Nemotron) just auto-detect instead.
const DEVICE_LANGUAGE_FILE: &str = "device_language";
/// Marker file in filesDir: when present, models that support translation
/// (e.g. Whisper) translate speech to English instead of transcribing it.
/// Ignored by models without translation support.
const MODEL_TRANSLATE_FILE: &str = "model_translate";
/// Optional file in filesDir with the CPU thread count for inference.
/// Absent/invalid/0 = default (all cores).
const MODEL_THREADS_FILE: &str = "model_threads";
/// Optional file in filesDir with the cache-aware streaming chunk selector
/// (Nemotron-family models): one of {13, 6, 1, 0}, mapping to chunk sizes
/// {1.12 s, 560 ms, 160 ms, 80 ms} (chunk = (right + 1) × 80 ms at the
/// 80 ms encoder frame rate). Absent/invalid = 13, the model's
/// max-accuracy default. Lower values trade a little WER for substantially
/// earlier and livelier partial hypotheses on slow devices.
const STREAM_CONTEXT_RIGHT_FILE: &str = "stream_context_right";
/// Optional file in filesDir with the hardware acceleration backend selection
/// ("cpu", "npu", "gpu"). Absent/invalid = "cpu" (ARM NEON + dotprod + fp16).
const HARDWARE_BACKEND_FILE: &str = "hardware_backend";

/// Longest audio passed to the model in one run (60 s). Offline conformer
/// models use full self-attention, whose cost grows quadratically with input
/// length — an unbounded shared audio file would exhaust memory on a phone.
/// Longer input is split at quiet points and the texts joined.
const MAX_RUN_SAMPLES: usize = 60 * 16_000;
/// When splitting, search this far back from the hard boundary for the
/// quietest point so words aren't cut mid-syllable.
const SPLIT_SEARCH_SAMPLES: usize = 10 * 16_000;
/// How often the streaming run drains the caller's audio buffer (~80 ms).
/// Optimized to match the native 80 ms frame rate of streaming encoder models
/// (Nemotron-family) for instantaneous partial hypothesis response.
const STREAM_TICK_MS: u64 = 80;

/// Commands fed to an active streaming run (see [`Engine::run_stream`]).
pub enum StreamCmd {
    /// End of input: flush the stream and return the final text.
    Stop,
    /// Abandon the stream and deliver nothing.
    Cancel,
}

/// A loaded transcribe.cpp session plus the options applied to every run.
pub struct Engine {
    session: transcribe_cpp::Session,
    language: Option<String>,
    /// Device-locale fallback hint for models without native language
    /// detection when the user's hint is automatic/absent (Canary-family).
    device_lang: Option<String>,
    task: transcribe_cpp::Task,
    /// Family-specific decode options attached to every run; `None` for
    /// models that don't take the whisper run extension.
    run_ext: Option<transcribe_cpp::RunExtension>,
    /// Family-specific streaming extension, set when the loaded model
    /// supports native cache-aware streaming (e.g. Nemotron 3.5 ASR).
    stream_ext: Option<transcribe_cpp::StreamExtension>,
    /// Whether the loaded model supports native streaming (GGUF KV).
    supports_streaming: bool,
    /// Whether the loaded model has native language detection (GGUF KV).
    native_lang_detect: bool,
    /// Cache-aware streaming chunk selector (Nemotron-family), from the
    /// `stream_context_right` marker. `Some(13)` (default) is the model's
    /// max-accuracy entry; smaller values trade WER for partial-latency.
    stream_ctx_right: Option<i32>,
    /// Status reported once loading succeeded; carries a warning when the
    /// translate setting can't do what the user expects with this model.
    ready_status: &'static str,
    /// Path of the `model_language` hint file, re-read on every run so a
    /// language change applies to the voice keyboard too,
    /// without a manual model reload.
    lang_file: PathBuf,
}

/// Which surface drives a streaming run.
#[derive(Clone, Copy, PartialEq, Eq)]
enum StreamSurface {
    /// Dictation surfaces (IME, popup, SpeechRecognizer): honor
    /// `model_translate` and the `model_language` hint.
    Dictation,
    /// Live subtitles: always `Task::Transcribe` (a global "translate to
    /// English" switch must never translate captions, §4.6) and prefer the
    /// `subtitle_source_language` hint.
    Subtitle,
}

impl Engine {
    fn load(
        model_path: &Path,
        language: Option<String>,
        device_lang: Option<String>,
        translate: bool,
        threads: i32,
        stream_ctx_right: Option<i32>,
        lang_file: &Path,
    ) -> Result<Engine, String> {
        if !model_path.is_file() {
            return Err(format!("model file not found: {}", model_path.display()));
        }
        let model = transcribe_cpp::Model::load(model_path).map_err(|e| e.to_string())?;
        // Translation is gated on the model's capabilities: models without it
        // (e.g. Parakeet) silently keep transcribing, so the setting can stay
        // on while switching models.
        let task = if translate && model.capabilities().supports_translate {
            transcribe_cpp::Task::Translate
        } else {
            if translate {
                log::info!("translate requested but unsupported by this model; transcribing");
            }
            transcribe_cpp::Task::Transcribe
        };
        // Silently doing something other than what the translate switch says
        // looks like a bug (still-untranslated subtitles), so say it in the
        // status. Whisper Turbo is special-cased: it advertises translation
        // but was distilled without translation data — verified on-device to
        // keep transcribing German as German with task=Translate.
        let ready_status = if translate && task == transcribe_cpp::Task::Transcribe {
            "Ready (this model can't translate)"
        } else if translate && model.variant().contains("turbo") {
            "Ready (note: Whisper Turbo translates poorly; use another Whisper)"
        } else {
            "Ready"
        };
        // Whisper's stock recipe re-decodes a chunk at up to five higher
        // temperatures when its quality gates fail, so one noisy chunk can
        // cost several full decodes. For an interactive app a single greedy
        // pass is the better trade: worst case is a worse line of text, not
        // a multiplied wait. temperature_inc = 0 turns the retry ladder off;
        // models that don't take the whisper run extension are unaffected.
        let run_ext = if model.accepts_ext(
            transcribe_cpp::ExtSlot::Run,
            transcribe_cpp::sys::TRANSCRIBE_EXT_KIND_WHISPER_RUN,
        ) {
            Some(transcribe_cpp::RunExtension::Whisper(
                transcribe_cpp::WhisperRunOptions {
                    temperature_inc: Some(0.0),
                    ..Default::default()
                },
            ))
        } else {
            None
        };

        // Streaming + language-detection capabilities come from GGUF KV
        // (Nemotron 3.5 ASR: both true; Canary 180M Flash: both false). The
        // cache-aware parakeet stream extension is what run_stream uses.
        let caps = model.capabilities();
        let supports_streaming = caps.supports_streaming;
        let native_lang_detect = caps.supports_language_detect;
        let stream_ext = if supports_streaming
            && model.accepts_ext(
                transcribe_cpp::ExtSlot::Stream,
                transcribe_cpp::sys::TRANSCRIBE_EXT_KIND_PARAKEET_STREAM,
            ) {
            // Cache-aware streaming (Nemotron-family). att_context_right
            // picks the operating point from the model's training menu;
            // chunk = (right + 1) × 80 ms, so the documented menu {13, 6, 1, 0}
            // yields {1.12 s, 560 ms, 160 ms, 80 ms} chunks. 13 is the
            // model's max-accuracy default and partial hypotheses arrive
            // roughly once per chunk. Smaller values trade a little WER for
            // much earlier, livelier partials on slow devices (configurable
            // via the stream_context_right marker — see ModelsActivity).
            Some(transcribe_cpp::StreamExtension::ParakeetStream(
                transcribe_cpp::ParakeetStreamOptions {
                    att_context_right: stream_ctx_right,
                },
            ))
        } else {
            None
        };

        log::info!(
            "engine: {} threads, task {:?}, single-pass decode: {}, streaming: {}",
            threads,
            task,
            run_ext.is_some(),
            supports_streaming
        );
        let options = transcribe_cpp::SessionOptions {
            n_threads: threads,
            ..Default::default()
        };
        let session = model.session_with(&options).map_err(|e| e.to_string())?;
        Ok(Engine {
            session,
            language,
            device_lang,
            task,
            run_ext,
            stream_ext,
            supports_streaming,
            native_lang_detect,
            stream_ctx_right,
            ready_status,
            lang_file: lang_file.to_path_buf(),
        })
    }

    /// Language hint for the live-subtitle surface: the
    /// `subtitle_source_language` marker wins when it names a locale, otherwise
    /// the same resolution the voice surfaces use. Read on every stream start
    /// (never cached) so changing the subtitle audio language applies to the
    /// next sentence without a model reload.
    fn subtitle_language(&mut self) -> Option<String> {
        if let Some(dir) = self.lang_file.parent() {
            if let Some(tag) = read_config(&dir.join(SUBTITLE_SOURCE_LANGUAGE_FILE)) {
                if !tag.eq_ignore_ascii_case("auto") {
                    return Some(tag);
                }
            }
        }
        self.effective_language()
    }

    /// Re-reads the `model_language` hint file and resolves the effective hint
    /// for the next run/stream. An explicit locale always wins; automatic or
    /// absent resolves to the model's native language detection when the model
    /// has one (Nemotron), otherwise to the device-locale fallback (Canary —
    /// the old default behavior). Re-read on every run so a language change
    /// applies immediately to the voice keyboard too, without
    /// a manual model reload.
    fn effective_language(&mut self) -> Option<String> {
        let new_lang = std::fs::read_to_string(&self.lang_file)
            .ok()
            .and_then(|raw| {
                let s = raw.trim();
                if s.is_empty() || s.eq_ignore_ascii_case("auto") {
                    None
                } else {
                    Some(s.to_string())
                }
            });
        if new_lang != self.language {
            self.language = new_lang;
        }
        match (&self.language, self.native_lang_detect) {
            (Some(l), _) => Some(l.clone()),
            (None, true) => None,
            (None, false) => self.device_lang.clone(),
        }
    }

    /// Whether the loaded model supports native cache-aware streaming
    /// (Nemotron-family). Dictation surfaces use this to pick the streaming
    /// pump over the whole-buffer path.
    pub fn supports_streaming(&self) -> bool {
        self.supports_streaming
    }

    /// Transcribes 16 kHz mono f32 samples to text. Input longer than
    /// [`MAX_RUN_SAMPLES`] is transcribed in quiet-point chunks. Uses the
    /// engine's configured task (which honors the global `model_translate`
    /// marker where the model supports it).
    pub fn transcribe(&mut self, samples: Vec<f32>) -> Result<String, String> {
        self.transcribe_with_task(samples, None)
    }

    /// Same as [`Engine::transcribe`] but with an explicit task override.
    /// `Some(Task::Transcribe)` is what the live-subtitle path passes so a
    /// global "translate to English" switch (Whisper imports) can never turn
    /// subtitles into translated text behind the user's back — subtitle
    /// translation is a Java-side, target-selective feature instead
    /// (see `transcribe_subtitle`).
    pub fn transcribe_with_task(
        &mut self,
        samples: Vec<f32>,
        task: Option<transcribe_cpp::Task>,
    ) -> Result<String, String> {
        if samples.len() <= MAX_RUN_SAMPLES {
            return self.run_with_task(&samples, task);
        }

        let mut text = String::new();
        let mut rest: &[f32] = &samples;
        while !rest.is_empty() {
            let take = if rest.len() <= MAX_RUN_SAMPLES {
                rest.len()
            } else {
                crate::audio::find_quietest_split(
                    rest,
                    MAX_RUN_SAMPLES - SPLIT_SEARCH_SAMPLES,
                    MAX_RUN_SAMPLES,
                )
            };
            let piece = self.run_with_task(&rest[..take], task)?;
            let piece = piece.trim();
            if !piece.is_empty() {
                if !text.is_empty() {
                    text.push(' ');
                }
                text.push_str(piece);
            }
            rest = &rest[take..];
        }
        Ok(text)
    }

    /// One model run. A rejected language hint is degraded instead of
    /// failing the transcription: `de-DE` retries as `de`, then as no hint
    /// (each model knows a different set of tags — e.g. Parakeet v3 takes
    /// locales/short codes, English-only models take none). `None` task = the
    /// engine's configured task.
    fn run_with_task(
        &mut self,
        samples: &[f32],
        task: Option<transcribe_cpp::Task>,
    ) -> Result<String, String> {
        // Keep the original request separate from the resolved task: only the
        // subtitle path explicitly passes `Some(Task::Transcribe)`, and that is
        // what selects `subtitle_language()` instead of `effective_language()`.
        let is_subtitle = task == Some(transcribe_cpp::Task::Transcribe);
        let task = task.unwrap_or(self.task);
        // Re-read the hint on every run (see effective_language). The hint is
        // degraded locally per run; the marker file stays the source of truth.
        let mut hint = if is_subtitle {
            self.subtitle_language()
        } else {
            self.effective_language()
        };
        loop {
            let opts = transcribe_cpp::RunOptions {
                language: hint.clone(),
                task,
                family: self.run_ext.clone(),
                ..Default::default()
            };
            match self.session.run(samples, &opts) {
                Ok(t) => return Ok(t.text),
                Err(transcribe_cpp::Error::Unsupported(msg)) if hint.is_some() => {
                    let lang = hint.take().unwrap();
                    hint = lang.split_once('-').map(|(primary, _)| primary.to_string());
                    log::warn!(
                        "language hint '{}' rejected ({}); retrying with {:?}",
                        lang,
                        msg,
                        hint
                    );
                }
                Err(e) => return Err(e.to_string()),
            }
        }
    }

    /// Runs a cache-aware streaming session (Nemotron-family models): audio
    /// chunks are pulled periodically by `drain`, partial hypotheses are
    /// reported through `on_partial` (committed + tentative display text), and
    /// the final text is returned when [`StreamCmd::Stop`] arrives.
    /// [`StreamCmd::Cancel`] abandons the stream and returns `Err("Canceled")`,
    /// as does losing the command channel (the owning session was torn down). A
    /// rejected language hint is degraded like `run`; a requested
    /// `att_context_right` that is not in the model's menu is retried once with
    /// the model default; a failed begin leaves the session idle so retrying
    /// is safe.
    ///
    /// The engine mutex is held for the whole recording, so other surfaces
    /// block while a stream is active — the C library allows only one active
    /// stream per model anyway.
    ///
    /// Logs per-session fluidity telemetry (audio secs, wall secs, RTF,
    /// partial count, mean partial cadence, active chunk selector) so the
    /// WER-vs-fluidity trade-off can be measured on-device via logcat.
    fn run_stream(
        &mut self,
        surface: StreamSurface,
        rx: &crossbeam_channel::Receiver<StreamCmd>,
        drain: &mut dyn FnMut(&mut Vec<f32>),
        on_partial: &mut dyn FnMut(&str),
    ) -> Result<String, String> {
        if !self.supports_streaming {
            return Err("this model does not support streaming".to_string());
        }
        let task = match surface {
            StreamSurface::Dictation => self.task,
            StreamSurface::Subtitle => transcribe_cpp::Task::Transcribe,
        };
        let mut hint = match surface {
            StreamSurface::Dictation => self.effective_language(),
            StreamSurface::Subtitle => self.subtitle_language(),
        };
        let mut ctx_retried = false;
        // Track the chunk selector actually in effect for the stop-log
        // telemetry: a menu retry below resets it to the model default, and
        // the log must report what was really used, not the configured value.
        let mut effective_ctx = self.stream_ctx_right;
        let mut stream = loop {
            let run_opts = transcribe_cpp::RunOptions {
                language: hint.clone(),
                task,
                family: self.run_ext.clone(),
                ..Default::default()
            };
            let stream_opts = transcribe_cpp::StreamOptions {
                family: self.stream_ext.clone(),
                ..Default::default()
            };
            match self.session.stream(&run_opts, &stream_opts) {
                Ok(s) => break s,
                Err(transcribe_cpp::Error::Unsupported(msg)) if hint.is_some() => {
                    let lang = hint.take().unwrap();
                    hint = lang.split_once('-').map(|(primary, _)| primary.to_string());
                    log::warn!(
                        "language hint '{}' rejected ({}); retrying with {:?}",
                        lang,
                        msg,
                        hint
                    );
                }
                // The requested att_context_right may not exist in this
                // model's training menu (e.g. an imported GGUF whose menu
                // differs from the bundled Nemotron's): retry once with the
                // model default instead of failing the whole stream. Narrowed
                // to InvalidArgument so genuine begin failures (backend, OOM)
                // are surfaced immediately, not masked by a wasted retry.
                Err(transcribe_cpp::Error::InvalidArgument(e)) if !ctx_retried => {
                    ctx_retried = true;
                    effective_ctx = None;
                    self.stream_ctx_right = None;
                    self.stream_ext = self.stream_ext.take().map(|ext| match ext {
                        transcribe_cpp::StreamExtension::ParakeetStream(mut opts) => {
                            opts.att_context_right = None;
                            transcribe_cpp::StreamExtension::ParakeetStream(opts)
                        }
                        other => other,
                    });
                    log::warn!(
                        "parakeet stream begin rejected ({}); retrying with the model default att_context_right",
                        e
                    );
                }
                Err(e) => return Err(format!("stream begin: {}", e)),
            }
        };

        let mut total_fed: usize = 0;
        let started = std::time::Instant::now();
        let mut partial_count: usize = 0;
        let mut last_partial = started;
        let mut last_emitted = String::new();
        let mut cadence_ms: u64 = 0;
        let mut chunk: Vec<f32> = Vec::with_capacity(4096);
        loop {
            // Feed whatever audio accumulated since the last tick into reusable chunk buffer.
            chunk.clear();
            drain(&mut chunk);
            if !chunk.is_empty() {
                total_fed += chunk.len();
                stream
                    .feed(&chunk)
                    .map_err(|e| format!("stream feed: {}", e))?;
                let text = stream.text();
                let shown = text.display();
                let trimmed = shown.trim();
                if !trimmed.is_empty() && trimmed != last_emitted {
                    // Fluidity telemetry: partial cadence (mean gap between
                    // consecutive partial hypotheses) reported in the stop
                    // log line below.
                    let now = std::time::Instant::now();
                    if partial_count > 0 {
                        cadence_ms += now.duration_since(last_partial).as_millis() as u64;
                    }
                    last_partial = now;
                    partial_count += 1;
                    last_emitted.clear();
                    last_emitted.push_str(trimmed);
                    on_partial(trimmed);
                }
            }
            // Wait up to STREAM_TICK_MS for control commands: Stop finalizes
            // immediately instead of sleeping another tick; Cancel abandons.
            match rx.recv_timeout(std::time::Duration::from_millis(STREAM_TICK_MS)) {
                Ok(StreamCmd::Stop) => {
                    chunk.clear();
                    drain(&mut chunk);
                    if !chunk.is_empty() {
                        total_fed += chunk.len();
                        stream
                            .feed(&chunk)
                            .map_err(|e| format!("stream feed: {}", e))?;
                    }
                    stream
                        .finalize()
                        .map_err(|e| format!("stream finalize: {}", e))?;
                    let t = stream.text();
                    let final_text = t.display().trim().to_string();
                    let audio_secs = total_fed as f64 / 16_000.0;
                    let wall_secs = started.elapsed().as_secs_f64();
                    let rtf = if audio_secs > 0.0 {
                        wall_secs / audio_secs
                    } else {
                        0.0
                    };
                    let avg_cadence = if partial_count > 1 {
                        cadence_ms as f64 / (partial_count - 1) as f64
                    } else {
                        0.0
                    };
                    log::info!(
                        "streamed {:.1}s audio in {:.2}s (rtf={:.2}, partials={}, cadence={:.0}ms, att_context_right={:?})",
                        audio_secs,
                        wall_secs,
                        rtf,
                        partial_count,
                        avg_cadence,
                        effective_ctx
                    );
                    return Ok(final_text);
                }
                Ok(StreamCmd::Cancel) => {
                    stream.reset();
                    return Err("Canceled".to_string());
                }
                Err(crossbeam_channel::RecvTimeoutError::Timeout) => {}
                Err(crossbeam_channel::RecvTimeoutError::Disconnected) => {
                    // The owning session dropped its command channel: nobody
                    // can stop this stream any more, and its final text would
                    // be delivered to a torn-down overlay. Abandon it instead
                    // of holding the engine (and its worker thread) forever.
                    log::debug!("stream command channel disconnected; canceling");
                    stream.reset();
                    return Err("Canceled".to_string());
                }
            }
        }
    }
}

/// Holds the loaded engine singleton.
static GLOBAL_ENGINE: Lazy<Mutex<Option<Arc<Mutex<Engine>>>>> = Lazy::new(|| Mutex::new(None));

/// Whether the loaded model supports native cache-aware streaming, mirrored
/// outside the engine mutex. The subtitle audio and UI threads must never
/// wait on that mutex to ask (a streaming run holds it for a whole
/// utterance), so this atomic is the non-blocking mirror; it is written by
/// `do_load` and cleared by `reset`.
static STREAMING_CAPABLE: AtomicBool = AtomicBool::new(false);

/// Count of active ASR sessions or in-flight inference workers. While > 0,
/// `unload_if_idle` refuses to drop the loaded engine.
static ACTIVE_CLIENTS: AtomicUsize = AtomicUsize::new(0);

/// RAII guard marking an ASR surface or worker as active so background memory
/// trim cannot unload the engine mid-session.
pub struct AsrBusyGuard(());

impl AsrBusyGuard {
    pub fn acquire() -> Self {
        ACTIVE_CLIENTS.fetch_add(1, Ordering::SeqCst);
        Self(())
    }
}

impl Drop for AsrBusyGuard {
    fn drop(&mut self) {
        ACTIVE_CLIENTS.fetch_sub(1, Ordering::SeqCst);
    }
}

#[cfg(target_os = "android")]
fn purge_native_allocator() {
    const M_PURGE: libc::c_int = -101;
    const M_PURGE_ALL: libc::c_int = -104;
    extern "C" {
        fn mallopt(param: libc::c_int, value: libc::c_int) -> libc::c_int;
    }
    // SAFETY: Bionic `mallopt` (API 26+) is thread-safe and returns 0 cleanly
    // when an option is unsupported on older Android API levels.
    unsafe {
        if mallopt(M_PURGE_ALL, 0) == 0 {
            let _ = mallopt(M_PURGE, 0);
        }
    }
}

#[cfg(not(target_os = "android"))]
fn purge_native_allocator() {}

/// Loading coordination state + condvar for waiters.
static LOAD_STATE: Lazy<(Mutex<LoadState>, Condvar)> =
    Lazy::new(|| (Mutex::new(LoadState::Idle), Condvar::new()));

#[derive(Debug, Clone, PartialEq)]
enum LoadState {
    /// No load in progress
    Idle,
    /// A thread is currently loading the model
    Loading,
    /// Loading completed successfully
    Done,
    /// Loading failed
    Failed(String),
}

pub fn get_engine() -> Option<Arc<Mutex<Engine>>> {
    GLOBAL_ENGINE
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .clone()
}

/// Runs a transcription on the shared engine. Two layers of hardening keep a
/// single bad run from freezing every later one (the symptom would be an IME
/// stuck at "Processing" until its process dies, since notify callbacks stop
/// coming): a panic anywhere in the engine stack is caught and surfaced as a
/// normal error, and a lock poisoned by an earlier panic is recovered instead
/// of propagating the poison forever.
pub fn transcribe_shared(engine: &Arc<Mutex<Engine>>, samples: Vec<f32>) -> Result<String, String> {
    transcribe_shared_with_task(engine, samples, None, true)
}

/// Runs a transcription on the shared engine for file transcription, using only
/// the persistent `custom_words` dictionary so ephemeral dictation-session
/// terms from IME/overlay never leak into audio-file transcripts.
pub fn transcribe_file_shared(
    engine: &Arc<Mutex<Engine>>,
    samples: Vec<f32>,
) -> Result<String, String> {
    transcribe_shared_with_task(engine, samples, None, false)
}

/// Runs a transcription on the shared engine for the live-subtitle path,
/// forcing `Task::Transcribe`: the global `model_translate` switch must never
/// apply to subtitles — their translation is handled Java-side with an
/// explicit target selected by the user (see `OnDeviceSubtitleTranslator`).
/// Same hardening layers as [`transcribe_shared`].
pub fn transcribe_subtitle(
    engine: &Arc<Mutex<Engine>>,
    samples: Vec<f32>,
) -> Result<String, String> {
    transcribe_shared_with_task(
        engine,
        samples,
        Some(transcribe_cpp::Task::Transcribe),
        false,
    )
}

/// Shared implementation behind [`transcribe_shared`] / [`transcribe_file_shared`]
/// / [`transcribe_subtitle`].
fn transcribe_shared_with_task(
    engine: &Arc<Mutex<Engine>>,
    samples: Vec<f32>,
    task: Option<transcribe_cpp::Task>,
    use_ephemeral: bool,
) -> Result<String, String> {
    let _busy = AsrBusyGuard::acquire();
    let audio_secs = samples.len() as f64 / 16_000.0;
    let started = std::time::Instant::now();
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut guard = engine
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.transcribe_with_task(samples, task)
    }))
    .unwrap_or_else(|_| {
        log::error!("transcription panicked; reporting as error");
        Err("transcription failed unexpectedly, please try again".to_string())
    });
    // Apply the user's custom-word phonetic correction (post-ASR). Wrapped
    // in its own catch_unwind so a panic in the corrector (e.g. a bug in the
    // phonetic encoder, or a poisoned cache mutex) cannot escape to JNI and
    // freeze the IME — the raw transcript is returned instead. This matches
    // the engine's own resilience pattern (AGENTS.md §5.1).
    let result = result.map(|text| {
        std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            if use_ephemeral {
                crate::corrector::correct_if_enabled(&text)
            } else {
                crate::corrector::correct_persistent_only(&text)
            }
        }))
        .unwrap_or_else(|_| {
            log::error!("corrector panicked; returning raw transcript");
            text
        })
    });
    log::info!(
        "transcribed {:.1}s audio in {:.2}s",
        audio_secs,
        started.elapsed().as_secs_f64()
    );
    result
}

/// Runs a streaming transcription on the shared engine (see
/// [`Engine::run_stream`]) with the same two hardening layers as
/// [`transcribe_shared`]: a panic anywhere in the engine stack is caught and
/// surfaced as a normal error, and a lock poisoned by an earlier panic is
/// recovered. The final text goes through the phonetic corrector; partial
/// hypotheses are delivered raw.
pub fn transcribe_stream_shared(
    engine: &Arc<Mutex<Engine>>,
    rx: &crossbeam_channel::Receiver<StreamCmd>,
    drain: &mut dyn FnMut(&mut Vec<f32>),
    on_partial: &mut dyn FnMut(&str),
) -> Result<String, String> {
    stream_shared(engine, StreamSurface::Dictation, rx, drain, on_partial)
}

/// Same as [`transcribe_stream_shared`] for the live-subtitle path: always
/// `Task::Transcribe` and the `subtitle_source_language` hint (see
/// [`StreamSurface::Subtitle`]). Used by the subtitle worker to stream one
/// utterance at a time; the caller feeds audio through `drain` and stops the
/// stream with [`StreamCmd::Stop`] at a segment boundary.
pub fn transcribe_subtitle_stream_shared(
    engine: &Arc<Mutex<Engine>>,
    rx: &crossbeam_channel::Receiver<StreamCmd>,
    drain: &mut dyn FnMut(&mut Vec<f32>),
    on_partial: &mut dyn FnMut(&str),
) -> Result<String, String> {
    stream_shared(engine, StreamSurface::Subtitle, rx, drain, on_partial)
}

fn stream_shared(
    engine: &Arc<Mutex<Engine>>,
    surface: StreamSurface,
    rx: &crossbeam_channel::Receiver<StreamCmd>,
    drain: &mut dyn FnMut(&mut Vec<f32>),
    on_partial: &mut dyn FnMut(&str),
) -> Result<String, String> {
    let _busy = AsrBusyGuard::acquire();
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut guard = engine
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.run_stream(surface, rx, drain, on_partial)
    }))
    .unwrap_or_else(|_| {
        log::error!("streaming transcription panicked; reporting as error");
        Err("transcription failed unexpectedly, please try again".to_string())
    });
    result.map(|text| {
        std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            if surface == StreamSurface::Subtitle {
                crate::corrector::correct_persistent_only(&text)
            } else {
                crate::corrector::correct_if_enabled(&text)
            }
        }))
        .unwrap_or_else(|_| {
            log::error!("corrector panicked; returning raw transcript");
            text
        })
    })
}

/// Whether the model currently loaded in the shared engine supports native
/// cache-aware streaming. Locks the engine (poison-recovered), so call it from
/// a worker thread — never from the audio callback or the UI thread, which
/// must use the non-blocking [`is_streaming_capable`] mirror instead.
pub fn supports_streaming_shared(engine: &Arc<Mutex<Engine>>) -> bool {
    let guard = engine.lock().unwrap_or_else(|p| p.into_inner());
    guard.supports_streaming()
}

/// Non-blocking mirror of the loaded model's streaming capability (see
/// [`STREAMING_CAPABLE`]). Safe on any thread. `false` whenever no engine is
/// loaded, so every caller degrades to the batch pipeline.
pub fn is_streaming_capable() -> bool {
    STREAMING_CAPABLE.load(Ordering::SeqCst)
}

pub fn is_engine_loaded() -> bool {
    GLOBAL_ENGINE
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .is_some()
}

/// Drops the loaded engine and clears the load state so the next
/// `ensure_loaded*` call reloads with the current model selection. Waits for
/// an in-flight load to finish first, so a reload can't race a load of the
/// previous selection. Call from a background thread.
pub fn reset() {
    let (lock, cvar) = &*LOAD_STATE;
    let mut state = lock.lock().unwrap_or_else(|p| p.into_inner());
    while *state == LoadState::Loading {
        state = cvar.wait(state).unwrap_or_else(|p| p.into_inner());
    }
    let dropped = GLOBAL_ENGINE
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .take();
    STREAMING_CAPABLE.store(false, Ordering::SeqCst);
    crate::corrector::clear_ephemeral_context();
    *state = LoadState::Idle;
    drop(state);
    drop(dropped);
    purge_native_allocator();
}

/// Unloads the shared ASR engine if and only if no session is active, no load
/// is in progress, and no worker holds a reference to the engine. Drops the
/// engine outside all locks and purges Android's native heap allocator so
/// freed pages return promptly to the OS.
pub fn unload_if_idle() -> bool {
    if ACTIVE_CLIENTS.load(Ordering::SeqCst) > 0 {
        log::info!("engine: skipping memory-trim unload (active ASR session)");
        return false;
    }
    let (lock, _cvar) = &*LOAD_STATE;
    let mut state = match lock.try_lock() {
        Ok(g) => g,
        Err(_) => return false,
    };
    if *state == LoadState::Loading {
        log::info!("engine: skipping memory-trim unload (model load in progress)");
        return false;
    }
    if ACTIVE_CLIENTS.load(Ordering::SeqCst) > 0 {
        return false;
    }
    let mut global_guard = GLOBAL_ENGINE.lock().unwrap_or_else(|p| p.into_inner());
    let Some(engine_arc) = global_guard.as_ref() else {
        return false;
    };
    if Arc::strong_count(engine_arc) > 1 || engine_arc.try_lock().is_err() {
        log::info!("engine: skipping memory-trim unload (engine in use)");
        return false;
    }
    let dropped = global_guard.take();
    STREAMING_CAPABLE.store(false, Ordering::SeqCst);
    *state = LoadState::Idle;
    drop(global_guard);
    drop(state);
    drop(dropped);
    purge_native_allocator();
    log::info!("engine: unloaded idle ASR model on memory trim");
    true
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_AsrEngineBridge_nativeUnloadIfIdle(
    mut env: JNIEnv,
    _class: jni::objects::JClass,
) -> jni::sys::jboolean {
    let unloaded = std::panic::catch_unwind(std::panic::AssertUnwindSafe(unload_if_idle))
        .unwrap_or_else(|_| {
            log::error!("AsrEngineBridge.nativeUnloadIfIdle panicked");
            false
        });
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
    if unloaded {
        jni::sys::JNI_TRUE
    } else {
        jni::sys::JNI_FALSE
    }
}

fn notify_status(env: &mut JNIEnv, obj: &JObject, msg: &str) {
    crate::jni_util::notify_status(env, obj, msg);
}

/// Ensures the engine is loaded. Safe to call from multiple threads
/// concurrently; reports status via the target's `onStatusUpdate` callback.
///
/// Convenience wrapper around [`ensure_loaded_from_thread`] for JNI entry
/// points that already hold an attached `JNIEnv`.
pub fn ensure_loaded(env: &mut JNIEnv, context: &JObject) -> Result<(), String> {
    let context_ref = JvmGlobalRef::new(env, context).map_err(|e| e.to_string())?;
    ensure_loaded_from_thread(&context_ref)
}

/// Ensures the engine is loaded. Safe to call from multiple threads concurrently.
///
/// - If already loaded, returns immediately.
/// - If another thread is loading, waits for it to finish.
/// - If no one is loading, this thread takes ownership of loading.
/// - If a previous load failed, retries.
///
/// Reports status via the target's `onStatusUpdate` JNI callback.
pub fn ensure_loaded_from_thread(target_ref: &JvmGlobalRef) -> Result<(), String> {
    let jvm = target_ref.jvm();
    let notify = |msg: &str| {
        if let Ok(mut env) = jvm.attach_current_thread() {
            notify_status(&mut env, target_ref.as_obj(), msg);
        }
    };

    // Fast path: already loaded
    if is_engine_loaded() {
        notify("Ready");
        return Ok(());
    }

    let (lock, cvar) = &*LOAD_STATE;
    let mut state = lock.lock().unwrap_or_else(|p| p.into_inner());

    // Re-check under lock: another thread may have finished loading first
    if is_engine_loaded() {
        drop(state);
        notify("Ready");
        return Ok(());
    }

    match &*state {
        LoadState::Loading => {
            // Another thread is loading — release the lock before JNI status
            // notification so the loader thread cannot stall on `LOAD_STATE`,
            // then wait for it to complete.
            drop(state);
            notify("Waiting for model...");
            let mut state = lock.lock().unwrap_or_else(|p| p.into_inner());
            while *state == LoadState::Loading {
                state = cvar.wait(state).unwrap_or_else(|p| p.into_inner());
            }
            let failed_msg = match &*state {
                LoadState::Failed(msg) => Some(msg.clone()),
                _ => None,
            };
            drop(state);

            if is_engine_loaded() {
                notify("Ready");
                Ok(())
            } else {
                let msg = failed_msg.unwrap_or_else(|| "Model failed to load".to_string());
                notify(&format!("Error: {}", msg));
                Err(msg)
            }
        }
        LoadState::Done => {
            drop(state);
            notify("Ready");
            Ok(())
        }
        LoadState::Idle | LoadState::Failed(_) => {
            // We take ownership of loading (retry on previous failure)
            *state = LoadState::Loading;
            drop(state);

            // The load path must be panic-safe too (R1): a panic in do_load
            // (e.g. an allocation failure inside the C model loader) would
            // leave LOAD_STATE = Loading forever, and every later
            // ensure_loaded* call would wait on the condvar indefinitely —
            // the same freeze the two resilience layers prevent in
            // transcribe_shared. Catch it and report Failure so the next
            // call retries cleanly.
            let result = if let Ok(mut env) = jvm.attach_current_thread() {
                std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
                    do_load(&mut env, target_ref.as_obj())
                }))
                .unwrap_or_else(|_| {
                    log::error!("model load panicked; reporting failure for retry");
                    Err("model load failed unexpectedly, please try again".to_string())
                })
            } else {
                Err("Failed to attach JNI thread".to_string())
            };

            let mut state = lock.lock().unwrap_or_else(|p| p.into_inner());
            match &result {
                Ok(()) => *state = LoadState::Done,
                Err(msg) => *state = LoadState::Failed(msg.clone()),
            }
            drop(state);
            cvar.notify_all();
            result
        }
    }
}

/// Inference thread count: the number of performance cores, capped at 4.
///
/// Phone SoCs are heterogeneous: fast cores paired with slow efficiency
/// cores. ggml synchronizes all threads after each operation, so a thread
/// on a slow core stalls the whole pool, and using every core is slower
/// than using only the fast ones. Cores are classified by their maximum
/// frequency from sysfs: within 70% of the fastest core counts as fast.
/// The count is capped at 4 because grabbing every fast core leaves none
/// for the rest of the system (audio pipeline, the app playing the sound),
/// and any preempted worker stalls the pool at the next op barrier; past
/// 4 threads the matmuls are memory-bound on phone-class SoCs anyway, and
/// more threads mainly build up heat. If sysfs is unreadable, falls back
/// to a conservative 4. The `model_threads` config file (user-settable in
/// the Models screen) overrides the heuristic.
fn performance_core_count() -> i32 {
    let mut freqs: Vec<u64> = Vec::new();
    for i in 0..64 {
        let path = format!("/sys/devices/system/cpu/cpu{i}/cpufreq/cpuinfo_max_freq");
        match std::fs::read_to_string(&path) {
            Ok(s) => match s.trim().parse::<u64>() {
                Ok(f) => freqs.push(f),
                Err(_) => continue,
            },
            Err(_) => continue,
        }
    }
    match freqs.iter().max() {
        Some(&max) if max > 0 => {
            let fast = freqs.iter().filter(|&&f| f * 10 >= max * 7).count();
            let threads = fast.clamp(1, 4);
            log::info!(
                "cpu clusters {:?} kHz -> {} performance cores -> {} threads",
                freqs,
                fast,
                threads
            );
            threads as i32
        }
        _ => std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(4)
            .min(4) as i32,
    }
}

/// CPU features this build's ggml kernels require (see GGML_CPU_ARM_ARCH in
/// the gradle build): dot-product and half-precision SIMD, present on arm64
/// cores since ~2018. Without this check, an older CPU would crash with an
/// illegal instruction mid-inference instead of showing an error.
#[cfg(target_arch = "aarch64")]
fn check_cpu_features() -> Result<(), String> {
    const HWCAP_ASIMHP: libc::c_ulong = 1 << 10; // FEAT_FP16 (asimdhp)
    const HWCAP_ASIMDDP: libc::c_ulong = 1 << 20; // FEAT_DotProd (asimddp)
    let hwcap = unsafe { libc::getauxval(libc::AT_HWCAP) };
    if hwcap & HWCAP_ASIMDDP == 0 || hwcap & HWCAP_ASIMHP == 0 {
        return Err(
            "this device's CPU is too old for this app version (needs arm64 \
             dotprod/fp16, available on phones from ~2018 on)"
                .to_string(),
        );
    }
    Ok(())
}

#[cfg(not(target_arch = "aarch64"))]
fn check_cpu_features() -> Result<(), String> {
    Ok(())
}

/// Reads a single-value config file (trimmed); `None` if absent or empty.
fn read_config(path: &Path) -> Option<String> {
    let s = std::fs::read_to_string(path).ok()?;
    let s = s.trim();
    if s.is_empty() {
        None
    } else {
        Some(s.to_string())
    }
}

/// Performs the model load: the selected imported GGUF if any (falling back
/// to the bundled model on failure), otherwise the bundled model.
fn do_load(env: &mut JNIEnv, context: &JObject) -> Result<(), String> {
    if let Err(msg) = check_cpu_features() {
        notify_status(env, context, &format!("Error: {}", msg));
        return Err(msg);
    }

    let files_dir = assets::files_dir(env, context).map_err(|e| {
        let msg = format!("Failed to resolve filesDir: {}", e);
        notify_status(env, context, &format!("Error: {}", msg));
        msg
    })?;
    // Absent/empty or "auto" = no hint (the model's automatic mode). A tag
    // the model doesn't know is degraded per run — see Engine::run.
    let language = read_config(&files_dir.join(MODEL_LANGUAGE_FILE))
        .filter(|l| !l.eq_ignore_ascii_case("auto"));
    // Device-locale fallback for models without native detection (Canary).
    let device_lang = read_config(&files_dir.join(DEVICE_LANGUAGE_FILE));
    let translate = files_dir.join(MODEL_TRANSLATE_FILE).exists();
    let threads = read_config(&files_dir.join(MODEL_THREADS_FILE))
        .and_then(|s| s.parse::<i32>().ok())
        .filter(|&n| n > 0)
        .unwrap_or_else(performance_core_count);
    // Cache-aware streaming chunk selector (Nemotron-family). Only the
    // documented menu {13, 6, 1, 0} is valid; anything else falls back to 13
    // (the max-accuracy default). A value the *imported* model doesn't have
    // in its own menu is retried with the model default in run_stream rather
    // than failing the stream.
    let stream_ctx_right = match read_config(&files_dir.join(STREAM_CONTEXT_RIGHT_FILE)) {
        Some(raw) => match raw.parse::<i32>() {
            Ok(v) if matches!(v, 13 | 6 | 1 | 0) => Some(v),
            _ => {
                log::warn!("invalid stream_context_right '{raw}'; using default (13)");
                Some(13)
            }
        },
        None => Some(13),
    };

    let hardware_backend =
        read_config(&files_dir.join(HARDWARE_BACKEND_FILE)).unwrap_or_else(|| "cpu".to_string());
    log::info!("engine: configured hardware backend: {}", hardware_backend);

    // Publish filesDir so the corrector can locate the custom-words marker
    // file. Done here (before the imported-model attempt) so the corrector
    // works whether the active model is imported or bundled; if it fails the
    // corrector is a no-op (safe fallback).
    crate::corrector::set_files_dir(&files_dir);

    if let Some(name) = read_config(&files_dir.join(ACTIVE_MODEL_FILE)) {
        let path = files_dir.join("models").join(&name);
        notify_status(env, context, &format!("Loading model {}...", name));
        match Engine::load(
            &path,
            language.clone(),
            device_lang.clone(),
            translate,
            threads,
            stream_ctx_right,
            &files_dir.join(MODEL_LANGUAGE_FILE),
        ) {
            Ok(engine) => {
                let status = engine.ready_status;
                STREAMING_CAPABLE.store(engine.supports_streaming, Ordering::SeqCst);
                *GLOBAL_ENGINE.lock().unwrap_or_else(|p| p.into_inner()) =
                    Some(Arc::new(Mutex::new(engine)));
                notify_status(env, context, status);
                return Ok(());
            }
            Err(e) => {
                log::error!("Imported model {} failed to load: {}", path.display(), e);
                notify_status(
                    env,
                    context,
                    &format!("Error loading {}: {} — using built-in model", name, e),
                );
                // fall through to the bundled model
            }
        }
    }

    notify_status(env, context, "Checking assets...");

    let path = assets::extract_builtin_model(env, context).map_err(|e| {
        let msg = format!("Asset error: {}", e);
        notify_status(env, context, &format!("Error: {}", msg));
        msg
    })?;

    notify_status(env, context, "Loading model...");

    match Engine::load(
        &path,
        language,
        device_lang,
        translate,
        threads,
        stream_ctx_right,
        &files_dir.join(MODEL_LANGUAGE_FILE),
    ) {
        Ok(engine) => {
            let status = engine.ready_status;
            STREAMING_CAPABLE.store(engine.supports_streaming, Ordering::SeqCst);
            *GLOBAL_ENGINE.lock().unwrap_or_else(|p| p.into_inner()) =
                Some(Arc::new(Mutex::new(engine)));
            notify_status(env, context, status);
            Ok(())
        }
        Err(e) => {
            // Load failed — likely corrupt/incomplete extraction. Invalidate
            // it so the next attempt re-extracts from the APK.
            assets::invalidate_builtin_model(&path);
            let msg = format!("Model error: {}", e);
            notify_status(env, context, &format!("Error: {}", msg));
            Err(msg)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn asr_busy_guard_tracks_active_clients_and_blocks_idle_unload() {
        let before = ACTIVE_CLIENTS.load(Ordering::SeqCst);
        assert!(!unload_if_idle());
        {
            let _g1 = AsrBusyGuard::acquire();
            assert_eq!(ACTIVE_CLIENTS.load(Ordering::SeqCst), before + 1);
            assert!(!unload_if_idle());
            {
                let _g2 = AsrBusyGuard::acquire();
                assert_eq!(ACTIVE_CLIENTS.load(Ordering::SeqCst), before + 2);
            }
            assert_eq!(ACTIVE_CLIENTS.load(Ordering::SeqCst), before + 1);
        }
        assert_eq!(ACTIVE_CLIENTS.load(Ordering::SeqCst), before);
    }
}
