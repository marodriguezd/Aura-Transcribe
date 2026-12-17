use jni::JNIEnv;
use jni::objects::{JClass, JObject, JString};

use crate::voice_session::VoiceSessionSlot;

static FLOATING_STATE: VoiceSessionSlot = VoiceSessionSlot::new();

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_initNative(
    env: JNIEnv,
    _class: JClass,
    service: JObject,
) {
    FLOATING_STATE.init(env, service);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_cleanupNative(
    _env: JNIEnv,
    _class: JClass,
) {
    FLOATING_STATE.cleanup(true);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_setEphemeralContext(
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
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_startRecording(
    env: JNIEnv,
    _class: JClass,
    auto_stop: jni::sys::jboolean,
    session_id: jni::sys::jint,
) {
    FLOATING_STATE.start(env, auto_stop != 0, session_id, false);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_stopRecording(
    env: JNIEnv,
    _class: JClass,
) {
    FLOATING_STATE.stop(env);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_cancelRecording(
    env: JNIEnv,
    _class: JClass,
) {
    FLOATING_STATE.cancel(env);
}
