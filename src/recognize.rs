use jni::JNIEnv;
use jni::objects::{JClass, JObject};

use crate::voice_session::VoiceSessionSlot;

static RECOG_STATE: VoiceSessionSlot = VoiceSessionSlot::new();

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RecognizeActivity_initNative(
    env: JNIEnv,
    _class: JClass,
    activity: JObject,
) {
    RECOG_STATE.init(env, activity);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RecognizeActivity_cleanupNative(
    _env: JNIEnv,
    _class: JClass,
) {
    RECOG_STATE.cleanup(false);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RecognizeActivity_startRecording(
    env: JNIEnv,
    _class: JClass,
    auto_stop: jni::sys::jboolean,
    session_id: jni::sys::jint,
) {
    RECOG_STATE.start(env, auto_stop != 0, session_id, true);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RecognizeActivity_stopRecording(
    env: JNIEnv,
    _class: JClass,
) {
    RECOG_STATE.stop(env);
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_RecognizeActivity_cancelRecording(
    env: JNIEnv,
    _class: JClass,
) {
    RECOG_STATE.cancel(env);
}
