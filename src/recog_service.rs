use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use jni::JNIEnv;
use jni::objects::{JClass, JObject};
use once_cell::sync::Lazy;

use crate::audio::{EndpointVad, SendStream, StreamOutcome};
use crate::engine;
use crate::jni_util::{self, JvmGlobalRef};

const MIN_SPEECH_LEVEL: f32 = 0.12;

const SPEECH_MARGIN: f32 = 0.08;

const SILENCE_MS: u64 = 1500;

const MIN_SPEECH_SAMPLES: usize = 1_600;

const NO_SPEECH_TIMEOUT_MS: u64 = 7000;

const MAX_SESSION_MS: u64 = 60000;

const LEVEL_UPDATE_MS: u64 = 100;

const ERROR_AUDIO: i32 = 3;
const ERROR_SERVER: i32 = 4;
const ERROR_NO_MATCH: i32 = 7;

struct Endpoint {
    session_id: i32,
    audio_buffer: Mutex<Vec<f32>>,

    total_pushed: AtomicUsize,
    last_level_sent_ms: AtomicU64,
    vad: EndpointVad,
    finalized: AtomicBool,
    cancelled: AtomicBool,

    stream_cmd_tx: Mutex<Option<crossbeam_channel::Sender<crate::engine::StreamCmd>>>,

    streaming_active: AtomicBool,

    stream_lock: Mutex<()>,
    jvm: Arc<jni::JavaVM>,
    target: JvmGlobalRef,
    _busy: engine::AsrBusyGuard,
}

struct Session {
    shared: Arc<Endpoint>,
    stream: Arc<Mutex<Option<SendStream>>>,
}

static SESSION: Lazy<Mutex<Option<Session>>> = Lazy::new(|| Mutex::new(None));

fn send_cmd(
    slot: &Mutex<Option<crossbeam_channel::Sender<crate::engine::StreamCmd>>>,
    cmd: crate::engine::StreamCmd,
) {
    if let Some(tx) = slot.lock().unwrap_or_else(|p| p.into_inner()).clone() {
        let _ = tx.send(cmd);
    }
}

fn call_rms(env: &mut JNIEnv, obj: &JObject, rms_db: f32, session_id: i32) {
    jni_util::call_and_clear(
        env,
        obj,
        "onRmsChanged",
        "(FI)V",
        &[rms_db.into(), session_id.into()],
    );
}

fn call_error(env: &mut JNIEnv, obj: &JObject, code: i32, session_id: i32) {
    jni_util::call_and_clear(
        env,
        obj,
        "onError",
        "(II)V",
        &[code.into(), session_id.into()],
    );
}

fn call_text(env: &mut JNIEnv, obj: &JObject, method: &str, text: &str, session_id: i32) {
    match env.new_string(text) {
        Ok(jtxt) => {
            jni_util::call_and_clear(
                env,
                obj,
                method,
                "(Ljava/lang/String;I)V",
                &[(&jtxt).into(), session_id.into()],
            );
        }
        Err(e) => {
            log::warn!("Could not allocate {} text: {}", method, e);
            jni_util::clear_exception(env, method);
        }
    }
}

fn call_results(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    call_text(env, obj, "onResults", text, session_id);
}

fn call_partial(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    call_text(env, obj, "onPartialText", text, session_id);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_VoiceRecognitionService_initNative(
    env: JNIEnv,
    _class: JClass,
    service: JObject,
) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );

    let target_ref = match JvmGlobalRef::new(&env, &service) {
        Ok(r) => r,
        Err(_) => return,
    };

    engine::preload_in_background(&target_ref);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_VoiceRecognitionService_startListening(
    mut env: JNIEnv,
    _class: JClass,
    service: JObject,
    session_id: jni::sys::jint,
) {
    let jvm = match env.get_java_vm() {
        Ok(vm) => Arc::new(vm),
        Err(_) => return,
    };
    let target = match JvmGlobalRef::with_jvm(jvm.clone(), &env, &service) {
        Ok(r) => r,
        Err(_) => return,
    };

    {
        let mut guard = SESSION.lock().unwrap_or_else(|p| p.into_inner());
        if let Some(old) = guard.take() {
            old.shared.cancelled.store(true, Ordering::SeqCst);
            old.shared.finalized.store(true, Ordering::SeqCst);
            send_cmd(&old.shared.stream_cmd_tx, crate::engine::StreamCmd::Cancel);
            *old.stream.lock().unwrap_or_else(|p| p.into_inner()) = None;
        }
    }

    let shared = Arc::new(Endpoint {
        session_id,
        audio_buffer: Mutex::new(Vec::new()),
        total_pushed: AtomicUsize::new(0),
        last_level_sent_ms: AtomicU64::new(0),
        vad: EndpointVad::new(MIN_SPEECH_LEVEL, SPEECH_MARGIN, MIN_SPEECH_SAMPLES),
        finalized: AtomicBool::new(false),
        cancelled: AtomicBool::new(false),
        stream_cmd_tx: Mutex::new(None),
        streaming_active: AtomicBool::new(false),
        stream_lock: Mutex::new(()),
        jvm: jvm.clone(),
        target,
        _busy: engine::AsrBusyGuard::acquire(),
    });
    let stream_holder: Arc<Mutex<Option<SendStream>>> = Arc::new(Mutex::new(None));

    let cb_shared = shared.clone();
    let stream = crate::audio::open_mic_16k_mono(
        move |data: &[f32], _: &cpal::InputCallbackInfo| audio_callback(&cb_shared, data),
        |e| log::error!("RecognitionService stream error: {}", e),
    );
    let stream = match stream {
        Ok(stream) => stream,
        Err(e) => {
            log::error!("Microphone unavailable: {}", e);
            call_error(
                &mut env,
                shared.target.as_obj(),
                ERROR_AUDIO,
                shared.session_id,
            );
            return;
        }
    };
    *stream_holder.lock().unwrap_or_else(|p| p.into_inner()) = Some(stream);

    jni_util::call_and_clear(
        &mut env,
        shared.target.as_obj(),
        "onReadyForSpeech",
        "(I)V",
        &[shared.session_id.into()],
    );

    if !engine::is_engine_loaded() {
        engine::preload_in_background(&shared.target);
    }

    let mon_shared = shared.clone();
    let mon_stream = stream_holder.clone();
    std::thread::spawn(move || endpoint_monitor(mon_shared, mon_stream));

    let (cmd_tx, cmd_rx) = crossbeam_channel::unbounded::<crate::engine::StreamCmd>();
    *shared
        .stream_cmd_tx
        .lock()
        .unwrap_or_else(|p| p.into_inner()) = Some(cmd_tx);

    let pump_shared = shared.clone();
    std::thread::spawn(move || streaming_pump(pump_shared, cmd_rx));

    *SESSION.lock().unwrap_or_else(|p| p.into_inner()) = Some(Session {
        shared,
        stream: stream_holder,
    });
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_VoiceRecognitionService_stopListening(
    _env: JNIEnv,
    _class: JClass,
) {
    let session = SESSION
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .as_ref()
        .map(|s| (s.shared.clone(), s.stream.clone()));
    if let Some((shared, stream)) = session {
        std::thread::spawn(move || finalize(shared, stream));
    }
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_VoiceRecognitionService_cancelNative(
    _env: JNIEnv,
    _class: JClass,
) {
    let mut guard = SESSION.lock().unwrap_or_else(|p| p.into_inner());
    if let Some(session) = guard.as_ref() {
        session.shared.cancelled.store(true, Ordering::SeqCst);
        session.shared.finalized.store(true, Ordering::SeqCst);
        send_cmd(
            &session.shared.stream_cmd_tx,
            crate::engine::StreamCmd::Cancel,
        );
        *session.stream.lock().unwrap_or_else(|p| p.into_inner()) = None;
    }
    *guard = None;
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_VoiceRecognitionService_destroyNative(
    env: JNIEnv,
    class: JClass,
) {
    unsafe {
        Java_com_marodriguezd_auratranscribe_VoiceRecognitionService_cancelNative(env, class);
    }
}

fn audio_callback(shared: &Arc<Endpoint>, data: &[f32]) {
    if shared.finalized.load(Ordering::SeqCst) {
        return;
    }

    shared
        .audio_buffer
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .extend_from_slice(data);
    shared.total_pushed.fetch_add(data.len(), Ordering::SeqCst);

    let rms = crate::audio::fast_rms(data);
    let level = (rms * 6.0).clamp(0.0, 1.0);

    if shared.vad.observe(data.len(), level)
        && let Ok(mut env) = shared.jvm.attach_current_thread_permanently()
    {
        jni_util::call_and_clear(
            &mut env,
            shared.target.as_obj(),
            "onBeginningOfSpeech",
            "(I)V",
            &[shared.session_id.into()],
        );
    }

    let now_ms = shared.vad.elapsed_ms();
    let last = shared.last_level_sent_ms.load(Ordering::Relaxed);
    if now_ms >= last + LEVEL_UPDATE_MS {
        shared.last_level_sent_ms.store(now_ms, Ordering::Relaxed);
        if let Ok(mut env) = shared.jvm.attach_current_thread_permanently() {
            call_rms(
                &mut env,
                shared.target.as_obj(),
                level * 10.0,
                shared.session_id,
            );
        }
    }
}

fn endpoint_monitor(shared: Arc<Endpoint>, stream: Arc<Mutex<Option<SendStream>>>) {
    loop {
        std::thread::sleep(Duration::from_millis(100));

        if shared.cancelled.load(Ordering::SeqCst) || shared.finalized.load(Ordering::SeqCst) {
            return;
        }

        if shared
            .vad
            .expired(SILENCE_MS, NO_SPEECH_TIMEOUT_MS, MAX_SESSION_MS)
        {
            finalize(shared, stream);
            return;
        }
    }
}

fn streaming_pump(
    shared: Arc<Endpoint>,
    rx: crossbeam_channel::Receiver<crate::engine::StreamCmd>,
) {
    let Some(mut env) = jni_util::attach_thread(&shared.jvm, "recognition service") else {
        crate::audio::stop_streaming(&shared.stream_lock, &shared.streaming_active);
        return;
    };
    let target = shared.target.as_obj();
    let outcome = crate::audio::run_streaming_pump(
        &mut env,
        || !shared.finalized.load(Ordering::SeqCst) && !shared.cancelled.load(Ordering::SeqCst),
        || shared.cancelled.load(Ordering::SeqCst),
        &shared.target,
        &shared.audio_buffer,
        &rx,
        &shared.stream_lock,
        &shared.streaming_active,
        |local_env, local_target, text| {
            call_partial(local_env, local_target, text, shared.session_id);
        },
    );

    match outcome {
        StreamOutcome::Completed { text, .. } => {
            if !shared.cancelled.load(Ordering::SeqCst) {
                if !text.trim().is_empty() {
                    call_results(&mut env, target, &text, shared.session_id);
                } else {
                    call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id);
                }
            }
            clear_session(&shared);
        }
        StreamOutcome::Canceled => clear_session(&shared),
        StreamOutcome::Skipped => {}
        StreamOutcome::Failed {
            message,
            handed_off,
            fallback,
        } => {
            if handed_off || shared.cancelled.load(Ordering::SeqCst) {
                return;
            }
            match fallback {
                None => {
                    log::error!("Streaming failed: {}", message);
                    call_error(&mut env, target, ERROR_SERVER, shared.session_id);
                }
                Some(Ok(text)) if !text.trim().is_empty() => {
                    if !shared.cancelled.load(Ordering::SeqCst) {
                        call_results(&mut env, target, &text, shared.session_id);
                    }
                }
                Some(Ok(_)) => {
                    if !shared.cancelled.load(Ordering::SeqCst) {
                        call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id);
                    }
                }
                Some(Err(error)) => {
                    log::error!("Transcription failed: {}", error);
                    if !shared.cancelled.load(Ordering::SeqCst) {
                        call_error(&mut env, target, ERROR_SERVER, shared.session_id);
                    }
                }
            }
            clear_session(&shared);
        }
    }
}

fn finalize(shared: Arc<Endpoint>, stream: Arc<Mutex<Option<SendStream>>>) {
    if shared
        .finalized
        .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
        .is_err()
    {
        return;
    }

    *stream.lock().unwrap_or_else(|p| p.into_inner()) = None;

    let Some(mut env) = jni_util::attach_thread(&shared.jvm, "recognition service stream") else {
        send_cmd(&shared.stream_cmd_tx, crate::engine::StreamCmd::Cancel);
        clear_session(&shared);
        return;
    };
    let target = shared.target.as_obj();

    let speech = shared.vad.started_talking();
    if speech {
        jni_util::call_and_clear(
            &mut env,
            target,
            "onEndOfSpeech",
            "(I)V",
            &[shared.session_id.into()],
        );
    }

    if shared.total_pushed.load(Ordering::SeqCst) < 3200 {
        send_cmd(&shared.stream_cmd_tx, crate::engine::StreamCmd::Cancel);
        call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id);
        clear_session(&shared);
        return;
    }

    if engine::get_engine().is_none() && engine::ensure_loaded(&mut env, target).is_err() {
        call_error(&mut env, target, ERROR_SERVER, shared.session_id);
        clear_session(&shared);
        return;
    }

    // The streaming/batch decision and the buffer claim happen under
    // `stream_lock`, the same lock the pump holds while flipping
    // `streaming_active` on in `run_streaming_pump`. The pump either
    // activated before this block (and is handed `Stop` below) or it has
    // not: then the buffer is already claimed here, and the queued `Cancel`
    // guarantees the pump can never slip into `run_stream` afterwards and
    // hold the engine mutex waiting for a command the batch path would
    // never send — that deadlock used to hang every ASR surface until the
    // process restarted.
    let buffer = {
        let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        match finalize_path(shared.streaming_active.load(Ordering::SeqCst)) {
            FinalizePath::StopStreaming => {
                send_cmd(&shared.stream_cmd_tx, crate::engine::StreamCmd::Stop);
                return;
            }
            FinalizePath::Batch => {
                send_cmd(&shared.stream_cmd_tx, crate::engine::StreamCmd::Cancel);
                let mut guard = shared
                    .audio_buffer
                    .lock()
                    .unwrap_or_else(|p| p.into_inner());
                std::mem::take(&mut *guard)
            }
        }
    };
    match engine::get_engine() {
        Some(eng_arc) => {
            let res = engine::transcribe_shared(&eng_arc, buffer);
            match res {
                Ok(text) if !text.trim().is_empty() => {
                    call_results(&mut env, target, &text, shared.session_id)
                }
                Ok(_) => call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id),
                Err(e) => {
                    log::error!("Transcription failed: {}", e);
                    call_error(&mut env, target, ERROR_SERVER, shared.session_id);
                }
            }
        }
        None => call_error(&mut env, target, ERROR_SERVER, shared.session_id),
    }

    clear_session(&shared);
}

/// How `finalize` ends a session once it owns the end-of-session decision.
#[derive(Debug, PartialEq, Eq)]
enum FinalizePath {
    /// Streaming is live and owns the engine: hand it `Stop` and let the
    /// pump deliver the result and clear the session.
    StopStreaming,
    /// No stream is active: claim the recorded buffer and transcribe it on
    /// the batch path; the pump is cancelled so it can never start a stream
    /// against this decision.
    Batch,
}

fn finalize_path(streaming_active: bool) -> FinalizePath {
    if streaming_active {
        FinalizePath::StopStreaming
    } else {
        FinalizePath::Batch
    }
}

fn clear_session(shared: &Arc<Endpoint>) {
    let mut guard = SESSION.lock().unwrap_or_else(|p| p.into_inner());
    if let Some(s) = guard.as_ref()
        && Arc::ptr_eq(&s.shared, shared)
    {
        *guard = None;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    // Regression coverage for the finalize decision: an active stream owns
    // the engine and must be stopped, never raced by a batch transcription;
    // without a stream, finalize takes the batch path (and cancels the
    // pump) instead of leaving a stream to start against its decision.
    #[test]
    fn finalize_stops_an_active_stream_instead_of_transcribing() {
        assert_eq!(finalize_path(true), FinalizePath::StopStreaming);
    }

    #[test]
    fn finalize_takes_the_batch_path_when_no_stream_is_active() {
        assert_eq!(finalize_path(false), FinalizePath::Batch);
    }
}
