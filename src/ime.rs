use jni::JNIEnv;
use jni::objects::{JClass, JObject, JString};

use crate::voice_session::VoiceSessionSlot;

static IME_STATE: VoiceSessionSlot = VoiceSessionSlot::new();

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RustInputMethodService_initNative(
    env: JNIEnv,
    _class: JClass,
    service: JObject,
) {
    IME_STATE.init(env, service);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RustInputMethodService_cleanupNative(
    _env: JNIEnv,
    _class: JClass,
) {
    IME_STATE.cleanup(true);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RustInputMethodService_setEphemeralContext(
    mut env: JNIEnv,
    _class: JClass,
    context: JString,
) {
    crate::jni_util::set_ephemeral_context_from_jstring(&mut env, context);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RustInputMethodService_startRecording(
    env: JNIEnv,
    _class: JClass,
    auto_stop: jni::sys::jboolean,
    session_id: jni::sys::jint,
) {
    IME_STATE.start(env, auto_stop != 0, session_id, false);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RustInputMethodService_stopRecording(
    env: JNIEnv,
    _class: JClass,
) {
    IME_STATE.stop(env);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RustInputMethodService_cancelRecording(
    env: JNIEnv,
    _class: JClass,
) {
    IME_STATE.cancel(env);
}
