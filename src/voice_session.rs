use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use jni::objects::JObject;
use jni::JNIEnv;

use crate::engine;
use crate::jni_util::JvmGlobalRef;

const MIN_SPEECH_LEVEL: f32 = 0.05;

const SPEECH_MARGIN: f32 = 0.04;

const AUTO_STOP_SILENCE_MS: u64 = 2000;

const MIN_SPEECH_SAMPLES: usize = 1_600;

const AUTO_STOP_NO_SPEECH_MS: u64 = 8000;

const MAX_SESSION_MS: u64 = 300_000;

pub struct SendStream(#[allow(dead_code)] pub cpal::Stream);
// SAFETY: SendStream is only stored inside Mutex-protected VoiceSessionState/Session

unsafe impl Send for SendStream {}

pub struct Endpointing {
    started_at: Instant,
    last_voice_ms: AtomicU64,
    noise_floor_bits: AtomicU32,
    speech_started: AtomicBool,
    speech_run_samples: AtomicUsize,
}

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
    notify_level_with_session, notify_partial_with_session, notify_status_with_session,
    notify_text_with_session,
};

pub struct VoiceSessionSlot {
    state: Mutex<Option<VoiceSessionState>>,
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
    let vm_arc = vm;
    let target_ref = match JvmGlobalRef::with_jvm(vm_arc.clone(), &env, &target) {
        Ok(r) => r,
        Err(e) => {
            log::error!("init_session: failed to ref target: {:?}", e);
            return None;
        }
    };

    let state = VoiceSessionState {
        stream: None,
        audio_buffer: Arc::new(Mutex::new(Vec::new())),
        jvm: vm_arc.clone(),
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

    let target_ref_clone = target_ref.clone();

    std::thread::spawn(move || {
        let _ = engine::ensure_loaded_from_thread(&target_ref_clone);
    });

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

pub fn start_recording(
    mut env: JNIEnv,
    state: &mut VoiceSessionState,
    auto_stop: bool,
    session_id: i32,
) {
    {
        let _guard = state.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        state.session_active.store(false, Ordering::SeqCst);
        state.session_cancelled.store(true, Ordering::SeqCst);

        state.stream = None;
        if let Some(tx) = state
            .stream_cmd_tx
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .take()
        {
            let _ = tx.send(crate::engine::StreamCmd::Cancel);
        }

        state.audio_buffer = Arc::new(Mutex::new(Vec::new()));
        state.streaming_active = Arc::new(AtomicBool::new(false));
    }
    state.session_id = session_id;
    state.ephemeral_gen = crate::corrector::current_ephemeral_gen();
    state.busy_guard = Some(engine::AsrBusyGuard::acquire());
    state.last_level_sent_ms.store(0, Ordering::Relaxed);
    if !engine::is_engine_loaded() {
        let preload_ref = state.target_ref.clone();
        std::thread::spawn(move || {
            let _ = engine::ensure_loaded_from_thread(&preload_ref);
        });
    }
    let buffer_clone = state.audio_buffer.clone();

    let session_active = Arc::new(AtomicBool::new(true));
    state.session_active = session_active.clone();
    let session_cancelled = Arc::new(AtomicBool::new(false));
    state.session_cancelled = session_cancelled.clone();

    let endpoint = if auto_stop {
        Some(Arc::new(Endpointing {
            started_at: Instant::now(),
            last_voice_ms: AtomicU64::new(0),
            noise_floor_bits: AtomicU32::new(0.0f32.to_bits()),
            speech_started: AtomicBool::new(false),
            speech_run_samples: AtomicUsize::new(0),
        }))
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
        std::thread::spawn(move || loop {
            std::thread::sleep(Duration::from_millis(100));
            if !session_active_monitor.load(Ordering::SeqCst) {
                return;
            }
            let mut done = started_at.elapsed() >= Duration::from_millis(MAX_SESSION_MS);
            if let Some(ep) = &ep_monitor {
                let speech = ep.speech_started.load(Ordering::Acquire);
                let elapsed_ms = ep.started_at.elapsed().as_millis() as u64;
                let last_voice_ms = ep.last_voice_ms.load(Ordering::Acquire);
                let silence_ms = elapsed_ms.saturating_sub(last_voice_ms);
                done = done
                    || (speech && silence_ms >= AUTO_STOP_SILENCE_MS)
                    || (!speech && elapsed_ms >= AUTO_STOP_NO_SPEECH_MS);
            }
            if done {
                if session_active_monitor.swap(false, Ordering::SeqCst) {
                    if let Ok(mut env) = jvm_mon.attach_current_thread_permanently() {
                        crate::jni_util::notify_auto_stop_with_session(
                            &mut env,
                            target_ref_mon.as_obj(),
                            session_id,
                        );
                    }
                }
                return;
            }
        });
    }

    notify_status_with_session(
        &mut env,
        state.target_ref.as_obj(),
        "Listening...",
        state.session_id,
    );

    let host = cpal::default_host();
    let device = match host.default_input_device() {
        Some(d) => d,
        None => {
            terminate_session(state);
            notify_status_with_session(
                &mut env,
                state.target_ref.as_obj(),
                "Error: no microphone available. Check permissions.",
                state.session_id,
            );
            return;
        }
    };

    let config = cpal::StreamConfig {
        channels: 1,
        sample_rate: cpal::SampleRate(16000),
        buffer_size: cpal::BufferSize::Default,
    };

    let stream = device.build_input_stream(
        &config,
        move |data: &[f32], _: &_| {
            buffer_clone
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .extend_from_slice(data);

            let rms = crate::audio::fast_rms(data);
            let level = (rms * 6.0).clamp(0.0, 1.0);

            if let Some(ep) = &endpoint_cb {
                let floor = f32::from_bits(ep.noise_floor_bits.load(Ordering::Relaxed));
                let is_speech = level > MIN_SPEECH_LEVEL && level > floor + SPEECH_MARGIN;
                if is_speech {
                    let elapsed_ms = ep.started_at.elapsed().as_millis() as u64;
                    if ep.speech_started.load(Ordering::Acquire) {
                        ep.last_voice_ms.store(elapsed_ms, Ordering::Release);
                    } else {
                        let run = ep
                            .speech_run_samples
                            .fetch_add(data.len(), Ordering::SeqCst)
                            + data.len();
                        if run >= MIN_SPEECH_SAMPLES {
                            ep.last_voice_ms.store(elapsed_ms, Ordering::Release);
                            ep.speech_started.store(true, Ordering::Release);
                        }
                    }
                } else {
                    if !ep.speech_started.load(Ordering::SeqCst) {
                        ep.speech_run_samples.store(0, Ordering::SeqCst);
                    }
                    let mut current_bits = ep.noise_floor_bits.load(Ordering::Relaxed);
                    loop {
                        let current_val = f32::from_bits(current_bits);
                        let new_val = (current_val * 0.95 + level * 0.05).clamp(0.0, 1.0);
                        match ep.noise_floor_bits.compare_exchange_weak(
                            current_bits,
                            new_val.to_bits(),
                            Ordering::Relaxed,
                            Ordering::Relaxed,
                        ) {
                            Ok(_) => break,
                            Err(b) => current_bits = b,
                        }
                    }
                }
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
        None,
    );

    match stream {
        Ok(s) => {
            if let Err(e) = s.play() {
                terminate_session(state);
                notify_status_with_session(
                    &mut env,
                    state.target_ref.as_obj(),
                    &format!("Error: failed to start microphone: {}", e),
                    state.session_id,
                );
                return;
            }
            state.stream = Some(SendStream(s));
        }
        Err(e) => {
            terminate_session(state);
            notify_status_with_session(
                &mut env,
                state.target_ref.as_obj(),
                &format!("Error: failed to open microphone: {}", e),
                state.session_id,
            );
        }
    }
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
    let engine_arc = loop {
        if let Some(e) = engine::get_engine() {
            break e;
        }
        if !session_active.load(Ordering::SeqCst) {
            return;
        }
        std::thread::sleep(Duration::from_millis(100));
    };

    {
        let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        if !session_active.load(Ordering::SeqCst) {
            return;
        }
        if !engine::is_streaming_capable() {
            return;
        }
        streaming_active.store(true, Ordering::SeqCst);
    }

    let mut env = match jvm.attach_current_thread() {
        Ok(e) => e,
        Err(_) => {
            let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
            streaming_active.store(false, Ordering::SeqCst);
            return;
        }
    };
    let obj = target_ref.as_obj();

    let mut local: Vec<f32> = Vec::with_capacity(30 * 16_000);

    let result = {
        let buffer_ref = &buffer;
        let mut drain = |chunk: &mut Vec<f32>| {
            {
                let mut b = buffer_ref.lock().unwrap_or_else(|p| p.into_inner());
                chunk.extend(b.drain(..));
            }
            local.extend_from_slice(chunk);
        };
        let mut partial = |text: &str| {
            let _ = env.with_local_frame(16, |local_env| {
                notify_partial_with_session(local_env, &obj, text, session_id);
                Ok::<(), jni::errors::Error>(())
            });
        };
        engine::transcribe_stream_shared(&engine_arc, &rx, &mut drain, &mut partial)
    };

    if let Err(msg) = result {
        if msg == "Canceled" {
            let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
            streaming_active.store(false, Ordering::SeqCst);
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            return;
        }
        let still_active = {
            let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
            streaming_active.store(false, Ordering::SeqCst);
            if session_active.load(Ordering::SeqCst) {
                let mut b = buffer.lock().unwrap_or_else(|p| p.into_inner());
                if b.is_empty() {
                    *b = std::mem::take(&mut local);
                } else if !local.is_empty() {
                    local.extend_from_slice(&b);
                    *b = std::mem::take(&mut local);
                }
                true
            } else {
                false
            }
        };
        if still_active {
            return;
        }
        if session_cancelled.load(Ordering::SeqCst) {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            return;
        }
        if local.is_empty() {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            notify_status_with_session(&mut env, obj, &format!("Error: {}", msg), session_id);
        } else {
            let fallback = engine::transcribe_shared(&engine_arc, local);
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            match fallback {
                Ok(t) => {
                    if session_cancelled.load(Ordering::SeqCst) {
                        return;
                    }
                    notify_status_with_session(&mut env, obj, "Ready", session_id);
                    if session_cancelled.load(Ordering::SeqCst) {
                        return;
                    }
                    notify_text_with_session(&mut env, obj, &t, session_id);
                }
                Err(e) => {
                    if !session_cancelled.load(Ordering::SeqCst) {
                        notify_status_with_session(
                            &mut env,
                            obj,
                            &format!("Error: {}", e),
                            session_id,
                        );
                    }
                }
            }
        }
        return;
    }

    crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);

    {
        let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        streaming_active.store(false, Ordering::SeqCst);
    }

    if session_cancelled.load(Ordering::SeqCst) {
        return;
    }

    match result {
        Ok(text) if !local.is_empty() => {
            if session_cancelled.load(Ordering::SeqCst) {
                return;
            }
            notify_status_with_session(&mut env, obj, "Ready", session_id);
            if session_cancelled.load(Ordering::SeqCst) {
                return;
            }
            notify_text_with_session(&mut env, obj, &text, session_id);
        }

        Ok(_) => {
            if !session_cancelled.load(Ordering::SeqCst) {
                notify_status_with_session(
                    &mut env,
                    obj,
                    "Error: no audio recorded. Check microphone permissions.",
                    session_id,
                );
            }
        }
        Err(_) => unreachable!(),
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
        let mut env = match jvm.attach_current_thread() {
            Ok(e) => e,
            Err(_) => {
                crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
                return;
            }
        };
        let obj = target_ref.as_obj();

        if engine::get_engine().is_none() {
            if let Err(_) = engine::ensure_loaded(&mut env, obj) {
                crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
                return;
            }
        }

        if let Some(eng_arc) = engine::get_engine() {
            let res = engine::transcribe_shared(&eng_arc, buffer);
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);

            if session_cancelled.load(Ordering::SeqCst) {
                return;
            }
            match res {
                Ok(text) => {
                    if session_cancelled.load(Ordering::SeqCst) {
                        return;
                    }
                    notify_status_with_session(&mut env, obj, "Ready", state_session_id);
                    if session_cancelled.load(Ordering::SeqCst) {
                        return;
                    }
                    notify_text_with_session(&mut env, obj, &text, state_session_id);
                }
                Err(e) => {
                    if !session_cancelled.load(Ordering::SeqCst) {
                        notify_status_with_session(
                            &mut env,
                            obj,
                            &format!("Error: {}", e),
                            state_session_id,
                        );
                    }
                }
            }
        } else {
            crate::corrector::clear_ephemeral_context_if_gen(ephemeral_gen);
            if !session_cancelled.load(Ordering::SeqCst) {
                notify_status_with_session(
                    &mut env,
                    obj,
                    "Error: model not loaded",
                    state_session_id,
                );
            }
        }
    });
}

pub fn cancel_recording(mut env: JNIEnv, state: &mut VoiceSessionState) {
    state.session_active.store(false, Ordering::SeqCst);
    state.session_cancelled.store(true, Ordering::SeqCst);
    state.stream = None;
    state.busy_guard = None;
    *state.audio_buffer.lock().unwrap_or_else(|p| p.into_inner()) = Vec::new();

    if let Some(tx) = state
        .stream_cmd_tx
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .clone()
    {
        let _ = tx.send(crate::engine::StreamCmd::Cancel);
    }

    *state
        .stream_cmd_tx
        .lock()
        .unwrap_or_else(|p| p.into_inner()) = None;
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
    fn test_endpointing_state_transitions() {
        let ep = Endpointing {
            started_at: Instant::now(),
            last_voice_ms: AtomicU64::new(0),
            noise_floor_bits: AtomicU32::new(0.05f32.to_bits()),
            speech_started: AtomicBool::new(false),
            speech_run_samples: AtomicUsize::new(0),
        };

        assert_eq!(ep.speech_started.load(Ordering::SeqCst), false);
        assert_eq!(ep.speech_run_samples.load(Ordering::SeqCst), 0);
        let floor = f32::from_bits(ep.noise_floor_bits.load(Ordering::Relaxed));
        assert!((floor - 0.05).abs() < 1e-6);

        ep.speech_run_samples.fetch_add(1600, Ordering::SeqCst);
        assert_eq!(ep.speech_run_samples.load(Ordering::SeqCst), 1600);
        ep.speech_started.store(true, Ordering::SeqCst);
        assert_eq!(ep.speech_started.load(Ordering::SeqCst), true);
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
