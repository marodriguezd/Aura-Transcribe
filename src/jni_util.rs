//! Centralized JNI callbacks and helpers.
//!
//! Provides clean, reusable wrappers for calling standard Java callbacks
//! (`onStatusUpdate`, `onTextTranscribed`, `onPartialText`, `onAudioLevel`, `onSubtitleText`, `onAutoStop`)
//! safely from Rust code across all surfaces.

use std::mem::ManuallyDrop;
use std::sync::Arc;

use jni::objects::{GlobalRef, JObject, JString, JValue};
use jni::JNIEnv;

struct JvmGlobalRefInner {
    jvm: Arc<jni::JavaVM>,
    reference: ManuallyDrop<GlobalRef>,
}

impl Drop for JvmGlobalRefInner {
    fn drop(&mut self) {
        if self.jvm.get_env().is_ok() {
            // SAFETY: `self.reference` is initialized on construction and
            // dropped once here inside `Drop::drop`.
            unsafe {
                ManuallyDrop::drop(&mut self.reference);
            }
            return;
        }
        let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            let _guard = self.jvm.attach_current_thread();
            // SAFETY: `self.reference` is dropped once while `_guard` keeps
            // the current thread attached; `_guard` detaches on scope exit.
            unsafe {
                ManuallyDrop::drop(&mut self.reference);
            }
        }));
    }
}

/// Cloneable [`GlobalRef`] paired with its [`jni::JavaVM`] that guarantees
/// `DeleteGlobalRef` executes on an attached thread when the last clone drops.
#[derive(Clone)]
pub struct JvmGlobalRef(Arc<JvmGlobalRefInner>);

impl JvmGlobalRef {
    pub fn new(env: &JNIEnv, obj: &JObject) -> Result<Self, jni::errors::Error> {
        let jvm = Arc::new(env.get_java_vm()?);
        Self::with_jvm(jvm, env, obj)
    }

    pub fn with_jvm(
        jvm: Arc<jni::JavaVM>,
        env: &JNIEnv,
        obj: &JObject,
    ) -> Result<Self, jni::errors::Error> {
        let reference = env.new_global_ref(obj)?;
        Ok(Self(Arc::new(JvmGlobalRefInner {
            jvm,
            reference: ManuallyDrop::new(reference),
        })))
    }

    pub fn jvm(&self) -> &Arc<jni::JavaVM> {
        &self.0.jvm
    }

    pub fn as_obj(&self) -> &JObject<'static> {
        self.0.reference.as_obj()
    }
}

/// Clears a pending Java exception, if there is one, and reports whether one
/// was present. A pending exception must never survive into the next JNI call
/// on the same thread: `call_method` returns `Err(JavaException)` without
/// clearing it, and later calls on a thread with a pending exception fail (or
/// are undefined for non-exception-safe functions).
#[inline]
fn clear_pending_exception(env: &mut JNIEnv) -> bool {
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
        true
    } else {
        false
    }
}

/// Invokes a void Java callback and clears any exception it leaves pending, so
/// the calling native thread (for example a cpal audio callback) can keep
/// issuing JNI calls. Logs the failure and returns `false` when the callback
/// could not be delivered; the caller's native flow must continue regardless
/// (recognition state lives in Rust, not in the callback).
pub fn call_and_clear(
    env: &mut JNIEnv,
    obj: &JObject,
    method: &str,
    sig: &str,
    args: &[JValue<'_, '_>],
) -> bool {
    let called = env.call_method(obj, method, sig, args).is_ok();
    let pending = clear_pending_exception(env);
    if !called || pending {
        log::warn!("JNI callback {} failed; its exception was cleared", method);
        false
    } else {
        true
    }
}

/// Reports a failed JNI operation and clears any exception it left pending
/// (for example `new_string` returning `Err` on a large payload). Use it after
/// an `Err` result, before the next JNI call on the same thread; use
/// [`call_and_clear`] for callbacks.
pub fn clear_exception(env: &mut JNIEnv, context: &str) {
    clear_pending_exception(env);
    log::warn!(
        "JNI operation {} failed; its exception was cleared",
        context
    );
}

/// Invokes `onStatusUpdate(String)` on the target Java object.
pub fn notify_status(env: &mut JNIEnv, obj: &JObject, msg: &str) {
    match env.new_string(msg) {
        Ok(jmsg) => {
            call_and_clear(
                env,
                obj,
                "onStatusUpdate",
                "(Ljava/lang/String;)V",
                &[(&jmsg).into()],
            );
        }
        Err(_) => clear_exception(env, "notify_status new_string"),
    }
}

/// Invokes the recording-scoped status callback. The Java side rejects the
/// callback when its generation no longer matches the active recording.
pub fn notify_status_with_session(env: &mut JNIEnv, obj: &JObject, msg: &str, session_id: i32) {
    match env.new_string(msg) {
        Ok(jmsg) => {
            call_and_clear(
                env,
                obj,
                "onStatusUpdate",
                "(Ljava/lang/String;I)V",
                &[(&jmsg).into(), session_id.into()],
            );
        }
        Err(_) => clear_exception(env, "notify_status_with_session new_string"),
    }
}

/// Invokes the recording-scoped final-text callback.
pub fn notify_text_with_session(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    match env.new_string(text) {
        Ok(jtxt) => {
            call_and_clear(
                env,
                obj,
                "onTextTranscribed",
                "(Ljava/lang/String;I)V",
                &[(&jtxt).into(), session_id.into()],
            );
        }
        Err(_) => clear_exception(env, "notify_text_with_session new_string"),
    }
}

/// Invokes the recording-scoped partial-text callback.
pub fn notify_partial_with_session(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    match env.new_string(text) {
        Ok(jtxt) => {
            call_and_clear(
                env,
                obj,
                "onPartialText",
                "(Ljava/lang/String;I)V",
                &[(&jtxt).into(), session_id.into()],
            );
        }
        Err(_) => clear_exception(env, "notify_partial_with_session new_string"),
    }
}

/// Invokes the recording-scoped audio-level callback.
pub fn notify_level_with_session(env: &mut JNIEnv, obj: &JObject, level: f32, session_id: i32) {
    call_and_clear(
        env,
        obj,
        "onAudioLevel",
        "(FI)V",
        &[level.into(), session_id.into()],
    );
}

/// Invokes `onSubtitleText(String, boolean)` on the target Java object.
pub fn notify_subtitle(env: &mut JNIEnv, obj: &JObject, text: &str, is_final: bool) {
    match env.new_string(text) {
        Ok(jtxt) => {
            call_and_clear(
                env,
                obj,
                "onSubtitleText",
                "(Ljava/lang/String;Z)V",
                &[(&jtxt).into(), is_final.into()],
            );
        }
        Err(_) => clear_exception(env, "notify_subtitle new_string"),
    }
}

/// Invokes the recording-scoped auto-stop callback.
pub fn notify_auto_stop_with_session(env: &mut JNIEnv, obj: &JObject, session_id: i32) {
    call_and_clear(env, obj, "onAutoStop", "(I)V", &[session_id.into()]);
}

/// Safely reads a nullable Java `String` and updates the native corrector's
/// ephemeral session vocabulary. Clears any pending JNI exception and catches
/// panics so nothing can unwind across FFI.
pub fn set_ephemeral_context_from_jstring(env: &mut JNIEnv, context: JString) {
    let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        if context.is_null() {
            crate::corrector::clear_ephemeral_context();
            return;
        }
        match env.get_string(&context) {
            Ok(jstr) => {
                let text = String::from(jstr);
                crate::corrector::set_ephemeral_context(&text);
            }
            Err(_) => {
                clear_exception(env, "set_ephemeral_context get_string");
                crate::corrector::clear_ephemeral_context();
            }
        }
    }));
}
