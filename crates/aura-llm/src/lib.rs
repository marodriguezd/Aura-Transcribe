pub mod engine;
pub mod sanitize;

use std::panic::{AssertUnwindSafe, catch_unwind};

use jni::JNIEnv;
use jni::objects::{JClass, JObject, JString};
use jni::sys::{JNI_FALSE, JNI_TRUE, jboolean, jint, jstring};

#[cfg(target_os = "android")]
mod android_log {
    use std::ffi::CString;
    use std::os::raw::{c_char, c_int};

    use log::{Level, LevelFilter, Log, Metadata, Record};
    use once_cell::sync::OnceCell;

    const ANDROID_LOG_INFO: c_int = 4;
    const ANDROID_LOG_WARN: c_int = 5;
    const ANDROID_LOG_ERROR: c_int = 6;
    const TAG: &[u8] = b"aura_llm\0";

    unsafe extern "C" {
        fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
    }

    struct AuraLlmLogger;

    impl Log for AuraLlmLogger {
        fn enabled(&self, metadata: &Metadata) -> bool {
            metadata.level() <= Level::Info
        }

        fn log(&self, record: &Record) {
            if !self.enabled(record.metadata()) {
                return;
            }
            let prio = match record.level() {
                Level::Error => ANDROID_LOG_ERROR,
                Level::Warn => ANDROID_LOG_WARN,
                _ => ANDROID_LOG_INFO,
            };
            let msg = format!("{}", record.args()).replace('\0', " ");
            if let Ok(c_msg) = CString::new(msg) {
                let tag = TAG.as_ptr().cast::<c_char>();
                // SAFETY: TAG is static NUL-terminated and c_msg is a valid CString.
                unsafe {
                    let _ = __android_log_write(prio, tag, c_msg.as_ptr());
                }
            }
        }

        fn flush(&self) {}
    }

    static LOGGER: AuraLlmLogger = AuraLlmLogger;
    static INIT: OnceCell<()> = OnceCell::new();

    pub fn init() {
        INIT.get_or_init(|| {
            if log::set_logger(&LOGGER).is_ok() {
                log::set_max_level(LevelFilter::Info);
            }
        });
    }
}

#[cfg(not(target_os = "android"))]
mod android_log {
    pub fn init() {}
}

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

/// BENCH-ONLY (diagnostic branch, 2026-12-24): link anchor for the
/// foreign-exception capture translation unit in the vendored sys
/// crate (`wrapper_diag.cpp`). The reference exists so the linker
/// pulls that unit — and its `__cxa_throw` interposition — into this
/// cdylib; a dependency's `cargo:rustc-link-arg` cannot do this, as
/// those flags do not propagate to the final link.
#[cfg(target_os = "android")]
unsafe extern "C" {
    fn aura_diag_force_link();
}

/// BENCH-ONLY: see [`aura_diag_force_link`].
#[cfg(target_os = "android")]
fn diag_force_link() {
    // SAFETY: the marker is an empty C function; calling it is a no-op.
    unsafe { aura_diag_force_link() }
}

fn jni_guard<'local, T>(
    env: &mut JNIEnv<'local>,
    name: &str,
    fallback: T,
    f: impl FnOnce(&mut JNIEnv<'local>) -> T,
) -> T {
    let result = catch_unwind(AssertUnwindSafe(|| f(env)));
    clear_pending_exception(env);
    result.unwrap_or_else(|_| {
        log::error!("LocalLlmBridge.{name} panicked");
        fallback
    })
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LocalLlmBridge_nativeLoadModel(
    mut env: JNIEnv,
    _class: JClass,
    model_path: JString,
    threads: jint,
    context_size: jint,
) -> jboolean {
    jni_guard(&mut env, "nativeLoadModel", JNI_FALSE, |env| {
        android_log::init();
        #[cfg(target_os = "android")]
        diag_force_link();
        let Some(path) = read_jstring(env, &model_path) else {
            return JNI_FALSE;
        };
        match engine::load_model(&path, threads, context_size) {
            Ok(()) => JNI_TRUE,
            Err(err) => {
                log::warn!("LocalLlmBridge.nativeLoadModel failed: {err:#}");
                JNI_FALSE
            }
        }
    })
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LocalLlmBridge_nativeGenerate(
    mut env: JNIEnv,
    _class: JClass,
    system_prompt: JString,
    user_prompt: JString,
    max_tokens: jint,
) -> jstring {
    jni_guard(
        &mut env,
        "nativeGenerate",
        JObject::null().into_raw(),
        |env| {
            android_log::init();
            let Some(sys) = read_jstring(env, &system_prompt) else {
                return JObject::null().into_raw();
            };
            let Some(usr) = read_jstring(env, &user_prompt) else {
                return JObject::null().into_raw();
            };
            match engine::generate(&sys, &usr, max_tokens) {
                Ok(Some(text)) => env
                    .new_string(text)
                    .map(|s| s.into_raw())
                    .unwrap_or_else(|_| {
                        clear_pending_exception(env);
                        JObject::null().into_raw()
                    }),
                Ok(None) => JObject::null().into_raw(),
                Err(err) => {
                    log::warn!("LocalLlmBridge.nativeGenerate failed: {err:#}");
                    JObject::null().into_raw()
                }
            }
        },
    )
}

/// The last completed generation's measurements as a `key=value;…`
/// string (see `engine::LastGeneration`), or an empty string when no
/// generation has completed in this process. This is the bench and
/// diagnostics surface for the local engine: it reports what the
/// engine measured itself, on the run that actually happened.
///
/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LocalLlmBridge_nativeLastGenerationStats(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    jni_guard(
        &mut env,
        "nativeLastGenerationStats",
        JObject::null().into_raw(),
        |env| {
            let text = match engine::last_generation() {
                Some(stats) => format!(
                    "tokens={};prompt={};ms={};tps={:.1};gpu_layers={};model_bytes={}",
                    stats.generated_tokens,
                    stats.prompt_tokens,
                    stats.elapsed_ms,
                    stats.tokens_per_second,
                    stats.gpu_layers,
                    stats.model_bytes,
                ),
                None => String::new(),
            };
            env.new_string(text)
                .map(|s| s.into_raw())
                .unwrap_or_else(|_| {
                    clear_pending_exception(env);
                    JObject::null().into_raw()
                })
        },
    )
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LocalLlmBridge_nativeCancel(
    mut env: JNIEnv,
    _class: JClass,
) {
    jni_guard(&mut env, "nativeCancel", (), |_| engine::cancel());
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LocalLlmBridge_nativeUnload(
    mut env: JNIEnv,
    _class: JClass,
) {
    jni_guard(&mut env, "nativeUnload", (), |_| {
        android_log::init();
        engine::unload();
    });
}
