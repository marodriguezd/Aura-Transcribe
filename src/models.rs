use crate::engine;
use crate::jni_util::JvmGlobalRef;
use jni::JNIEnv;
use jni::objects::{JClass, JObject};

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_ModelsActivity_reloadModelNative(
    env: JNIEnv,
    _class: JClass,
    activity: JObject,
) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );
    let activity_ref = match JvmGlobalRef::new(&env, &activity) {
        Ok(r) => r,
        Err(_) => return,
    };
    std::thread::spawn(move || {
        // Contract: `reset` returns only once the previous engine is fully
        // dropped — it waits for any transcription or stream still using
        // it to finish first — so the reload below never runs two engines
        // (two loaded models) side by side. This thread holds no engine
        // lock and no `Arc` clone while it waits.
        engine::reset();
        let _ = engine::ensure_loaded_from_thread(&activity_ref);
    });
}
