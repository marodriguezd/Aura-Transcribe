use jni::objects::{JClass, JObject, JString};
use jni::JNIEnv;

use crate::voice_session::VoiceSessionSlot;

static FLOATING_STATE: VoiceSessionSlot = VoiceSessionSlot::new();

#[no_mangle]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_initNative(
    env: JNIEnv,
    _class: JClass,
    service: JObject,
) {
    FLOATING_STATE.init(env, service);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_cleanupNative(
    _env: JNIEnv,
    _class: JClass,
) {
    FLOATING_STATE.cleanup(true);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_setEphemeralContext(
    mut env: JNIEnv,
    _class: JClass,
    context: JString,
) {
    crate::jni_util::set_ephemeral_context_from_jstring(&mut env, context);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_startRecording(
    env: JNIEnv,
    _class: JClass,
    auto_stop: jni::sys::jboolean,
    session_id: jni::sys::jint,
) {
    FLOATING_STATE.start(env, auto_stop != 0, session_id as i32, false);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_stopRecording(
    env: JNIEnv,
    _class: JClass,
) {
    FLOATING_STATE.stop(env);
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_FloatingOverlayService_cancelRecording(
    env: JNIEnv,
    _class: JClass,
) {
    FLOATING_STATE.cancel(env);
}
