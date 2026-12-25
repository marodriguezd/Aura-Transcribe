use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use jni::JNIEnv;
use jni::objects::JObject;

use crate::audio::{EndpointVad, SendStream, StreamOutcome};
use crate::engine;
use crate::jni_util::JvmGlobalRef;

const MIN_SPEECH_LEVEL: f32 = 0.05;

const SPEECH_MARGIN: f32 = 0.04;

const AUTO_STOP_SILENCE_MS: u64 = 2000;

const MIN_SPEECH_SAMPLES: usize = 1_600;

const AUTO_STOP_NO_SPEECH_MS: u64 = 8000;

const MAX_SESSION_MS: u64 = 300_000;

pub struct VoiceSessionState {
    pub stream: Option<SendStream>,
    pub audio_buffer: Arc<Mutex<Vec<f32>>>,
    pub jvm: Arc<jni::JavaVM>,
    pub target_ref: JvmGlobalRef,

    pub session_id: i32,
    pub last_level_sent_ms: Arc<AtomicU64>,

    pub session_active: Arc<AtomicBool>,

    pub session_cancelled: Arc<AtomicBool>,

    pub stream_cmd_tx: Mutex<Option<crossbeam_channel::Sender<crate::engine::StreamCmd>>>,

    pub streaming_active: Arc<AtomicBool>,

    pub stream_lock: Arc<Mutex<()>>,

    pub ephemeral_gen: u64,

    pub busy_guard: Option<engine::AsrBusyGuard>,
}

use crate::jni_util::{
    attach_thread, notify_level_with_session, notify_partial_with_session,
    notify_status_with_session, notify_text_with_session,
};

pub struct VoiceSessionSlot {
    state: Mutex<Option<VoiceSessionState>>,
}

impl Default for VoiceSessionSlot {
    fn default() -> Self {
        Self::new()
    }
}

impl VoiceSessionSlot {
    pub const fn new() -> Self {
        Self {
            state: Mutex::new(None),
        }
    }

    fn lock(&self) -> std::sync::MutexGuard<'_, Option<VoiceSessionState>> {
        self.state.lock().unwrap_or_else(|p| p.into_inner())
    }

    pub fn init(&self, env: JNIEnv, target: JObject) {
        if let Some(state) = init_session(env, target) {
            *self.lock() = Some(state);
        }
    }

    pub fn cleanup(&self, clear_context: bool) {
        if clear_context {
            crate::corrector::clear_ephemeral_context();
        }
        *self.lock() = None;
    }

    pub fn start(&self, env: JNIEnv, auto_stop: bool, session_id: i32, clear_context: bool) {
        if let Some(state) = self.lock().as_mut() {
            if clear_context {
                crate::corrector::clear_ephemeral_context();
            }
            start_recording(env, state, auto_stop, session_id);
        }
    }

    pub fn stop(&self, env: JNIEnv) {
        if let Some(state) = self.lock().as_mut() {
            stop_recording(env, state);
        }
    }

    pub fn cancel(&self, env: JNIEnv) {
        if let Some(state) = self.lock().as_mut() {
            cancel_recording(env, state);
        }
    }
}

/// The five JNI exports every voice-session bridge shares, generated
/// once here instead of being spelled out per surface (the floating
/// overlay, the IME and the recognize activity differ only in the
/// parameters `voice_bridge!` passes). The exported symbol is pinned
/// by `export_name` built from the Java class name, so the symbols in
/// the shipped library are exactly the ones the literal exports used
/// to declare; `scripts/check_jni_parity.py` expands the invocations
/// against this definition.
///
/// The two `*_clears_context` parameters name the `clear_context`
/// argument of [`VoiceSessionSlot::cleanup`] and
/// [`VoiceSessionSlot::start`] for that surface: the overlay and the
/// IME clear the ephemeral context when a session is torn down, the
/// recognize activity clears it when a recording starts.
macro_rules! voice_bridge_core {
    (
        state: $state:ident,
        class: $class:ident,
        cleanup_clears_context: $cleanup_clears_context:expr,
        start_clears_context: $start_clears_context:expr
    ) => {
        static $state: $crate::voice_session::VoiceSessionSlot =
            $crate::voice_session::VoiceSessionSlot::new();

        /// # Safety
        /// Called from the JVM through JNI: every argument must satisfy the
        /// JNI contract of the corresponding Java `native` declaration.
        #[unsafe(export_name = concat!("Java_com_marodriguezd_auratranscribe_", stringify!($class), "_initNative"))]
        pub unsafe extern "system" fn jni_init_native(
            env: jni::JNIEnv,
            _class: jni::objects::JClass,
            service: jni::objects::JObject,
        ) {
            $state.init(env, service);
        }

        /// # Safety
        /// Called from the JVM through JNI: every argument must satisfy the
        /// JNI contract of the corresponding Java `native` declaration.
        #[unsafe(export_name = concat!("Java_com_marodriguezd_auratranscribe_", stringify!($class), "_cleanupNative"))]
        pub unsafe extern "system" fn jni_cleanup_native(
            _env: jni::JNIEnv,
            _class: jni::objects::JClass,
        ) {
            $state.cleanup($cleanup_clears_context);
        }

        /// # Safety
        /// Called from the JVM through JNI: every argument must satisfy the
        /// JNI contract of the corresponding Java `native` declaration.
        #[unsafe(export_name = concat!("Java_com_marodriguezd_auratranscribe_", stringify!($class), "_startRecording"))]
        pub unsafe extern "system" fn jni_start_recording(
            env: jni::JNIEnv,
            _class: jni::objects::JClass,
            auto_stop: jni::sys::jboolean,
            session_id: jni::sys::jint,
        ) {
            $state.start(env, auto_stop != 0, session_id, $start_clears_context);
        }

        /// # Safety
        /// Called from the JVM through JNI: every argument must satisfy the
        /// JNI contract of the corresponding Java `native` declaration.
        #[unsafe(export_name = concat!("Java_com_marodriguezd_auratranscribe_", stringify!($class), "_stopRecording"))]
        pub unsafe extern "system" fn jni_stop_recording(
            env: jni::JNIEnv,
            _class: jni::objects::JClass,
        ) {
            $state.stop(env);
        }

        /// # Safety
        /// Called from the JVM through JNI: every argument must satisfy the
        /// JNI contract of the corresponding Java `native` declaration.
        #[unsafe(export_name = concat!("Java_com_marodriguezd_auratranscribe_", stringify!($class), "_cancelRecording"))]
        pub unsafe extern "system" fn jni_cancel_recording(
            env: jni::JNIEnv,
            _class: jni::objects::JClass,
        ) {
            $state.cancel(env);
        }
    };
}

pub(crate) use voice_bridge_core;

/// One voice-session JNI bridge: the shared exports from
/// `voice_bridge_core!`, plus — only with the trailing
/// `with_ephemeral_context` marker — the `setEphemeralContext` export
/// the overlay and the IME declare (the recognize activity does not).
macro_rules! voice_bridge {
    (
        state: $state:ident,
        class: $class:ident,
        cleanup_clears_context: $cleanup_clears_context:expr,
        start_clears_context: $start_clears_context:expr,
        with_ephemeral_context
    ) => {
        $crate::voice_session::voice_bridge_core! {
            state: $state,
            class: $class,
            cleanup_clears_context: $cleanup_clears_context,
            start_clears_context: $start_clears_context
        }

        /// # Safety
        /// Called from the JVM through JNI: every argument must satisfy the
        /// JNI contract of the corresponding Java `native` declaration.
        #[unsafe(export_name = concat!("Java_com_marodriguezd_auratranscribe_", stringify!($class), "_setEphemeralContext"))]
        pub unsafe extern "system" fn jni_set_ephemeral_context(
            mut env: jni::JNIEnv,
            _class: jni::objects::JClass,
            context: jni::objects::JString,
        ) {
            $crate::jni_util::set_ephemeral_context_from_jstring(&mut env, context);
        }
    };
    (
        state: $state:ident,
        class: $class:ident,
        cleanup_clears_context: $cleanup_clears_context:expr,
        start_clears_context: $start_clears_context:expr
    ) => {
        $crate::voice_session::voice_bridge_core! {
            state: $state,
            class: $class,
            cleanup_clears_context: $cleanup_clears_context,
            start_clears_context: $start_clears_context
        }
    };
}

pub(crate) use voice_bridge;

pub fn init_session(env: JNIEnv, target: JObject) -> Option<VoiceSessionState> {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );

    let vm = match env.get_java_vm() {
        Ok(vm) => Arc::new(vm),
        Err(e) => {
            log::error!("init_session: failed to get JavaVM: {:?}", e);
            return None;
        }
    };
    let target_ref = match JvmGlobalRef::with_jvm(vm.clone(), &env, &target) {
        Ok(r) => r,
        Err(e) => {
            log::error!("init_session: failed to ref target: {:?}", e);
            return None;
        }
    };

    let state = VoiceSessionState {
        stream: None,
        audio_buffer: Arc::new(Mutex::new(Vec::new())),
        jvm: vm,
        target_ref: target_ref.clone(),
        session_id: 0,
        last_level_sent_ms: Arc::new(AtomicU64::new(0)),
        session_active: Arc::new(AtomicBool::new(false)),
        session_cancelled: Arc::new(AtomicBool::new(true)),
        stream_cmd_tx: Mutex::new(None),
        streaming_active: Arc::new(AtomicBool::new(false)),
        stream_lock: Arc::new(Mutex::new(())),
        ephemeral_gen: 0,
        busy_guard: None,
    };

    engine::preload_in_background(&target_ref);

    Some(state)
}

impl Drop for VoiceSessionState {
    fn drop(&mut self) {
        terminate_session(self);
    }
}

fn terminate_session_latches(
    active: &AtomicBool,
    cancelled: &AtomicBool,
    cmd_tx: &Mutex<Option<crossbeam_channel::Sender<crate::engine::StreamCmd>>>,
) {
    active.store(false, Ordering::SeqCst);
    cancelled.store(true, Ordering::SeqCst);
    if let Some(tx) = cmd_tx.lock().unwrap_or_else(|p| p.into_inner()).take() {
        let _ = tx.send(crate::engine::StreamCmd::Cancel);
    }
}

fn terminate_session(state: &mut VoiceSessionState) {
    state.stream = None;
    state.busy_guard = None;
    terminate_session_latches(
        &state.session_active,
        &state.session_cancelled,
        &state.stream_cmd_tx,
    );
    crate::corrector::clear_ephemeral_context_if_gen(state.ephemeral_gen);
}

fn abort_start(env: &mut JNIEnv, state: &mut VoiceSessionState, message: &str) {
    terminate_session(state);
    notify_status_with_session(env, state.target_ref.as_obj(), message, state.session_id);
}

fn deliver_transcript(
    env: &mut JNIEnv,
    obj: &JObject,
    text: &str,
    session_id: i32,
    cancelled: &AtomicBool,
) {
    if cancelled.load(Ordering::SeqCst) {
        return;
    }
    notify_status_with_session(env, obj, "Ready", session_id);
    if cancelled.load(Ordering::SeqCst) {
        return;
    }
    notify_text_with_session(env, obj, text, session_id);
}

fn notify_error(
    env: &mut JNIEnv,
    obj: &JObject,
    message: &str,
    session_id: i32,
    cancelled: &AtomicBool,
) {
    if !cancelled.load(Ordering::SeqCst) {
        notify_status_with_session(env, obj, message, session_id);
    }
}

pub fn start_recording(
    mut env: JNIEnv,
    state: &mut VoiceSessionState,
    auto_stop: bool,
    session_id: i32,
) {
    {
        let _guard = state.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        terminate_session_latches(
            &state.session_active,
            &state.session_cancelled,
            &state.stream_cmd_tx,
        );
        state.stream = None;
        state.audio_buffer = Arc::new(Mutex::new(Vec::new()));
        state.streaming_active = Arc::new(AtomicBool::new(false));
    }
    state.session_id = session_id;
    state.ephemeral_gen = crate::corrector::current_ephemeral_gen();
    state.busy_guard = Some(engine::AsrBusyGuard::acquire());
    state.last_level_sent_ms.store(0, Ordering::Relaxed);
    if !engine::is_engine_loaded() {
        engine::preload_in_background(&state.target_ref);
    }
    let buffer_clone = state.audio_buffer.clone();

    let session_active = Arc::new(AtomicBool::new(true));
    state.session_active = session_active.clone();
    let session_cancelled = Arc::new(AtomicBool::new(false));
    state.session_cancelled = session_cancelled.clone();

    let endpoint = if auto_stop {
        Some(Arc::new(EndpointVad::new(
            MIN_SPEECH_LEVEL,
            SPEECH_MARGIN,
            MIN_SPEECH_SAMPLES,
        )))
    } else {
        None
    };

    let jvm = state.jvm.clone();
    let target_ref = state.target_ref.clone();
    let last_sent = state.last_level_sent_ms.clone();
    let endpoint_cb = endpoint.clone();
    let session_start = Instant::now();

    let (cmd_tx, cmd_rx) = crossbeam_channel::unbounded::<crate::engine::StreamCmd>();
    *state
        .stream_cmd_tx
        .lock()
        .unwrap_or_else(|p| p.into_inner()) = Some(cmd_tx);
    state.streaming_active.store(false, Ordering::SeqCst);
    let jvm_pump = state.jvm.clone();
    let target_ref_pump = state.target_ref.clone();
    let buffer_pump = state.audio_buffer.clone();
    let session_active_pump = session_active.clone();
    let session_cancelled_pump = session_cancelled.clone();
    let session_id_pump = state.session_id;
    let session_active_monitor = session_active.clone();
    let streaming_active = state.streaming_active.clone();
    let stream_lock = state.stream_lock.clone();
    let ephemeral_gen = state.ephemeral_gen;
    let pump_busy = engine::AsrBusyGuard::acquire();
    std::thread::spawn(move || {
        streaming_pump(
            jvm_pump,
            target_ref_pump,
            buffer_pump,
            cmd_rx,
            session_active_pump,
            session_cancelled_pump,
            session_id_pump,
            streaming_active,
            stream_lock,
            ephemeral_gen,
            pump_busy,
        )
    });

    {
        let jvm_mon = state.jvm.clone();
        let target_ref_mon = state.target_ref.clone();
        let ep_monitor = endpoint;
        let started_at = Instant::now();
        std::thread::spawn(move || {
            loop {
                std::thread::sleep(Duration::from_millis(100));
                if !session_active_monitor.load(Ordering::SeqCst) {
                    return;
                }
                let done = match &ep_monitor {
                    Some(vad) => {
                        vad.expired(AUTO_STOP_SILENCE_MS, AUTO_STOP_NO_SPEECH_MS, MAX_SESSION_MS)
                    }
                    None => started_at.elapsed() >= Duration::from_millis(MAX_SESSION_MS),
                };
                if done {
                    if session_active_monitor.swap(false, Ordering::SeqCst)
                        && let Ok(mut env) = jvm_mon.attach_current_thread_permanently()
                    {
                        crate::jni_util::notify_auto_stop_with_session(
                            &mut env,
                            target_ref_mon.as_obj(),
                            session_id,
                        );
                    }
                    return;
                }
            }
        });
    }

    notify_status_with_session(
        &mut env,
        state.target_ref.as_obj(),
        "Listening...",
        state.session_id,
    );

    let stream = match crate::audio::open_mic_16k_mono(
        move |data: &[f32], _: &cpal::InputCallbackInfo| {
            buffer_clone
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .extend_from_slice(data);

            let rms = crate::audio::fast_rms(data);
            let level = (rms * 6.0).clamp(0.0, 1.0);

            if let Some(vad) = &endpoint_cb {
                vad.observe(data.len(), level);
            }

            let now_ms = session_start.elapsed().as_millis() as u64;
            let last = last_sent.load(Ordering::Relaxed);
            if now_ms >= last + 50 {
                last_sent.store(now_ms, Ordering::Relaxed);
                if let Ok(mut env) = jvm.attach_current_thread_permanently() {
                    let obj = target_ref.as_obj();
                    notify_level_with_session(&mut env, obj, level, session_id);
                }
            }
        },
        |e| log::error!("Stream err: {}", e),
    ) {
        Ok(stream) => stream,
        Err(e) => {
            abort_start(&mut env, state, &format!("Error: {}", e));
            return;
        }
    };
    state.stream = Some(stream);
}

#[allow(clippy::too_many_arguments)]
fn streaming_pump(
    jvm: Arc<jni::JavaVM>,
    target_ref: JvmGlobalRef,
    buffer: Arc<Mutex<Vec<f32>>>,
    rx: crossbeam_channel::Receiver<crate::engine::StreamCmd>,
    session_active: Arc<AtomicBool>,
    session_cancelled: Arc<AtomicBool>,
    session_id: i32,
    streaming_active: Arc<AtomicBool>,
    stream_lock: Arc<Mutex<()>>,
    ephemeral_gen: u64,
    _busy: engine::AsrBusyGuard,
) {
    let Some(mut env) = attach_thread(&jvm, "voice session pump") else {
        crate::audio::stop_streaming(&stream_lock, &streaming_active);
        return;
    };
    let obj = target_ref.as_obj();
    let outcome = crate::audio::run_streaming_pump(
        &mut env,
        || session_active.load(Ordering::SeqCst),
        || session_cancelled.load(Ordering::SeqCst),
        &target_ref,
        &buffer,
        &rx,
        &stream_lock,
        &streaming_active,
        |local_env, local_target, text| {
            notify_partial_with_session(local_env, local_target, text, session_id);
        },
    );

    match outcome {
        StreamOutcome::Completed { text, captured } => {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            if session_cancelled.load(Ordering::SeqCst) {
                return;
            }
            if captured {
                deliver_transcript(&mut env, obj, &text, session_id, &session_cancelled);
            } else {
                notify_error(
                    &mut env,
                    obj,
                    "Error: no audio recorded. Check microphone permissions.",
                    session_id,
                    &session_cancelled,
                );
            }
        }
        StreamOutcome::Canceled => {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
        }
        StreamOutcome::Skipped => {}
        StreamOutcome::Failed {
            message,
            handed_off,
            fallback,
        } => {
            if handed_off {
                return;
            }
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            if session_cancelled.load(Ordering::SeqCst) {
                return;
            }
            match fallback {
                None => notify_status_with_session(
                    &mut env,
                    obj,
                    &format!("Error: {}", message),
                    session_id,
                ),
                Some(Ok(text)) => {
                    deliver_transcript(&mut env, obj, &text, session_id, &session_cancelled);
                }
                Some(Err(error)) => notify_error(
                    &mut env,
                    obj,
                    &format!("Error: {}", error),
                    session_id,
                    &session_cancelled,
                ),
            }
        }
    }
}

pub fn stop_recording(mut env: JNIEnv, state: &mut VoiceSessionState) {
    let state_session_id = state.session_id;

    state.session_active.store(false, Ordering::SeqCst);
    state.stream = None;

    {
        let _guard = state.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        if state.streaming_active.load(Ordering::SeqCst) {
            if let Some(tx) = state
                .stream_cmd_tx
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .clone()
            {
                let _ = tx.send(crate::engine::StreamCmd::Stop);
            }
            *state
                .stream_cmd_tx
                .lock()
                .unwrap_or_else(|p| p.into_inner()) = None;
            state.busy_guard = None;
            return;
        }
    }

    let buffer = {
        let mut guard = state.audio_buffer.lock().unwrap_or_else(|p| p.into_inner());
        std::mem::take(&mut *guard)
    };
    *state
        .stream_cmd_tx
        .lock()
        .unwrap_or_else(|p| p.into_inner()) = None;

    if buffer.is_empty() {
        state.busy_guard = None;
        crate::corrector::clear_ephemeral_context_if_gen(state.ephemeral_gen);
        notify_status_with_session(
            &mut env,
            state.target_ref.as_obj(),
            "Error: no audio recorded. Check microphone permissions.",
            state.session_id,
        );
        return;
    }

    let jvm = state.jvm.clone();
    let target_ref = state.target_ref.clone();
    let session_cancelled = state.session_cancelled.clone();
    let ephemeral_gen = state.ephemeral_gen;

    notify_status_with_session(
        &mut env,
        target_ref.as_obj(),
        "Transcribing...",
        state.session_id,
    );

    let worker_busy = engine::AsrBusyGuard::acquire();
    state.busy_guard = None;
    std::thread::spawn(move || {
        let _busy = worker_busy;
        let Some(mut env) = attach_thread(&jvm, "voice session worker") else {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            return;
        };
        let obj = target_ref.as_obj();

        if engine::get_engine().is_none() && engine::ensure_loaded(&mut env, obj).is_err() {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            return;
        }

        match engine::get_engine() {
            Some(eng_arc) => {
                let res = engine::transcribe_shared(&eng_arc, buffer);
                crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);

                if session_cancelled.load(Ordering::SeqCst) {
                    return;
                }
                match res {
                    Ok(text) => {
                        deliver_transcript(
                            &mut env,
                            obj,
                            &text,
                            state_session_id,
                            &session_cancelled,
                        );
                    }
                    Err(e) => notify_error(
                        &mut env,
                        obj,
                        &format!("Error: {}", e),
                        state_session_id,
                        &session_cancelled,
                    ),
                }
            }
            _ => {
                crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
                notify_error(
                    &mut env,
                    obj,
                    "Error: model not loaded",
                    state_session_id,
                    &session_cancelled,
                );
            }
        }
    });
}

pub fn cancel_recording(mut env: JNIEnv, state: &mut VoiceSessionState) {
    state.stream = None;
    state.busy_guard = None;
    terminate_session_latches(
        &state.session_active,
        &state.session_cancelled,
        &state.stream_cmd_tx,
    );
    *state.audio_buffer.lock().unwrap_or_else(|p| p.into_inner()) = Vec::new();
    crate::corrector::clear_ephemeral_context_if_gen(state.ephemeral_gen);
    notify_status_with_session(
        &mut env,
        state.target_ref.as_obj(),
        "Canceled",
        state.session_id,
    );
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_inv_scale_multiplication_parity() {
        const INV_SCALE: f32 = 1.0 / 32768.0;
        let test_values: [i16; 8] = [i16::MIN, -16384, -1, 0, 1, 16384, 32767, -32768];
        for &s in &test_values {
            let div_result = s as f32 / 32768.0;
            let mul_result = s as f32 * INV_SCALE;
            assert_eq!(
                div_result.to_bits(),
                mul_result.to_bits(),
                "Mismatch for sample {}: div={} mul={}",
                s,
                div_result,
                mul_result
            );
        }
    }

    #[test]
    fn endpointing_state_transitions() {
        let ep = EndpointVad::new(0.05, 0.0, 1_600);

        assert!(!ep.started_talking());
        assert_eq!(ep.samples_run(), 0);
        assert!((ep.noise_floor() - 0.0).abs() < 1e-6);

        assert!(ep.observe(1_600, 1.0));
        assert!(ep.started_talking());
        assert!(!ep.observe(1_600, 1.0));
        assert_eq!(ep.samples_run(), 1_600);
    }

    #[test]
    fn capture_failure_latches_end_session_and_wake_pump() {
        let active = AtomicBool::new(true);
        let cancelled = AtomicBool::new(false);
        let (tx, rx) = crossbeam_channel::unbounded::<crate::engine::StreamCmd>();
        let cmd_tx = Mutex::new(Some(tx));

        terminate_session_latches(&active, &cancelled, &cmd_tx);

        assert!(!active.load(Ordering::SeqCst));

        assert!(cancelled.load(Ordering::SeqCst));

        assert!(matches!(
            rx.try_recv(),
            Ok(crate::engine::StreamCmd::Cancel)
        ));
        assert!(cmd_tx.lock().unwrap_or_else(|p| p.into_inner()).is_none());

        terminate_session_latches(&active, &cancelled, &cmd_tx);
        assert!(rx.try_recv().is_err());
    }
}
