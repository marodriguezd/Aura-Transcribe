use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use jni::objects::{JClass, JObject};
use jni::JNIEnv;
use once_cell::sync::Lazy;

use crate::engine;
use crate::jni_util::{self, JvmGlobalRef};
use crate::voice_session::SendStream;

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
    last_voice_ms: AtomicU64,
    noise_floor_bits: AtomicU32,
    last_level_sent_ms: AtomicU64,
    speech_started: AtomicBool,
    speech_run_samples: AtomicUsize,
    finalized: AtomicBool,
    cancelled: AtomicBool,
    started_at: Instant,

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

fn call_results(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    match env.new_string(text) {
        Ok(jtxt) => {
            jni_util::call_and_clear(
                env,
                obj,
                "onResults",
                "(Ljava/lang/String;I)V",
                &[(&jtxt).into(), session_id.into()],
            );
        }
        Err(e) => {
            log::warn!("Could not allocate onResults text: {}", e);
            jni_util::clear_exception(env, "onResults");
        }
    }
}

fn call_partial(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    match env.new_string(text) {
        Ok(jtxt) => {
            jni_util::call_and_clear(
                env,
                obj,
                "onPartialText",
                "(Ljava/lang/String;I)V",
                &[(&jtxt).into(), session_id.into()],
            );
        }
        Err(e) => {
            log::warn!("Could not allocate onPartialText text: {}", e);
            jni_util::clear_exception(env, "onPartialText");
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_VoiceRecognitionService_initNative(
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

    std::thread::spawn(move || {
        let _ = engine::ensure_loaded_from_thread(&target_ref);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_VoiceRecognitionService_startListening(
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
            if let Some(tx) = old
                .shared
                .stream_cmd_tx
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .clone()
            {
                let _ = tx.send(crate::engine::StreamCmd::Cancel);
            }
            *old.stream.lock().unwrap_or_else(|p| p.into_inner()) = None;
        }
    }

    let now = Instant::now();
    let shared = Arc::new(Endpoint {
        session_id: session_id as i32,
        audio_buffer: Mutex::new(Vec::new()),
        total_pushed: AtomicUsize::new(0),
        last_voice_ms: AtomicU64::new(0),
        noise_floor_bits: AtomicU32::new(0.0f32.to_bits()),
        last_level_sent_ms: AtomicU64::new(0),
        speech_started: AtomicBool::new(false),
        speech_run_samples: AtomicUsize::new(0),
        finalized: AtomicBool::new(false),
        cancelled: AtomicBool::new(false),
        started_at: now,
        stream_cmd_tx: Mutex::new(None),
        streaming_active: AtomicBool::new(false),
        stream_lock: Mutex::new(()),
        jvm: jvm.clone(),
        target,
        _busy: engine::AsrBusyGuard::acquire(),
    });
    let stream_holder: Arc<Mutex<Option<SendStream>>> = Arc::new(Mutex::new(None));

    let host = cpal::default_host();
    let device = match host.default_input_device() {
        Some(d) => d,
        None => {
            call_error(
                &mut env,
                shared.target.as_obj(),
                ERROR_AUDIO,
                shared.session_id,
            );
            return;
        }
    };
    let config = cpal::StreamConfig {
        channels: 1,
        sample_rate: cpal::SampleRate(16000),
        buffer_size: cpal::BufferSize::Default,
    };

    let cb_shared = shared.clone();
    let stream = device.build_input_stream(
        &config,
        move |data: &[f32], _: &_| audio_callback(&cb_shared, data),
        |e| log::error!("RecognitionService stream error: {}", e),
        None,
    );

    match stream {
        Ok(s) => {
            if let Err(e) = s.play() {
                log::error!("Failed to start microphone: {}", e);
                call_error(
                    &mut env,
                    shared.target.as_obj(),
                    ERROR_AUDIO,
                    shared.session_id,
                );
                return;
            }
            *stream_holder.lock().unwrap_or_else(|p| p.into_inner()) = Some(SendStream(s));
        }
        Err(e) => {
            log::error!("Failed to open microphone: {}", e);
            call_error(
                &mut env,
                shared.target.as_obj(),
                ERROR_AUDIO,
                shared.session_id,
            );
            return;
        }
    }

    jni_util::call_and_clear(
        &mut env,
        shared.target.as_obj(),
        "onReadyForSpeech",
        "(I)V",
        &[shared.session_id.into()],
    );

    if !engine::is_engine_loaded() {
        let preload_ref = shared.target.clone();
        std::thread::spawn(move || {
            let _ = engine::ensure_loaded_from_thread(&preload_ref);
        });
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

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_VoiceRecognitionService_stopListening(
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

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_VoiceRecognitionService_cancelNative(
    _env: JNIEnv,
    _class: JClass,
) {
    let mut guard = SESSION.lock().unwrap_or_else(|p| p.into_inner());
    if let Some(session) = guard.as_ref() {
        session.shared.cancelled.store(true, Ordering::SeqCst);
        session.shared.finalized.store(true, Ordering::SeqCst);
        if let Some(tx) = session
            .shared
            .stream_cmd_tx
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .clone()
        {
            let _ = tx.send(crate::engine::StreamCmd::Cancel);
        }
        *session.stream.lock().unwrap_or_else(|p| p.into_inner()) = None;
    }
    *guard = None;
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_VoiceRecognitionService_destroyNative(
    env: JNIEnv,
    class: JClass,
) {
    Java_dev_notune_transcribe_VoiceRecognitionService_cancelNative(env, class);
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

    let floor = f32::from_bits(shared.noise_floor_bits.load(Ordering::Relaxed));
    let is_speech = level > MIN_SPEECH_LEVEL && level > floor + SPEECH_MARGIN;

    if is_speech {
        let elapsed_ms = shared.started_at.elapsed().as_millis() as u64;
        if shared.speech_started.load(Ordering::Acquire) {
            shared.last_voice_ms.store(elapsed_ms, Ordering::Release);
        } else {
            let run = shared
                .speech_run_samples
                .fetch_add(data.len(), Ordering::SeqCst)
                + data.len();
            if run >= MIN_SPEECH_SAMPLES {
                shared.last_voice_ms.store(elapsed_ms, Ordering::Release);
                if !shared.speech_started.swap(true, Ordering::AcqRel) {
                    if let Ok(mut env) = shared.jvm.attach_current_thread_permanently() {
                        jni_util::call_and_clear(
                            &mut env,
                            shared.target.as_obj(),
                            "onBeginningOfSpeech",
                            "(I)V",
                            &[shared.session_id.into()],
                        );
                    }
                }
            }
        }
    } else {
        if !shared.speech_started.load(Ordering::SeqCst) {
            shared.speech_run_samples.store(0, Ordering::SeqCst);
        }

        let mut current_bits = shared.noise_floor_bits.load(Ordering::Relaxed);
        loop {
            let current_val = f32::from_bits(current_bits);
            let new_val = (current_val * 0.95 + level * 0.05).clamp(0.0, 1.0);
            match shared.noise_floor_bits.compare_exchange_weak(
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

    let now_ms = shared.started_at.elapsed().as_millis() as u64;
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

        let elapsed = shared.started_at.elapsed();
        let elapsed_ms = elapsed.as_millis() as u64;
        let speech = shared.speech_started.load(Ordering::Acquire);
        let last_voice_ms = shared.last_voice_ms.load(Ordering::Acquire);
        let silence_ms = elapsed_ms.saturating_sub(last_voice_ms);

        let done = (speech && silence_ms >= SILENCE_MS)
            || elapsed >= Duration::from_millis(MAX_SESSION_MS)
            || (!speech && elapsed >= Duration::from_millis(NO_SPEECH_TIMEOUT_MS));

        if done {
            finalize(shared, stream);
            return;
        }
    }
}

fn streaming_pump(
    shared: Arc<Endpoint>,
    rx: crossbeam_channel::Receiver<crate::engine::StreamCmd>,
) {
    let engine_arc = loop {
        if let Some(e) = engine::get_engine() {
            break e;
        }
        if shared.finalized.load(Ordering::SeqCst) || shared.cancelled.load(Ordering::SeqCst) {
            return;
        }
        std::thread::sleep(Duration::from_millis(100));
    };

    {
        let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        if shared.finalized.load(Ordering::SeqCst) || shared.cancelled.load(Ordering::SeqCst) {
            return;
        }
        if !engine::is_streaming_capable() {
            return;
        }
        shared.streaming_active.store(true, Ordering::SeqCst);
    }

    let mut env = match shared.jvm.attach_current_thread() {
        Ok(e) => e,
        Err(_) => {
            let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
            shared.streaming_active.store(false, Ordering::SeqCst);
            return;
        }
    };
    let target = shared.target.as_obj();

    let mut local: Vec<f32> = Vec::with_capacity(30 * 16_000);

    let result = {
        let shared_ref = &shared;
        let mut drain = |chunk: &mut Vec<f32>| {
            {
                let mut b = shared_ref
                    .audio_buffer
                    .lock()
                    .unwrap_or_else(|p| p.into_inner());
                chunk.extend(b.drain(..));
            }
            local.extend_from_slice(chunk);
        };
        let mut partial = |text: &str| {
            let _ = env.with_local_frame(16, |local_env| {
                call_partial(local_env, target, text, shared.session_id);
                Ok::<(), jni::errors::Error>(())
            });
        };
        engine::transcribe_stream_shared(&engine_arc, &rx, &mut drain, &mut partial)
    };

    match result {
        Ok(text) => {
            {
                let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
                shared.streaming_active.store(false, Ordering::SeqCst);
            }
            if !shared.cancelled.load(Ordering::SeqCst) {
                if !text.trim().is_empty() {
                    call_results(&mut env, target, &text, shared.session_id);
                } else {
                    call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id);
                }
            }
            clear_session(&shared);
        }
        Err(msg) if msg == "Canceled" => {
            let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
            shared.streaming_active.store(false, Ordering::SeqCst);
            clear_session(&shared);
        }
        Err(msg) => {
            let handoff_to_finalize = {
                let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
                shared.streaming_active.store(false, Ordering::SeqCst);
                if !shared.finalized.load(Ordering::SeqCst)
                    && !shared.cancelled.load(Ordering::SeqCst)
                {
                    let mut buf = shared
                        .audio_buffer
                        .lock()
                        .unwrap_or_else(|p| p.into_inner());
                    if buf.is_empty() {
                        *buf = std::mem::take(&mut local);
                    } else if !local.is_empty() {
                        local.append(&mut *buf);
                        *buf = std::mem::take(&mut local);
                    }
                    true
                } else {
                    false
                }
            };
            if handoff_to_finalize || shared.cancelled.load(Ordering::SeqCst) {
                return;
            }
            if local.is_empty() {
                log::error!("Streaming failed: {}", msg);
                call_error(&mut env, target, ERROR_SERVER, shared.session_id);
            } else {
                match engine::transcribe_shared(&engine_arc, local) {
                    Ok(text) if !text.trim().is_empty() => {
                        if !shared.cancelled.load(Ordering::SeqCst) {
                            call_results(&mut env, target, &text, shared.session_id);
                        }
                    }
                    Ok(_) => {
                        if !shared.cancelled.load(Ordering::SeqCst) {
                            call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id);
                        }
                    }
                    Err(e) => {
                        log::error!("Transcription failed: {}", e);
                        if !shared.cancelled.load(Ordering::SeqCst) {
                            call_error(&mut env, target, ERROR_SERVER, shared.session_id);
                        }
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

    let mut env = match shared.jvm.attach_current_thread() {
        Ok(e) => e,
        Err(_) => {
            if let Some(tx) = shared
                .stream_cmd_tx
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .clone()
            {
                let _ = tx.send(crate::engine::StreamCmd::Cancel);
            }
            clear_session(&shared);
            return;
        }
    };
    let target = shared.target.as_obj();

    let speech = shared.speech_started.load(Ordering::SeqCst);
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
        if let Some(tx) = shared
            .stream_cmd_tx
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .clone()
        {
            let _ = tx.send(crate::engine::StreamCmd::Cancel);
        }
        call_error(&mut env, target, ERROR_NO_MATCH, shared.session_id);
        clear_session(&shared);
        return;
    }

    if engine::get_engine().is_none() {
        if engine::ensure_loaded(&mut env, target).is_err() {
            call_error(&mut env, target, ERROR_SERVER, shared.session_id);
            clear_session(&shared);
            return;
        }
    }

    {
        let _guard = shared.stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        if shared.streaming_active.load(Ordering::SeqCst) {
            if let Some(tx) = shared
                .stream_cmd_tx
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .clone()
            {
                let _ = tx.send(crate::engine::StreamCmd::Stop);
            }
            return;
        }
    }

    let buffer = {
        let mut guard = shared
            .audio_buffer
            .lock()
            .unwrap_or_else(|p| p.into_inner());
        std::mem::take(&mut *guard)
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

fn clear_session(shared: &Arc<Endpoint>) {
    let mut guard = SESSION.lock().unwrap_or_else(|p| p.into_inner());
    if let Some(s) = guard.as_ref() {
        if Arc::ptr_eq(&s.shared, shared) {
            *guard = None;
        }
    }
}
