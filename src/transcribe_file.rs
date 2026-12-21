use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use jni::JNIEnv;
use jni::objects::{JClass, JFloatArray, JObject};
use jni::sys::jint;
use once_cell::sync::Lazy;

use crate::engine;
use crate::jni_util;

struct TranscribeFileState {
    jvm: Arc<jni::JavaVM>,
    target_ref: jni_util::JvmGlobalRef,
    current_cancel: Mutex<Option<Arc<AtomicBool>>>,
    _busy: engine::AsrBusyGuard,
}

static STATE: Lazy<Mutex<Option<TranscribeFileState>>> = Lazy::new(|| Mutex::new(None));

fn cancel_flag(cancel_slot: &Mutex<Option<Arc<AtomicBool>>>) {
    if let Some(cancelled) = cancel_slot
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .as_ref()
    {
        cancelled.store(true, Ordering::SeqCst);
    }
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_TranscribeFileActivity_initNative(
    env: JNIEnv,
    _class: JClass,
    activity: JObject,
) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );

    let vm = match env.get_java_vm() {
        Ok(vm) => Arc::new(vm),
        Err(e) => {
            log::error!(
                "TranscribeFileActivity_initNative: failed to get JavaVM: {:?}",
                e
            );
            return;
        }
    };
    let target_ref = match jni_util::JvmGlobalRef::with_jvm(vm.clone(), &env, &activity) {
        Ok(r) => r,
        Err(e) => {
            log::error!(
                "TranscribeFileActivity_initNative: failed to ref activity: {:?}",
                e
            );
            return;
        }
    };

    let state = TranscribeFileState {
        jvm: vm,
        target_ref: target_ref.clone(),
        current_cancel: Mutex::new(None),
        _busy: engine::AsrBusyGuard::acquire(),
    };
    if let Some(previous_state) = STATE
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .replace(state)
    {
        cancel_flag(&previous_state.current_cancel);
    }

    engine::preload_in_background(&target_ref);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_TranscribeFileActivity_cleanupNative(
    _env: JNIEnv,
    _class: JClass,
) {
    if let Some(previous_state) = STATE.lock().unwrap_or_else(|p| p.into_inner()).take() {
        cancel_flag(&previous_state.current_cancel);
    }
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_TranscribeFileActivity_transcribeAudio(
    mut env: JNIEnv,
    _class: JClass,
    samples_array: JFloatArray,
    length: jint,
    op_id: jint,
) {
    let len = usize::try_from(length).unwrap_or(0);
    if len == 0 {
        log::warn!(
            "transcribeAudio called with empty/invalid buffer: {}",
            length
        );
        let target = {
            let guard = STATE.lock().unwrap_or_else(|p| p.into_inner());
            guard
                .as_ref()
                .map(|s| (s.jvm.clone(), s.target_ref.clone()))
        };
        if let Some((jvm, target_ref)) = target
            && let Ok(mut env) = jvm.attach_current_thread()
        {
            jni_util::notify_status_with_session(
                &mut env,
                target_ref.as_obj(),
                "Error: no audio data to transcribe",
                op_id,
            );
        }
        return;
    }

    if STATE.lock().unwrap_or_else(|p| p.into_inner()).is_none() {
        return;
    }

    // The claimed length is validated against the array's real
    // length before allocating (Rust B1): a corrupt or desynced
    // length would otherwise request gigabytes at once.
    let array_len = env
        .get_array_length(&samples_array)
        .ok()
        .and_then(|n| usize::try_from(n).ok())
        .unwrap_or(0);
    if len > array_len {
        log::error!(
            "transcribeAudio: claimed length {len} exceeds array length {array_len}; refusing"
        );
        return;
    }

    let mut buffer = vec![0.0f32; len];
    if env
        .get_float_array_region(&samples_array, 0, &mut buffer)
        .is_err()
    {
        jni_util::clear_exception(&mut env, "transcribeAudio get_float_array_region");
        log::error!("Failed to read float array from Java");
        return;
    }

    let cancelled = Arc::new(AtomicBool::new(false));
    let (jvm, target_ref) = {
        let guard = STATE.lock().unwrap_or_else(|p| p.into_inner());
        let state = match guard.as_ref() {
            Some(s) => s,
            None => return,
        };
        if let Some(previous) = state
            .current_cancel
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .replace(cancelled.clone())
        {
            previous.store(true, Ordering::SeqCst);
        }
        (state.jvm.clone(), state.target_ref.clone())
    };

    let worker_busy = engine::AsrBusyGuard::acquire();
    std::thread::spawn(move || {
        let _busy = worker_busy;
        let Some(mut env) = jni_util::attach_thread(&jvm, "transcribe file") else {
            return;
        };
        let obj = target_ref.as_obj();

        if engine::get_engine().is_none() {
            if cancelled.load(Ordering::SeqCst) {
                return;
            }
            if engine::ensure_loaded(&mut env, obj).is_err() {
                return;
            }
        }

        if cancelled.load(Ordering::SeqCst) {
            return;
        }
        match engine::get_engine() {
            Some(eng_arc) => {
                jni_util::notify_status_with_session(&mut env, obj, "Transcribing...", op_id);

                let res = engine::transcribe_file_shared(&eng_arc, buffer);

                if cancelled.load(Ordering::SeqCst) {
                    return;
                }
                match res {
                    Ok(text) => {
                        if !cancelled.load(Ordering::SeqCst) {
                            jni_util::notify_text_with_session(&mut env, obj, &text, op_id);
                        }
                    }
                    Err(e) => {
                        if !cancelled.load(Ordering::SeqCst) {
                            jni_util::notify_status_with_session(
                                &mut env,
                                obj,
                                &format!("Error: {}", e),
                                op_id,
                            );
                        }
                    }
                }
            }
            _ => {
                if !cancelled.load(Ordering::SeqCst) {
                    jni_util::notify_status_with_session(
                        &mut env,
                        obj,
                        "Error: model not loaded",
                        op_id,
                    );
                }
            }
        }
    });
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_TranscribeFileActivity_cancelTranscription(
    _env: JNIEnv,
    _class: JClass,
) {
    if let Some(state) = STATE.lock().unwrap_or_else(|p| p.into_inner()).as_ref() {
        cancel_flag(&state.current_cancel);
    }
}
