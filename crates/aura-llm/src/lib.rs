//! Isolated JNI bridge for `dev.notune.transcribe.LocalLlmBridge`.
//!
//! All non-JNI symbols in `libaura_llm.so` are hidden via `exports.map` so
//! `llama.cpp`'s embedded `ggml` never collides with `transcribe-cpp`'s `ggml`
//! in `libandroid_transcribe_app.so`.

pub mod engine;
pub mod sanitize;

use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JClass, JObject, JString};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

fn clear_pending_exception(env: &mut JNIEnv) {
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
}

fn read_jstring(env: &mut JNIEnv, value: &JString) -> Option<String> {
    if value.is_null() {
        return Some(String::new());
    }
    match env.get_string(value) {
        Ok(s) => Some(s.into()),
        Err(_) => {
            clear_pending_exception(env);
            None
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_LocalLlmBridge_nativeLoadModel(
    mut env: JNIEnv,
    _class: JClass,
    model_path: JString,
    threads: jint,
    context_size: jint,
) -> jboolean {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let Some(path) = read_jstring(&mut env, &model_path) else {
            return JNI_FALSE;
        };
        match engine::load_model(&path, threads, context_size) {
            Ok(()) => JNI_TRUE,
            Err(err) => {
                log::warn!("LocalLlmBridge.nativeLoadModel failed: {err:#}");
                JNI_FALSE
            }
        }
    }));
    clear_pending_exception(&mut env);
    match result {
        Ok(ok) => ok,
        Err(_) => {
            log::error!("LocalLlmBridge.nativeLoadModel panicked");
            JNI_FALSE
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_LocalLlmBridge_nativeGenerate(
    mut env: JNIEnv,
    _class: JClass,
    system_prompt: JString,
    user_prompt: JString,
    max_tokens: jint,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let Some(sys) = read_jstring(&mut env, &system_prompt) else {
            return JObject::null().into_raw();
        };
        let Some(usr) = read_jstring(&mut env, &user_prompt) else {
            return JObject::null().into_raw();
        };
        match engine::generate(&sys, &usr, max_tokens) {
            Ok(Some(text)) => match env.new_string(text) {
                Ok(jstr) => jstr.into_raw(),
                Err(_) => {
                    clear_pending_exception(&mut env);
                    JObject::null().into_raw()
                }
            },
            Ok(None) => JObject::null().into_raw(),
            Err(err) => {
                log::warn!("LocalLlmBridge.nativeGenerate failed: {err:#}");
                JObject::null().into_raw()
            }
        }
    }));
    clear_pending_exception(&mut env);
    match result {
        Ok(ptr) => ptr,
        Err(_) => {
            log::error!("LocalLlmBridge.nativeGenerate panicked");
            JObject::null().into_raw()
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_LocalLlmBridge_nativeCancel(
    mut env: JNIEnv,
    _class: JClass,
) {
    let _ = catch_unwind(AssertUnwindSafe(|| {
        engine::cancel();
    }));
    clear_pending_exception(&mut env);
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_LocalLlmBridge_nativeUnload(
    mut env: JNIEnv,
    _class: JClass,
) {
    let _ = catch_unwind(AssertUnwindSafe(|| {
        engine::unload();
    }));
    clear_pending_exception(&mut env);
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_notune_transcribe_LocalLlmBridge_nativeIsModelLoaded(
    mut env: JNIEnv,
    _class: JClass,
) -> jboolean {
    let result = catch_unwind(AssertUnwindSafe(|| {
        if engine::is_model_loaded() {
            JNI_TRUE
        } else {
            JNI_FALSE
        }
    }));
    clear_pending_exception(&mut env);
    match result {
        Ok(loaded) => loaded,
        Err(_) => {
            log::error!("LocalLlmBridge.nativeIsModelLoaded panicked");
            JNI_FALSE
        }
    }
}
