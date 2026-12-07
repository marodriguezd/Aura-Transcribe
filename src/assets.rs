use jni::objects::{JObject, JObjectArray};
use jni::JNIEnv;
use std::path::{Path, PathBuf};

const BUILTIN_MODEL_DIR: &str = "builtin-model";

const EXTRACTION_COMPLETE_MARKER: &str = ".extraction_complete";

const LEGACY_MODEL_DIR: &str = "parakeet-tdt-0.6b-v3-int8";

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

fn asset_manager<'local>(
    env: &mut JNIEnv<'local>,
    context: &JObject,
    ctx: &str,
) -> anyhow::Result<JObject<'local>> {
    jni_result!(
        env,
        ctx,
        env.call_method(
            context,
            "getAssets",
            "()Landroid/content/res/AssetManager;",
            &[]
        )
        .and_then(|v| v.l())
    )
}

fn close_asset_stream(env: &mut JNIEnv, stream: &JObject, ctx: &str) {
    if env.call_method(stream, "close", "()V", &[]).is_err() {
        crate::jni_util::clear_exception(env, ctx);
    }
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

pub fn extract_builtin_model(env: &mut JNIEnv, context: &JObject) -> anyhow::Result<PathBuf> {
    let base_path = files_dir(env, context)?;

    let legacy_dir = base_path.join(LEGACY_MODEL_DIR);
    if legacy_dir.exists() {
        log::info!("Removing legacy ONNX model directory");
        let _ = std::fs::remove_dir_all(&legacy_dir);
    }

    let model_dir = base_path.join(BUILTIN_MODEL_DIR);
    let marker_file = model_dir.join(EXTRACTION_COMPLETE_MARKER);

    if marker_file.exists() && extraction_matches_assets(env, context, &model_dir)? {
        match find_gguf(&model_dir) {
            Ok(p) => return Ok(p),
            Err(e) => {
                let _ = std::fs::remove_file(&marker_file);
                return Err(e);
            }
        }
    }

    if model_dir.exists() {
        log::info!("Removing incomplete model directory for re-extraction");
        let _ = std::fs::remove_dir_all(&model_dir);
    }

    std::fs::create_dir_all(&model_dir)?;

    let asset_manager_obj = asset_manager(env, context, "extract_builtin_model getAssets")?;

    copy_assets_recursively(env, &asset_manager_obj, BUILTIN_MODEL_DIR, &base_path)?;

    let gguf_path = find_gguf(&model_dir)?;

    std::fs::write(&marker_file, "ok")?;
    log::info!("Asset extraction complete, marker written");

    Ok(gguf_path)
}

pub fn invalidate_builtin_model(model_path: &Path) {
    if let Some(dir) = model_path.parent() {
        let marker = dir.join(EXTRACTION_COMPLETE_MARKER);
        if marker.exists() {
            log::warn!("Model load failed, removing extraction marker for re-extraction");
            let _ = std::fs::remove_file(&marker);
        }
    }
}

fn extraction_matches_assets(
    env: &mut JNIEnv,
    context: &JObject,
    model_dir: &Path,
) -> anyhow::Result<bool> {
    let asset_manager_obj = asset_manager(env, context, "extraction_matches_assets getAssets")?;

    let path_jstring = jni_result!(
        env,
        "extraction_matches_assets new_string dir",
        env.new_string(BUILTIN_MODEL_DIR)
    )?;
    let list_array_obj = jni_result!(
        env,
        "extraction_matches_assets list",
        env.call_method(
            &asset_manager_obj,
            "list",
            "(Ljava/lang/String;)[Ljava/lang/String;",
            &[(&path_jstring).into()],
        )
        .and_then(|v| v.l())
    )?;

    let list_array: JObjectArray = list_array_obj.into();
    let len = jni_result!(
        env,
        "extraction_matches_assets get_array_length",
        env.get_array_length(&list_array)
    )?;
    if len <= 0 {
        return Ok(false);
    }

    for i in 0..len {
        let file_name_obj = jni_result!(
            env,
            "extraction_matches_assets get_object_array_element",
            env.get_object_array_element(&list_array, i)
        )?;
        let file_name = jni_get_string(env, "extraction_matches_assets get_string", file_name_obj)?;
        let disk_entry = model_dir.join(&file_name);
        if !disk_entry.exists() {
            log::info!(
                "Bundled asset {} missing from extraction dir — re-extracting",
                file_name
            );
            return Ok(false);
        }

        if disk_entry.is_file() {
            let asset_path = format!("{}/{}", BUILTIN_MODEL_DIR, file_name);
            let path_jstring = jni_result!(
                env,
                "extraction_matches_assets new_string asset",
                env.new_string(&asset_path)
            )?;
            let stream = match jni_result!(
                env,
                "extraction_matches_assets open",
                env.call_method(
                    &asset_manager_obj,
                    "open",
                    "(Ljava/lang/String;)Ljava/io/InputStream;",
                    &[(&path_jstring).into()],
                )
                .and_then(|v| v.l())
            ) {
                Ok(s) => s,
                Err(_) => return Ok(false),
            };
            let avail_res = jni_result!(
                env,
                "extraction_matches_assets available",
                env.call_method(&stream, "available", "()I", &[])
                    .and_then(|v| v.i())
            );
            close_asset_stream(env, &stream, "extraction_matches_assets close");
            let avail = match avail_res {
                Ok(a) if a >= 0 => a as u64,
                Ok(_) => {
                    log::info!(
                        "Bundled asset {} reported negative size — re-extracting",
                        file_name
                    );
                    return Ok(false);
                }
                Err(_) => return Ok(false),
            };
            let disk_len = match disk_entry.metadata() {
                Ok(m) => m.len(),
                Err(_) => return Ok(false),
            };
            if disk_len != avail {
                log::info!("Bundled asset {} size mismatch — re-extracting", file_name);
                return Ok(false);
            }
        }
    }
    Ok(true)
}

fn find_gguf(dir: &Path) -> anyhow::Result<PathBuf> {
    for entry in std::fs::read_dir(dir)? {
        let path = entry?.path();
        if path
            .extension()
            .is_some_and(|ext| ext.eq_ignore_ascii_case("gguf"))
        {
            return Ok(path);
        }
    }
    anyhow::bail!("no GGUF file found in {}", dir.display())
}

fn copy_assets_recursively(
    env: &mut JNIEnv,
    asset_manager: &JObject,
    path: &str,
    target_root: &Path,
) -> anyhow::Result<()> {
    let path_jstring = jni_result!(
        env,
        "copy_assets_recursively new_string",
        env.new_string(path)
    )?;
    let list_array_obj = jni_result!(
        env,
        "copy_assets_recursively list",
        env.call_method(
            asset_manager,
            "list",
            "(Ljava/lang/String;)[Ljava/lang/String;",
            &[(&path_jstring).into()],
        )
        .and_then(|v| v.l())
    )?;

    let list_array: JObjectArray = list_array_obj.into();
    let len = jni_result!(
        env,
        "copy_assets_recursively get_array_length",
        env.get_array_length(&list_array)
    )?;

    if len == 0 {
        return copy_asset_file(env, asset_manager, path, target_root);
    }

    let target_dir = target_root.join(path);
    std::fs::create_dir_all(&target_dir)?;

    for i in 0..len {
        let file_name_obj = jni_result!(
            env,
            "copy_assets_recursively get_object_array_element",
            env.get_object_array_element(&list_array, i)
        )?;
        let file_name = jni_get_string(env, "copy_assets_recursively get_string", file_name_obj)?;

        let child_path = if path.is_empty() {
            file_name
        } else {
            format!("{}/{}", path, file_name)
        };

        copy_assets_recursively(env, asset_manager, &child_path, target_root)?;
    }
    Ok(())
}

fn copy_asset_file(
    env: &mut JNIEnv,
    asset_manager: &JObject,
    asset_path: &str,
    target_root: &Path,
) -> anyhow::Result<()> {
    let path_jstring = jni_result!(
        env,
        "copy_asset_file new_string",
        env.new_string(asset_path)
    )?;
    let result = env.call_method(
        asset_manager,
        "open",
        "(Ljava/lang/String;)Ljava/io/InputStream;",
        &[(&path_jstring).into()],
    );

    match result {
        Ok(stream_val) => {
            let stream_obj = jni_result!(env, "copy_asset_file open result", stream_val.l())?;
            let target_file_path = target_root.join(asset_path);

            let copy_res: anyhow::Result<()> = (|| {
                const CHUNK_SIZE: usize = 64 * 1024;
                let mut file = std::fs::File::create(&target_file_path)?;
                let mut buffer = vec![0u8; CHUNK_SIZE];
                let buffer_j = jni_result!(
                    env,
                    "copy_asset_file new_byte_array",
                    env.new_byte_array(CHUNK_SIZE as jni::sys::jsize)
                )?;

                loop {
                    let bytes_read = jni_result!(
                        env,
                        "copy_asset_file read",
                        env.call_method(&stream_obj, "read", "([B)I", &[(&buffer_j).into()])
                            .and_then(|v| v.i())
                    )?;

                    if bytes_read == -1 {
                        break;
                    }
                    if bytes_read == 0 {
                        continue;
                    }
                    if bytes_read < 0 || (bytes_read as usize) > CHUNK_SIZE {
                        anyhow::bail!(
                            "unexpected InputStream.read return value {} for {}",
                            bytes_read,
                            asset_path
                        );
                    }

                    let bytes_read_usize = bytes_read as usize;
                    // SAFETY: buffer is a CHUNK_SIZE allocation and bytes_read is
                    // validated above to be 0..=CHUNK_SIZE, so the slice stays in bounds.
                    let buffer_slice = unsafe {
                        std::slice::from_raw_parts_mut(
                            buffer.as_mut_ptr() as *mut i8,
                            bytes_read_usize,
                        )
                    };

                    jni_result!(
                        env,
                        "copy_asset_file get_byte_array_region",
                        env.get_byte_array_region(&buffer_j, 0, buffer_slice)
                    )?;

                    use std::io::Write;
                    file.write_all(&buffer[0..bytes_read_usize])?;
                }
                Ok(())
            })();

            close_asset_stream(env, &stream_obj, "copy_asset_file close");
            copy_res?;
            log::info!("Extracted: {:?}", target_file_path);
            Ok(())
        }

        Err(e) => {
            crate::jni_util::clear_exception(env, "copy_asset_file open");
            Err(anyhow::anyhow!("asset not found: {} ({})", asset_path, e))
        }
    }
}
