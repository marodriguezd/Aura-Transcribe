use once_cell::sync::Lazy;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Condvar, Mutex};

use jni::JNIEnv;
use jni::objects::JObject;

use crate::assets;
use crate::jni_util::JvmGlobalRef;
use crate::lang_guard::{GuardAction, LangGuard};

const ACTIVE_MODEL_FILE: &str = "active_model";

const MODEL_LANGUAGE_FILE: &str = "model_language";

const SUBTITLE_SOURCE_LANGUAGE_FILE: &str = "subtitle_source_language";

const DEVICE_LANGUAGE_FILE: &str = "device_language";

const MODEL_TRANSLATE_FILE: &str = "model_translate";

const MODEL_THREADS_FILE: &str = "model_threads";

const STREAM_CONTEXT_RIGHT_FILE: &str = "stream_context_right";

const HARDWARE_BACKEND_FILE: &str = "hardware_backend";

const MAX_RUN_SAMPLES: usize = 60 * 16_000;

const SPLIT_SEARCH_SAMPLES: usize = 10 * 16_000;

const STREAM_TICK_MS: u64 = 80;

pub enum StreamCmd {
    Stop,

    Cancel,
}

/// The runtime session behind the engine — one per loaded model,
/// chosen at load by the backend the model's GGUF announces
/// (`crispasr::route_for_model`, migration piece M1). transcribe-cpp
/// serves the whole catalogue as before; CrispASR serves exactly the
/// Cohere Transcribe v2 family, whose GGUF only behaves there. The
/// dispatch is invisible above this module: every `*_shared` entry
/// point and the pipeline shape of AGENTS §8 are unchanged.
enum EngineSession {
    TranscribeCpp(transcribe_cpp::Session),
    CrispAsr(crate::crispasr::Session),
}

pub struct Engine {
    session: EngineSession,
    language: Option<String>,

    device_lang: Option<String>,
    task: transcribe_cpp::Task,

    run_ext: Option<transcribe_cpp::RunExtension>,

    stream_ext: Option<transcribe_cpp::StreamExtension>,

    supports_streaming: bool,

    supports_vocabulary: bool,

    native_lang_detect: bool,

    stream_ctx_right: Option<i32>,

    ready_status: &'static str,

    lang_file: PathBuf,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum StreamSurface {
    Dictation,

    Subtitle,
}

/// The inputs to [`Engine::load`], bundled into one struct so the load
/// signature stays within the argument limit as the contract grows.
struct EngineLoadParams<'a> {
    model_path: &'a Path,
    language: Option<String>,
    device_lang: Option<String>,
    translate: bool,
    threads: i32,
    stream_ctx_right: Option<i32>,
    lang_file: &'a Path,
    backend_marker: &'a str,
}

/// The inputs to [`Engine::load_crisp`] — `EngineLoadParams` minus the
/// hardware backend marker, which names a transcribe-cpp device and
/// has no meaning on the CrispASR path (its CPU backend is the only
/// one this build compiles).
struct CrispLoadParams<'a> {
    model_path: &'a Path,
    language: Option<String>,
    device_lang: Option<String>,
    translate: bool,
    threads: i32,
    stream_ctx_right: Option<i32>,
    lang_file: &'a Path,
}

/// The degradation fallback's file name: the production Parakeet v3
/// GGUF, the catalogue's transcribe-cpp artifact.
const PARAKEET_FALLBACK_FILE: &str = "parakeet-tdt-0.6b-v3-Q4_K_M.gguf";

/// The installed Parakeet fallback next to `model_path`, when the user
/// has it downloaded: the file CrispASR degradation falls back to.
fn parakeet_sibling(model_path: &Path) -> Option<PathBuf> {
    let candidate = model_path.parent()?.join(PARAKEET_FALLBACK_FILE);
    if candidate != model_path && candidate.is_file() {
        Some(candidate)
    } else {
        None
    }
}

impl Engine {
    fn load(params: EngineLoadParams<'_>) -> Result<Engine, String> {
        let EngineLoadParams {
            model_path,
            language,
            device_lang,
            translate,
            threads,
            stream_ctx_right,
            lang_file,
            backend_marker,
        } = params;
        if !model_path.is_file() {
            return Err(format!("model file not found: {}", model_path.display()));
        }
        // Runtime dispatch (M1): a model whose GGUF announces a
        // CrispASR backend loads on CrispASR — unless CrispASR has
        // already degraded in this process (two consecutive native
        // failures, `crispasr::degraded`), in which case the installed
        // Parakeet model takes over on transcribe-cpp: a broken second
        // runtime must never leave the user without dictation while a
        // working engine and model are on the device.
        let mut effective_path = model_path.to_path_buf();
        if crate::crispasr::route_for_model(model_path) == crate::crispasr::Runtime::CrispAsr {
            if crate::crispasr::degraded()
                && let Some(parakeet) = parakeet_sibling(model_path)
            {
                log::warn!(
                    "engine: CrispASR degraded; loading the Parakeet fallback {}",
                    parakeet.display()
                );
                effective_path = parakeet;
            }
            if crate::crispasr::route_for_model(&effective_path)
                == crate::crispasr::Runtime::CrispAsr
            {
                return Engine::load_crisp(CrispLoadParams {
                    model_path: &effective_path,
                    language,
                    device_lang,
                    translate,
                    threads,
                    stream_ctx_right,
                    lang_file,
                });
            }
        }
        let model_path = &effective_path;
        // The hardware_backend marker is a request, not a promise: the
        // backend module degrades an unhonorable Vulkan request to CPU
        // (one-way, for the process) and reports what actually bound.
        let requested = crate::backend::AsrBackend::parse(Some(backend_marker));
        let loaded = crate::backend::load_model(model_path, requested)?;
        log::info!(
            "engine: hardware backend: requested={} effective={}",
            requested.name(),
            loaded.effective.name()
        );
        let model = loaded.model;
        let caps = model.capabilities().map_err(|e| e.to_string())?;

        let task = if translate && caps.supports_translate {
            transcribe_cpp::Task::Translate
        } else {
            if translate {
                log::info!("translate requested but unsupported by this model; transcribing");
            }
            transcribe_cpp::Task::Transcribe
        };

        let ready_status = if translate && task == transcribe_cpp::Task::Transcribe {
            "Ready (this model can't translate)"
        } else if translate && model.variant().contains("turbo") {
            "Ready (note: Whisper Turbo translates poorly; use another Whisper)"
        } else {
            "Ready"
        };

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

        let supports_streaming = caps.supports_streaming;
        let supports_vocabulary = model.supports(transcribe_cpp::Feature::Vocabulary);
        let native_lang_detect = caps.supports_language_detect;
        let stream_ext = if supports_streaming
            && model.accepts_ext(
                transcribe_cpp::ExtSlot::Stream,
                transcribe_cpp::sys::TRANSCRIBE_EXT_KIND_PARAKEET_STREAM,
            ) {
            Some(transcribe_cpp::StreamExtension::ParakeetStream(
                transcribe_cpp::ParakeetStreamOptions {
                    att_context_right: stream_ctx_right,
                },
            ))
        } else {
            None
        };

        log::info!(
            "engine: {} threads, task {:?}, single-pass decode: {}, streaming: {}, vocabulary: {}",
            threads,
            task,
            run_ext.is_some(),
            supports_streaming,
            supports_vocabulary
        );
        let options = transcribe_cpp::SessionOptions {
            n_threads: threads,
            ..Default::default()
        };
        let session = model.session_with(&options).map_err(|e| e.to_string())?;
        Ok(Engine {
            session: EngineSession::TranscribeCpp(session),
            language,
            device_lang,
            task,
            run_ext,
            stream_ext,
            supports_streaming,
            supports_vocabulary,
            native_lang_detect,
            stream_ctx_right,
            ready_status,
            lang_file: lang_file.to_path_buf(),
        })
    }

    /// Load a CrispASR-routed model (the Cohere Transcribe v2 family).
    /// The capability answers are the family's own, not probes: it is
    /// a batch model (finals only, no streaming, like Parakeet), it
    /// auto-detects language natively, it has no decode-time
    /// vocabulary bias and it does not translate — a translate request
    /// degrades to transcription with the same ready status the
    /// transcribe-cpp path reports for a model without the capability.
    fn load_crisp(params: CrispLoadParams<'_>) -> Result<Engine, String> {
        if params.translate {
            log::info!(
                "translate requested but the Cohere engine does not translate; transcribing"
            );
        }
        let ready_status = if params.translate {
            "Ready (this model can't translate)"
        } else {
            "Ready"
        };
        let session = crate::crispasr::Session::open(params.model_path, params.threads)?;
        log::info!(
            "engine: CrispASR session open for {} ({} threads)",
            params.model_path.display(),
            params.threads
        );
        Ok(Engine {
            session: EngineSession::CrispAsr(session),
            language: params.language,
            device_lang: params.device_lang,
            task: transcribe_cpp::Task::Transcribe,
            run_ext: None,
            stream_ext: None,
            supports_streaming: false,
            supports_vocabulary: false,
            native_lang_detect: true,
            stream_ctx_right: params.stream_ctx_right,
            ready_status,
            lang_file: params.lang_file.to_path_buf(),
        })
    }

    /// The pinned model language, when one is set (an `auto` value or a
    /// missing file means none). Re-read on every call, like
    /// `effective_language`, so a settings change applies without a reload.
    fn pinned_language(&self) -> Option<String> {
        read_config(&self.lang_file).filter(|s| !s.eq_ignore_ascii_case("auto"))
    }

    /// The subtitle source language, when one is set (never the fallback
    /// chain — `subtitle_language` adds that on top).
    fn subtitle_source_language(&self) -> Option<String> {
        self.lang_file
            .parent()
            .and_then(|dir| read_config(&dir.join(SUBTITLE_SOURCE_LANGUAGE_FILE)))
            .filter(|tag| !tag.eq_ignore_ascii_case("auto"))
    }

    fn subtitle_language(&mut self) -> Option<String> {
        let tag = self.subtitle_source_language();
        tag.or_else(|| self.effective_language())
    }

    fn effective_language(&mut self) -> Option<String> {
        // model_language is re-read on every run on purpose: the settings UI can
        // change it while the engine is already loaded, and caching it here made
        // the new language only apply after a restart.
        self.language = read_config(&self.lang_file).filter(|s| !s.eq_ignore_ascii_case("auto"));
        match (&self.language, self.native_lang_detect) {
            (Some(l), _) => Some(l.clone()),
            (None, true) => None,
            (None, false) => self.device_lang.clone(),
        }
    }

    pub fn supports_streaming(&self) -> bool {
        self.supports_streaming
    }

    /// SPIKE (P7): the vocabulary-bias terms for one run — the user's
    /// dictionary spellings when the spike marker is on
    /// (`vocab_bias::bias_terms`) and this model declares
    /// `Feature::Vocabulary`; empty otherwise. The C dispatcher would
    /// strip the field for unsupported models anyway, but pre-checking
    /// keeps the per-run cost and the warning off them. An empty list
    /// is bit-exact with the pre-spike decode.
    fn bias_vocabulary(&self) -> Vec<String> {
        if !self.supports_vocabulary {
            return Vec::new();
        }
        let terms = crate::vocab_bias::bias_terms();
        if !terms.is_empty() {
            log::debug!("vocab bias: {} term(s) applied", terms.len());
        }
        terms
    }

    pub fn transcribe(&mut self, samples: Vec<f32>) -> Result<String, String> {
        self.transcribe_with_task(samples, None)
    }

    pub fn transcribe_with_task(
        &mut self,
        samples: Vec<f32>,
        task: Option<transcribe_cpp::Task>,
    ) -> Result<String, String> {
        let mut guard = self.lang_guard(task);
        transcribe_pieces(&samples, |piece| self.run_guarded(piece, task, &mut guard))
    }

    /// Re-run a whole buffer with one language forced, piece by piece:
    /// the streaming guard's retry. The output is accepted as it comes
    /// back — no second guard pass, exactly like the batch guard
    /// accepts its forced re-run of a single piece. The task is the
    /// engine's own, as in a dictation stream.
    fn transcribe_forced(&mut self, samples: &[f32], tag: &str) -> Result<String, String> {
        transcribe_pieces(samples, |piece| self.run_with_task_forced(piece, None, tag))
    }

    /// The script guard for one batch call. Translate runs are excluded:
    /// their output language is by design not the source language. The
    /// fixed tag is the pinned model language when one is set, else —
    /// for subtitle runs — the subtitle source language; the device
    /// language rides along as the prior and the fallback force tag.
    fn lang_guard(&self, task: Option<transcribe_cpp::Task>) -> LangGuard {
        if task.unwrap_or(self.task) != transcribe_cpp::Task::Transcribe {
            return LangGuard::inactive();
        }
        let fixed = self.pinned_language().or_else(|| {
            if task.is_some() {
                self.subtitle_source_language()
            } else {
                None
            }
        });
        let device = self
            .device_lang
            .clone()
            .filter(|tag| !tag.eq_ignore_ascii_case("auto"));
        LangGuard::new(fixed, device)
    }

    /// Run one batch piece and apply the script guard to its output: on
    /// a confident script mismatch, re-run the piece exactly once with
    /// the expected language forced and accept that output
    /// unconditionally. A failed retry keeps the original text — the
    /// guard must never make a piece worse than no guard at all.
    fn run_guarded(
        &mut self,
        samples: &[f32],
        task: Option<transcribe_cpp::Task>,
        guard: &mut LangGuard,
    ) -> Result<String, String> {
        let text = self.run_with_task(samples, task)?;
        let text = match guard.check(&text) {
            GuardAction::NoRetry => text,
            GuardAction::RetryWith(tag) => {
                log::warn!(
                    "asr language guard: piece script mismatches the expected \
                     language; re-running it once with '{tag}' forced"
                );
                match self.run_with_task_forced(samples, task, &tag) {
                    Ok(retried) => retried,
                    Err(e) => {
                        log::warn!(
                            "asr language guard: forced re-run failed ({e}); \
                             keeping the original piece"
                        );
                        text
                    }
                }
            }
        };
        guard.observe(&text);
        Ok(text)
    }

    /// The language guard for a finished streaming session — the batch
    /// guard's twin. A native-detect model running on Auto decides the
    /// language per session, and a short or ambiguous dictation can
    /// flip scripts («hola coma…» coming back in Greek letters); the
    /// stream was created with no language to force, so the remedy is
    /// the batch one: check the final's dominant script and, on a
    /// confident mismatch, re-run the retained session audio exactly
    /// once with the expected language forced, accepting that output.
    /// The retry runs before `correct_or_raw`, so the cleanup's spoken
    /// commands see the corrected language. Live partials are not
    /// revisited — only the delivered final is. Subtitle streams are
    /// exempt: their sessions are unbounded and their finals are
    /// emitted progressively. A failed retry keeps the streamed text —
    /// the guard must never make a session worse than no guard at all.
    fn guard_stream_final(
        &mut self,
        surface: StreamSurface,
        text: String,
        session_audio: &[f32],
    ) -> String {
        if surface != StreamSurface::Dictation || session_audio.is_empty() {
            return text;
        }
        let guard = self.lang_guard(None);
        guard_stream_text(&guard, text, |tag| {
            self.transcribe_forced(session_audio, tag)
        })
    }

    fn run_with_task(
        &mut self,
        samples: &[f32],
        task: Option<transcribe_cpp::Task>,
    ) -> Result<String, String> {
        self.run_with_task_hint(samples, task, None)
    }

    fn run_with_task_forced(
        &mut self,
        samples: &[f32],
        task: Option<transcribe_cpp::Task>,
        forced: &str,
    ) -> Result<String, String> {
        self.run_with_task_hint(samples, task, Some(forced.to_string()))
    }

    fn run_with_task_hint(
        &mut self,
        samples: &[f32],
        task: Option<transcribe_cpp::Task>,
        forced: Option<String>,
    ) -> Result<String, String> {
        let is_subtitle = task == Some(transcribe_cpp::Task::Transcribe);
        let task = task.unwrap_or(self.task);

        let mut hint = match forced {
            Some(tag) => Some(tag),
            None => {
                if is_subtitle {
                    self.subtitle_language()
                } else {
                    self.effective_language()
                }
            }
        };
        // Hoisted out of the retry loop: the terms cannot change
        // mid-run, and computing them here keeps the session borrow
        // below free of other `self` access.
        let vocabulary = self.bias_vocabulary();
        match &mut self.session {
            EngineSession::CrispAsr(session) => {
                // The session API has no Unsupported-language channel
                // and no task or vocabulary surface: the resolved hint
                // goes to `transcribe_lang` verbatim (or auto-detect
                // when there is none), and the session wrapper owns
                // the failure policy (recreate + one retry, then
                // degradation). The language guard above this call
                // works unchanged — it only sees texts and forced tags.
                session.transcribe(samples, hint.as_deref())
            }
            EngineSession::TranscribeCpp(session) => loop {
                let opts = transcribe_cpp::RunOptions {
                    language: hint.clone(),
                    task,
                    family: self.run_ext.clone(),
                    vocabulary: vocabulary.clone(),
                    ..Default::default()
                };
                match session.run(samples, &opts) {
                    Ok(t) => return Ok(t.text),
                    Err(transcribe_cpp::Error::Unsupported(msg)) if hint.is_some() => {
                        retry_primary_language(&mut hint, &msg);
                    }
                    Err(e) => return Err(e.to_string()),
                }
            },
        }
    }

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

        let mut effective_ctx = self.stream_ctx_right;
        let mut stream = loop {
            let run_opts = transcribe_cpp::RunOptions {
                language: hint.clone(),
                task,
                family: self.run_ext.clone(),
                // Accepted by the streaming entry point; the 0.6.0
                // streaming implementations ignore the field today
                // (Parakeet logs it once), so this is inert until the
                // library applies it — and free when it does.
                vocabulary: self.bias_vocabulary(),
                ..Default::default()
            };
            let stream_opts = transcribe_cpp::StreamOptions {
                family: self.stream_ext.clone(),
                ..Default::default()
            };
            let begun = match &mut self.session {
                EngineSession::TranscribeCpp(session) => session.stream(&run_opts, &stream_opts),
                // Unreachable in practice — `supports_streaming` is
                // false for CrispASR models and `run_stream` refuses
                // above — but the arm keeps the dispatch total: a
                // CrispASR model asked to stream gets the same error
                // any non-streaming model gets.
                EngineSession::CrispAsr(_) => {
                    return Err("this model does not support streaming".to_string());
                }
            };
            match begun {
                Ok(s) => break s,
                Err(transcribe_cpp::Error::Unsupported(msg)) if hint.is_some() => {
                    retry_primary_language(&mut hint, &msg);
                }

                // A model whose Parakeet stream rejects att_context_right must be
                // retried once with the model default, never fail the whole run.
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
        // Dictation sessions retain their audio so the language guard
        // can re-run the session once if the final comes back in the
        // wrong script (see `guard_stream_final`). Sessions are capped
        // (60 s on the recognition service, 300 s on the voice-session
        // surfaces), so the copy stays under ~19 MB — the streaming
        // pump keeps an equivalent copy for its batch fallback.
        // Subtitle streams are live and unbounded: they retain nothing
        // and stay exempt from the guard.
        let mut session_audio: Vec<f32> = Vec::new();
        let mut stopping = false;
        loop {
            chunk.clear();
            drain(&mut chunk);
            if surface == StreamSurface::Dictation {
                session_audio.extend_from_slice(&chunk);
            }
            if !chunk.is_empty() {
                total_fed += chunk.len();
                stream
                    .feed(&chunk)
                    .map_err(|e| format!("stream feed: {}", e))?;
                if !stopping {
                    let text = stream.text();
                    let shown = text.display();
                    let trimmed = shown.trim();
                    if !trimmed.is_empty() && trimmed != last_emitted {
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
            }

            if stopping {
                stream
                    .finalize()
                    .map_err(|e| format!("stream finalize: {}", e))?;
                let t = stream.text();
                let final_text = t.display().trim().to_string();
                // The stream holds the session's mutable borrow until
                // it is dropped, and the guard's forced re-run needs
                // the session — so the stream ends here, before the
                // guard runs. Nothing below uses it again.
                drop(stream);
                let final_text = self.guard_stream_final(surface, final_text, &session_audio);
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

            match rx.recv_timeout(std::time::Duration::from_millis(STREAM_TICK_MS)) {
                Ok(StreamCmd::Stop) => stopping = true,
                Ok(StreamCmd::Cancel) => {
                    stream.reset();
                    return Err("Canceled".to_string());
                }
                Err(crossbeam_channel::RecvTimeoutError::Timeout) => {}
                Err(crossbeam_channel::RecvTimeoutError::Disconnected) => {
                    log::debug!("stream command channel disconnected; canceling");
                    stream.reset();
                    return Err("Canceled".to_string());
                }
            }
        }
    }
}

static GLOBAL_ENGINE: Lazy<Mutex<Option<Arc<Mutex<Engine>>>>> = Lazy::new(|| Mutex::new(None));

/// Notified whenever an engine is published into GLOBAL_ENGINE,
/// so waiters (the streaming pump) sleep on a condvar instead of
/// polling (Rust B12 — the load path's own mechanism).
static ENGINE_PUBLISHED: Condvar = Condvar::new();

static STREAMING_CAPABLE: AtomicBool = AtomicBool::new(false);

static ACTIVE_CLIENTS: AtomicUsize = AtomicUsize::new(0);

/// The most recent transcription's text BEFORE any correction stage
/// ran on it (migration piece M7a): `transcribe_shared_with_task`
/// stashes the raw ASR output here on its way into `correct_or_raw`,
/// and the history layer pulls it through the AsrEngineBridge JNI
/// pair when it records the entry, so an entry can carry both what
/// the recogniser heard and what was finally delivered. The pull is
/// coherent because the AsrBusyGuard serialises transcriptions and
/// the recording happens synchronously from the delivery callback:
/// what is stashed is always the original of the transcription being
/// delivered. Only the latest one is kept — history records at
/// delivery time, never retrospectively.
static LAST_ORIGINAL: Mutex<Option<String>> = Mutex::new(None);

fn stash_last_original(text: &str) {
    let mut slot = LAST_ORIGINAL
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    *slot = Some(text.to_string());
}

pub fn last_original() -> Option<String> {
    LAST_ORIGINAL
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .clone()
}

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
    unsafe extern "C" {
        fn mallopt(param: libc::c_int, value: libc::c_int) -> libc::c_int;
    }
    // SAFETY: Bionic `mallopt` (API 26+) is thread-safe and returns 0 cleanly.
    unsafe {
        if mallopt(M_PURGE_ALL, 0) == 0 {
            let _ = mallopt(M_PURGE, 0);
        }
    }
}

#[cfg(not(target_os = "android"))]
fn purge_native_allocator() {}

static LOAD_STATE: Lazy<(Mutex<LoadState>, Condvar)> =
    Lazy::new(|| (Mutex::new(LoadState::Idle), Condvar::new()));

#[derive(Debug, Clone, PartialEq)]
enum LoadState {
    Idle,

    Loading,

    Done,

    Failed(String),
}

fn retry_primary_language(hint: &mut Option<String>, msg: &str) {
    if let Some(lang) = hint.take() {
        *hint = lang.split_once('-').map(|(primary, _)| primary.to_string());
        log::warn!(
            "language hint '{}' rejected ({}); retrying with {:?}",
            lang,
            msg,
            hint
        );
    }
}

/// Split a buffer into cold-run pieces of at most `MAX_RUN_SAMPLES`,
/// cutting at the quietest point near the cap, run each piece and join
/// the non-empty outputs with single spaces. Shared by the guarded
/// batch path and the streaming guard's forced re-run, so both split a
/// long buffer the same way.
fn transcribe_pieces(
    samples: &[f32],
    mut run_piece: impl FnMut(&[f32]) -> Result<String, String>,
) -> Result<String, String> {
    if samples.len() <= MAX_RUN_SAMPLES {
        return run_piece(samples);
    }

    let mut text = String::new();
    let mut rest: &[f32] = samples;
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
        let piece = run_piece(&rest[..take])?;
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

/// Decide a finished stream's fate under the language guard, running
/// `retry` (the forced re-run of the retained session audio) only on a
/// confident script mismatch. Split from `Engine::guard_stream_final`
/// so the decision is testable without a model.
fn guard_stream_text(
    guard: &LangGuard,
    text: String,
    mut retry: impl FnMut(&str) -> Result<String, String>,
) -> String {
    match guard.check(&text) {
        GuardAction::NoRetry => text,
        GuardAction::RetryWith(tag) => {
            log::warn!(
                "asr language guard: stream final script mismatches the expected \
                 language; re-running the session once with '{tag}' forced"
            );
            match retry(&tag) {
                Ok(retried) => retried,
                Err(e) => {
                    log::warn!(
                        "asr language guard: forced stream re-run failed ({e}); \
                         keeping the streamed text"
                    );
                    text
                }
            }
        }
    }
}

fn correct_or_raw(
    text: String,
    use_ephemeral: bool,
    dictation: bool,
    language: Option<String>,
) -> String {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        if dictation {
            // Dictation: the deterministic cleanup runs first
            // (aura_core::cleanup, the always-on on-device counterpart
            // of Wispr's cloud cleanup; the Settings toggle writes the
            // `dictation_cleanup` marker, absent means on), and the
            // proximity dictionary stage runs immediately after it,
            // here in the engine, before the text leaves for any
            // refinement — Handy's position (piece M6), which retired
            // the old arrangement where the dictionary was applied
            // last, on the Java side, at each surface's delivery
            // funnel. The two stages are independent: the cleanup's
            // toggle does not gate the dictionary, whose only gate is
            // an empty dictionary, as it has always been. What
            // protects a correction from the refinement now is the
            // refinement's own no-lexical-substitution rule. The whole
            // chain is fail-open: the catch_unwind around this function
            // returns the raw transcript if any stage panics — no
            // polishing stage may eat a dictation.
            // Cow, not a clone (Rust B11): with the cleanup off
            // the correction borrows the raw text; the owned copy
            // exists only when the cleanup actually produced one.
            let cleaned: std::borrow::Cow<'_, str> = if crate::corrector::cleanup_enabled() {
                std::borrow::Cow::Owned(crate::corrector::clean_dictation(
                    &text,
                    language.as_deref(),
                ))
            } else {
                std::borrow::Cow::Borrowed(&text)
            };
            crate::corrector::correct_persistent_only(&cleaned)
        } else {
            // Non-dictation pipelines (live subtitles, file transcription)
            // keep the corrector here: nothing runs after it there — no
            // cleanup, no refinement stage — so it is already their last
            // text transform, and their behaviour is unchanged.
            if use_ephemeral {
                crate::corrector::correct_if_enabled(&text)
            } else {
                crate::corrector::correct_persistent_only(&text)
            }
        }
    }))
    .unwrap_or_else(|_| {
        log::error!("corrector panicked; returning raw transcript");
        text
    })
}

fn guarded_transcription(
    panic_message: &str,
    transcribe: impl FnOnce() -> Result<String, String>,
) -> Result<String, String> {
    // A panic in the native engine must become an error result, and a poisoned
    // mutex is recovered instead of poisoning every later transcription.
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(transcribe)).unwrap_or_else(|_| {
        log::error!("{}", panic_message);
        Err("transcription failed unexpectedly, please try again".to_string())
    })
}

pub fn get_engine() -> Option<Arc<Mutex<Engine>>> {
    GLOBAL_ENGINE
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .clone()
}

/// Waits until an engine is published or `live` reports the
/// waiting session is over (Rust B12). The wait wakes on publish
/// and re-checks liveness at most every 100 ms.
pub fn wait_engine(live: &dyn Fn() -> bool) -> Option<Arc<Mutex<Engine>>> {
    let mut guard = GLOBAL_ENGINE.lock().unwrap_or_else(|p| p.into_inner());
    loop {
        if let Some(engine) = guard.as_ref() {
            return Some(engine.clone());
        }
        if !live() {
            return None;
        }
        let (g, _timeout) = ENGINE_PUBLISHED
            .wait_timeout(guard, std::time::Duration::from_millis(100))
            .unwrap_or_else(|p| p.into_inner());
        guard = g;
    }
}

pub fn transcribe_shared(engine: &Arc<Mutex<Engine>>, samples: Vec<f32>) -> Result<String, String> {
    transcribe_shared_with_task(engine, samples, None, true, true)
}

pub fn transcribe_file_shared(
    engine: &Arc<Mutex<Engine>>,
    samples: Vec<f32>,
) -> Result<String, String> {
    transcribe_shared_with_task(engine, samples, None, false, false)
}

pub fn transcribe_subtitle(
    engine: &Arc<Mutex<Engine>>,
    samples: Vec<f32>,
) -> Result<String, String> {
    transcribe_shared_with_task(
        engine,
        samples,
        Some(transcribe_cpp::Task::Transcribe),
        false,
        false,
    )
}

fn transcribe_shared_with_task(
    engine: &Arc<Mutex<Engine>>,
    samples: Vec<f32>,
    task: Option<transcribe_cpp::Task>,
    use_ephemeral: bool,
    dictation: bool,
) -> Result<String, String> {
    let _busy = AsrBusyGuard::acquire();
    let audio_secs = samples.len() as f64 / 16_000.0;
    let started = std::time::Instant::now();
    let result = guarded_transcription("transcription panicked; reporting as error", || {
        engine
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .transcribe_with_task(samples, task)
    });

    let language = engine
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .effective_language();
    let result = result.map(|text| {
        stash_last_original(&text);
        correct_or_raw(text, use_ephemeral, dictation, language)
    });
    log::info!(
        "transcribed {:.1}s audio in {:.2}s",
        audio_secs,
        started.elapsed().as_secs_f64()
    );
    result
}

pub fn transcribe_stream_shared(
    engine: &Arc<Mutex<Engine>>,
    rx: &crossbeam_channel::Receiver<StreamCmd>,
    drain: &mut dyn FnMut(&mut Vec<f32>),
    on_partial: &mut dyn FnMut(&str),
) -> Result<String, String> {
    stream_shared(engine, StreamSurface::Dictation, rx, drain, on_partial)
}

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
    let result = guarded_transcription(
        "streaming transcription panicked; reporting as error",
        || {
            engine
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner())
                .run_stream(surface, rx, drain, on_partial)
        },
    );
    let language = engine
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .effective_language();
    result.map(|text| {
        correct_or_raw(
            text,
            surface != StreamSurface::Subtitle,
            surface == StreamSurface::Dictation,
            language,
        )
    })
}

pub fn supports_streaming_shared(engine: &Arc<Mutex<Engine>>) -> bool {
    let guard = engine.lock().unwrap_or_else(|p| p.into_inner());
    guard.supports_streaming()
}

pub fn is_streaming_capable() -> bool {
    STREAMING_CAPABLE.load(Ordering::SeqCst)
}

pub fn is_engine_loaded() -> bool {
    GLOBAL_ENGINE
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .is_some()
}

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
    if let Some(engine_arc) = dropped {
        // Wait out any work still holding this engine before dropping it.
        // A transcription or stream in flight keeps its own `Arc` clone, so
        // dropping only the global slot would leave the old model resident
        // alongside the replacement the next `ensure_loaded` installs —
        // two engines, two loaded models, one memory peak too many.
        // `GLOBAL_ENGINE` no longer hands this instance out, so the mutex
        // is only contended by work already in flight, which ends with its
        // session; the contract is that `reset` returns with the old
        // engine fully gone.
        let engine_guard = engine_arc.lock().unwrap_or_else(|p| p.into_inner());
        drop(engine_guard);
        drop(engine_arc);
    }
    purge_native_allocator();
}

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

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_AsrEngineBridge_nativeUnloadIfIdle(
    env: JNIEnv,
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
    unloaded.into()
}

/// The cross-dictation scratch signal: whether a finished dictation
/// text is the scratch command (`borra eso` / "scratch that") and
/// nothing else. The deterministic cleanup deliberately never erases a
/// lone dictation, so a surface that owns an earlier delivery asks
/// here — before any post-processing — and, on true, takes back its
/// own previous insertion instead of delivering the command as text.
/// Any failure answers false: a detection problem must never delete
/// user text or swallow a dictation.
///
/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_AsrEngineBridge_nativeIsScratchCommand(
    mut env: JNIEnv,
    _class: jni::objects::JClass,
    text: jni::objects::JString,
) -> jni::sys::jboolean {
    let input = {
        match env.get_string(&text) {
            Ok(s) => Some(String::from(s)),
            Err(_) => None,
        }
    };
    let input = match input {
        Some(s) => s,
        None => {
            crate::jni_util::clear_exception(&mut env, "nativeIsScratchCommand get_string");
            return jni::sys::JNI_FALSE;
        }
    };
    let scratch = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        crate::corrector::is_scratch_command(&input)
    }))
    .unwrap_or_else(|_| {
        log::error!("AsrEngineBridge.nativeIsScratchCommand panicked; answering false");
        false
    });
    scratch.into()
}

/// The M7a pull: the last transcription's pre-correction original
/// (see `LAST_ORIGINAL`), or null when nothing has been transcribed
/// yet in this process. Any failure answers null: a missing original
/// degrades a history entry to its final text alone, never to an
/// error the surface must handle.
///
/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_AsrEngineBridge_nativeLastOriginal(
    mut env: JNIEnv,
    _class: jni::objects::JClass,
) -> jni::sys::jstring {
    let original = std::panic::catch_unwind(last_original).unwrap_or_else(|_| {
        log::error!("AsrEngineBridge.nativeLastOriginal panicked; answering null");
        None
    });
    match original {
        Some(text) => match env.new_string(text) {
            Ok(jstring) => jstring.into_raw(),
            Err(_) => {
                crate::jni_util::clear_exception(&mut env, "nativeLastOriginal new_string");
                std::ptr::null_mut()
            }
        },
        None => std::ptr::null_mut(),
    }
}

/// The proximity substitutions the latest transcription claimed
/// (piece M7c), encoded for the history entry: pairs joined by
/// U+0002, each pair `heard` U+0001 `written`. Null when the latest
/// transcription claimed none. A pair containing a separator is
/// skipped — the control characters cannot appear in ASR output,
/// so this never fires in practice.
pub fn last_substitutions_encoded() -> Option<String> {
    let substitutions = aura_core::last_substitutions();
    let mut pairs = Vec::new();
    for substitution in substitutions {
        if substitution.heard.contains(['\u{1}', '\u{2}'])
            || substitution.written.contains(['\u{1}', '\u{2}'])
        {
            continue;
        }
        pairs.push(format!(
            "{}\u{1}{}",
            substitution.heard, substitution.written
        ));
    }
    if pairs.is_empty() {
        None
    } else {
        Some(pairs.join("\u{2}"))
    }
}

/// JNI pull for [`last_substitutions_encoded`], the companion of
/// `nativeLastOriginal`: the history reads it on the delivery
/// callback, next to the original (piece M7c).
///
/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_AsrEngineBridge_nativeLastSubstitutions(
    mut env: JNIEnv,
    _class: jni::objects::JClass,
) -> jni::sys::jstring {
    let encoded = std::panic::catch_unwind(last_substitutions_encoded).unwrap_or_else(|_| {
        log::error!("AsrEngineBridge.nativeLastSubstitutions panicked; answering null");
        None
    });
    match encoded {
        Some(text) => match env.new_string(text) {
            Ok(jstring) => jstring.into_raw(),
            Err(_) => {
                crate::jni_util::clear_exception(&mut env, "nativeLastSubstitutions new_string");
                std::ptr::null_mut()
            }
        },
        None => std::ptr::null_mut(),
    }
}

fn notify_status(env: &mut JNIEnv, obj: &JObject, msg: &str) {
    crate::jni_util::notify_status(env, obj, msg);
}

pub fn preload_in_background(target_ref: &JvmGlobalRef) {
    let target_ref = target_ref.clone();
    std::thread::spawn(move || {
        let _ = ensure_loaded_from_thread(&target_ref);
    });
}

pub fn ensure_loaded(env: &mut JNIEnv, context: &JObject) -> Result<(), String> {
    let context_ref = JvmGlobalRef::new(env, context).map_err(|e| e.to_string())?;
    ensure_loaded_from_thread(&context_ref)
}

pub fn ensure_loaded_from_thread(target_ref: &JvmGlobalRef) -> Result<(), String> {
    let jvm = target_ref.jvm();
    let notify = |msg: &str| {
        if let Ok(mut env) = jvm.attach_current_thread() {
            notify_status(&mut env, target_ref.as_obj(), msg);
        }
    };

    if is_engine_loaded() {
        notify("Ready");
        return Ok(());
    }

    let (lock, cvar) = &*LOAD_STATE;
    let mut state = lock.lock().unwrap_or_else(|p| p.into_inner());

    if is_engine_loaded() {
        drop(state);
        notify("Ready");
        return Ok(());
    }

    match &*state {
        LoadState::Loading => {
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
            *state = LoadState::Loading;
            drop(state);

            let result = match jvm.attach_current_thread() {
                Ok(mut env) => std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
                    do_load(&mut env, target_ref.as_obj())
                }))
                .unwrap_or_else(|_| {
                    log::error!("model load panicked; reporting failure for retry");
                    Err("model load failed unexpectedly, please try again".to_string())
                }),
                _ => Err("Failed to attach JNI thread".to_string()),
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

fn performance_core_count() -> i32 {
    let mut freqs: Vec<u64> = Vec::new();
    for i in 0..64 {
        let path = format!("/sys/devices/system/cpu/cpu{i}/cpufreq/cpuinfo_max_freq");
        let Ok(s) = std::fs::read_to_string(&path) else {
            continue;
        };
        let Ok(f) = s.trim().parse::<u64>() else {
            continue;
        };
        freqs.push(f);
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

#[cfg(target_arch = "aarch64")]
fn check_cpu_features() -> Result<(), String> {
    const HWCAP_ASIMHP: libc::c_ulong = 1 << 10;

    const HWCAP_ASIMDDP: libc::c_ulong = 1 << 20;

    // SAFETY: getauxval is a pure read of the process auxiliary vector and
    // AT_HWCAP is always present, so it cannot fault or mutate anything.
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

fn install_engine(engine: Engine) -> &'static str {
    let status = engine.ready_status;
    STREAMING_CAPABLE.store(engine.supports_streaming, Ordering::SeqCst);
    *GLOBAL_ENGINE.lock().unwrap_or_else(|p| p.into_inner()) = Some(Arc::new(Mutex::new(engine)));
    ENGINE_PUBLISHED.notify_all();
    status
}

fn read_config(path: &Path) -> Option<String> {
    let s = std::fs::read_to_string(path).ok()?;
    let s = s.trim();
    if s.is_empty() {
        None
    } else {
        Some(s.to_string())
    }
}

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

    let language = read_config(&files_dir.join(MODEL_LANGUAGE_FILE))
        .filter(|l| !l.eq_ignore_ascii_case("auto"));

    let device_lang = read_config(&files_dir.join(DEVICE_LANGUAGE_FILE));
    let translate = files_dir.join(MODEL_TRANSLATE_FILE).exists();
    let threads = read_config(&files_dir.join(MODEL_THREADS_FILE))
        .and_then(|s| s.parse::<i32>().ok())
        .filter(|&n| n > 0)
        // Clamped to the autodetect range (Rust B4): the value
        // used to go to the session unchecked, so a corrupt marker
        // could ask the engine for an absurd thread count.
        .map(|n| n.clamp(1, 4))
        .unwrap_or_else(performance_core_count);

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

    crate::corrector::set_files_dir(&files_dir);

    if let Some(name) = read_config(&files_dir.join(ACTIVE_MODEL_FILE)) {
        let path = files_dir.join("models").join(&name);
        notify_status(env, context, &format!("Loading model {}...", name));
        return match Engine::load(EngineLoadParams {
            model_path: &path,
            language,
            device_lang,
            translate,
            threads,
            stream_ctx_right,
            lang_file: &files_dir.join(MODEL_LANGUAGE_FILE),
            backend_marker: &hardware_backend,
        }) {
            Ok(engine) => {
                notify_status(env, context, install_engine(engine));
                Ok(())
            }
            Err(e) => {
                log::error!("Imported model {} failed to load: {}", path.display(), e);
                let msg = format!("Error loading {}: {}", name, e);
                notify_status(env, context, &msg);
                Err(msg)
            }
        };
    }

    // No model is bundled with the app: without an imported model there is
    // nothing to load, so say so instead of probing assets that cannot exist.
    let msg = "no model installed".to_string();
    notify_status(env, context, &format!("Error: {}", msg));
    Err(msg)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    // Piece M7a: the original stash keeps only the latest
    // transcription's pre-correction text, verbatim. One test drives
    // the whole sequence: the slot is process-global, so splitting
    // the assertions across tests would race the other tests here.
    #[test]
    fn last_original_keeps_only_the_latest_text() {
        stash_last_original("pica polla sí");
        assert_eq!(last_original().as_deref(), Some("pica polla sí"));
        stash_last_original("segunda transcripción");
        assert_eq!(last_original().as_deref(), Some("segunda transcripción"));
    }

    // Piece M7c: the stage's substitution record, encoded for the
    // history pull. One test drives the whole sequence for the same
    // process-global reason as the original stash above; no other
    // test in this binary runs the proximity stage.
    #[test]
    fn last_substitutions_encoded_reflects_the_latest_correction() {
        let dict = aura_core::parse_dict("Kubernetes");
        assert_eq!(
            aura_core::correct("uso kubernets a diario", &dict),
            "uso Kubernetes a diario"
        );
        assert_eq!(
            last_substitutions_encoded().as_deref(),
            Some("kubernets\u{1}Kubernetes")
        );
        // A run claiming nothing replaces the record with none.
        assert_eq!(
            aura_core::correct("texto sin nada", &dict),
            "texto sin nada"
        );
        assert_eq!(last_substitutions_encoded(), None);
    }

    // The exact output of the device round that motivated the streaming
    // guard: Spanish speech («hola coma prueba punto») delivered by a
    // native-detect model in Greek letters.
    const GREEK_FLIP: &str = "Όλα κόμμα preva";
    const SPANISH_FINAL: &str = "hola coma prueba punto";

    #[test]
    fn stream_guard_retries_a_greek_flip_with_the_device_language() {
        let guard = LangGuard::new(None, Some("es-ES".to_string()));
        let seen_tag = RefCell::new(String::new());
        let text = guard_stream_text(&guard, GREEK_FLIP.to_string(), |tag| {
            *seen_tag.borrow_mut() = tag.to_string();
            Ok(SPANISH_FINAL.to_string())
        });
        assert_eq!(seen_tag.borrow().as_str(), "es-ES");
        assert_eq!(text, SPANISH_FINAL);
    }

    #[test]
    fn stream_guard_retries_a_greek_flip_with_the_pinned_language() {
        let guard = LangGuard::new(Some("es".to_string()), None);
        let text = guard_stream_text(&guard, GREEK_FLIP.to_string(), |tag| {
            assert_eq!(tag, "es");
            Ok(SPANISH_FINAL.to_string())
        });
        assert_eq!(text, SPANISH_FINAL);
    }

    #[test]
    fn stream_guard_keeps_the_streamed_text_when_the_retry_fails() {
        let guard = LangGuard::new(None, Some("es-ES".to_string()));
        let text = guard_stream_text(&guard, GREEK_FLIP.to_string(), |_| {
            Err("model gone".to_string())
        });
        assert_eq!(text, GREEK_FLIP);
    }

    #[test]
    fn stream_guard_leaves_a_matching_final_untouched() {
        let guard = LangGuard::new(None, Some("es-ES".to_string()));
        let retried = std::cell::Cell::new(false);
        let text = guard_stream_text(&guard, SPANISH_FINAL.to_string(), |_| {
            retried.set(true);
            Ok("unreachable".to_string())
        });
        assert_eq!(text, SPANISH_FINAL);
        assert!(!retried.get());
    }

    #[test]
    fn stream_guard_without_any_language_stays_silent() {
        // Auto with no device prior: nothing to expect, nothing to force.
        let guard = LangGuard::new(None, None);
        let retried = std::cell::Cell::new(false);
        let text = guard_stream_text(&guard, GREEK_FLIP.to_string(), |_| {
            retried.set(true);
            Ok("unreachable".to_string())
        });
        assert_eq!(text, GREEK_FLIP);
        assert!(!retried.get());
    }

    #[test]
    fn pieces_run_a_short_buffer_in_one_piece() {
        let samples = vec![0.25f32; 32_000];
        let calls = RefCell::new(0usize);
        let text = transcribe_pieces(&samples, |piece| {
            *calls.borrow_mut() += 1;
            assert_eq!(piece.len(), 32_000);
            Ok("hola".to_string())
        })
        .expect("one piece runs");
        assert_eq!(text, "hola");
        assert_eq!(*calls.borrow(), 1);
    }

    #[test]
    fn pieces_split_a_long_buffer_at_the_cap_and_join_with_spaces() {
        let samples = vec![0.5f32; MAX_RUN_SAMPLES + 160_000];
        let lengths = RefCell::new(Vec::new());
        let text = transcribe_pieces(&samples, |piece| {
            lengths.borrow_mut().push(piece.len());
            Ok("pieza".to_string())
        })
        .expect("pieces run");
        let lengths = lengths.borrow();
        assert_eq!(lengths.len(), 2);
        assert!(lengths.iter().all(|&len| len <= MAX_RUN_SAMPLES));
        assert_eq!(lengths.iter().sum::<usize>(), samples.len());
        assert_eq!(text, "pieza pieza");
    }

    #[test]
    fn pieces_skip_empty_outputs_and_propagate_errors() {
        let samples = vec![0.5f32; MAX_RUN_SAMPLES + 160_000];
        let call = RefCell::new(0usize);
        let text = transcribe_pieces(&samples, |_| {
            let mut call = call.borrow_mut();
            *call += 1;
            Ok(if *call == 1 {
                String::new()
            } else {
                "hola".to_string()
            })
        })
        .expect("pieces run");
        assert_eq!(text, "hola");

        let failing = transcribe_pieces(&samples[..100], |_| Err("boom".to_string()));
        assert_eq!(failing, Err("boom".to_string()));
    }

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
