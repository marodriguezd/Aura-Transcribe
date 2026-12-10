use jni::objects::JObject;
use jni::JNIEnv;
use std::path::PathBuf;

macro_rules! jni_result {
    ($env:expr, $ctx:expr, $call:expr) => {{
        match $call {
            Ok(val) => Ok(val),
            Err(e) => {
                crate::jni_util::clear_exception($env, $ctx);
                Err(anyhow::anyhow!("{}: {}", $ctx, e))
            }
        }
    }};
}

fn jni_get_string(env: &mut JNIEnv, ctx: &str, obj: JObject) -> anyhow::Result<String> {
    let jstr = jni::objects::JString::from(obj);
    // Bind the result before returning so the `JavaStr` temporary is dropped first.
    let out = match env.get_string(&jstr) {
        Ok(s) => Ok(String::from(s)),
        Err(e) => {
            crate::jni_util::clear_exception(env, ctx);
            Err(anyhow::anyhow!("{}: {}", ctx, e))
        }
    };
    out
}

pub fn files_dir(env: &mut JNIEnv, context: &JObject) -> anyhow::Result<PathBuf> {
    let files_dir_obj = jni_result!(
        env,
        "files_dir getFilesDir",
        env.call_method(context, "getFilesDir", "()Ljava/io/File;", &[])
            .and_then(|v| v.l())
    )?;
    let path_str_obj = jni_result!(
        env,
        "files_dir getAbsolutePath",
        env.call_method(
            &files_dir_obj,
            "getAbsolutePath",
            "()Ljava/lang/String;",
            &[],
        )
        .and_then(|v| v.l())
    )?;
    let path_string = jni_get_string(env, "files_dir get_string", path_str_obj)?;
    Ok(PathBuf::from(path_string))
}
