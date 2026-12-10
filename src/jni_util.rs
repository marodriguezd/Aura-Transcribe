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
            // SAFETY: `self.reference` is initialized on construction and is dropped once here.
            unsafe {
                ManuallyDrop::drop(&mut self.reference);
            }
            return;
        }
        let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            match self.jvm.attach_current_thread() {
                Ok(_guard) => {
                    // SAFETY: `self.reference` is dropped once while `_guard` keeps the thread attached.
                    unsafe {
                        ManuallyDrop::drop(&mut self.reference);
                    }
                }
                Err(_) => {
                    // The thread could not be attached, so the global
                    // reference must not be deleted from it: leave the
                    // `ManuallyDrop` untouched and leak the one reference.
                    // This path only runs when the VM is already failing,
                    // where a leaked reference beats undefined behaviour.
                }
            }
        }));
    }
}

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

#[inline]
fn clear_pending_exception(env: &mut JNIEnv) -> bool {
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
        true
    } else {
        false
    }
}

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

pub fn clear_exception(env: &mut JNIEnv, context: &str) {
    clear_pending_exception(env);
    log::warn!(
        "JNI operation {} failed; its exception was cleared",
        context
    );
}

pub fn attach_thread<'a>(vm: &'a jni::JavaVM, context: &str) -> Option<jni::AttachGuard<'a>> {
    vm.attach_current_thread()
        .map_err(|e| log::error!("{}: failed to attach JNI thread: {}", context, e))
        .ok()
}

fn call_with_string(
    env: &mut JNIEnv,
    obj: &JObject,
    method: &str,
    sig: &str,
    value: &str,
    extra: Option<JValue<'_, '_>>,
) -> bool {
    let Ok(jstring) = env.new_string(value) else {
        clear_exception(env, method);
        return false;
    };
    let mut args = Vec::with_capacity(2);
    args.push(JValue::from(&jstring));
    args.extend(extra);
    call_and_clear(env, obj, method, sig, &args)
}

fn notify_str_session(env: &mut JNIEnv, obj: &JObject, method: &str, text: &str, session_id: i32) {
    call_with_string(
        env,
        obj,
        method,
        "(Ljava/lang/String;I)V",
        text,
        Some(session_id.into()),
    );
}

pub fn notify_status(env: &mut JNIEnv, obj: &JObject, msg: &str) {
    call_with_string(
        env,
        obj,
        "onStatusUpdate",
        "(Ljava/lang/String;)V",
        msg,
        None,
    );
}

pub fn notify_status_with_session(env: &mut JNIEnv, obj: &JObject, msg: &str, session_id: i32) {
    notify_str_session(env, obj, "onStatusUpdate", msg, session_id);
}

pub fn notify_text_with_session(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    notify_str_session(env, obj, "onTextTranscribed", text, session_id);
}

pub fn notify_partial_with_session(env: &mut JNIEnv, obj: &JObject, text: &str, session_id: i32) {
    notify_str_session(env, obj, "onPartialText", text, session_id);
}

pub fn notify_level_with_session(env: &mut JNIEnv, obj: &JObject, level: f32, session_id: i32) {
    call_and_clear(
        env,
        obj,
        "onAudioLevel",
        "(FI)V",
        &[level.into(), session_id.into()],
    );
}

pub fn notify_subtitle(env: &mut JNIEnv, obj: &JObject, text: &str, is_final: bool) {
    call_with_string(
        env,
        obj,
        "onSubtitleText",
        "(Ljava/lang/String;Z)V",
        text,
        Some(is_final.into()),
    );
}

pub fn notify_auto_stop_with_session(env: &mut JNIEnv, obj: &JObject, session_id: i32) {
    call_and_clear(env, obj, "onAutoStop", "(I)V", &[session_id.into()]);
}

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
