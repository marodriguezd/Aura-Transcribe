use crate::engine;
use crate::jni_util::JvmGlobalRef;
use jni::JNIEnv;
use jni::objects::{JClass, JObject};

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_MainActivity_initNative(
    env: JNIEnv,
    _class: JClass,
    activity: JObject,
) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );

    let activity_ref = match JvmGlobalRef::new(&env, &activity) {
        Ok(r) => r,
        Err(e) => {
            log::error!("MainActivity_initNative: failed to ref activity: {:?}", e);
            return;
        }
    };

    std::thread::spawn(move || {
        let _ = engine::ensure_loaded_from_thread(&activity_ref);
    });
}
