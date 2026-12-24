use std::num::NonZeroU32;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use anyhow::{Context, Result, anyhow};
use llama_cpp_2::context::params::{KvCacheType, LlamaContextParams};
use llama_cpp_2::llama_backend::LlamaBackend;
use llama_cpp_2::llama_batch::LlamaBatch;
use llama_cpp_2::model::params::LlamaModelParams;
use llama_cpp_2::model::{LlamaChatMessage, LlamaModel};
use llama_cpp_2::sampling::LlamaSampler;
use once_cell::sync::Lazy;

use crate::sanitize::{
    clamp_context_size, clamp_max_tokens, clamp_threads, format_chatml_prompt, sanitize_output,
};

const MAX_PREFILL_BATCH: usize = 128;
const SAMPLER_TEMP: f32 = 0.2;
const SAMPLER_TOP_P: f32 = 0.9;
const SAMPLER_SEED: u32 = 42;

/// The backend, once successfully initialised (Rust B5): only
/// success is cached for the process. The previous shape cached
/// the init RESULT in a OnceCell, so one transient failure
/// disabled the local engine until the app restarted; now a
/// failure is remembered as an error string and the next request
/// retries the init.
/// The most recent completed generation's measurements, kept so the
/// app can show (and a bench can read) what the engine actually did —
/// tokens, wall time, throughput, the GPU layers the model was loaded
/// with and the model's own memory footprint — instead of the numbers
/// living only in a log line nobody on the device can see.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct LastGeneration {
    pub generated_tokens: u32,
    pub prompt_tokens: u32,
    pub elapsed_ms: u128,
    pub tokens_per_second: f64,
    /// GPU layers the generating model was loaded with; 0 = the run
    /// was CPU-only (never requested, or a Vulkan request that had
    /// already degraded at load time and was served by the CPU retry).
    pub gpu_layers: u32,
    /// `llama_model_size` of the generating model, in bytes.
    pub model_bytes: u64,
}

static LAST_GENERATION: Mutex<Option<LastGeneration>> = Mutex::new(None);

/// The last completed generation's measurements, if any generation
/// has completed in this process.
pub fn last_generation() -> Option<LastGeneration> {
    *LAST_GENERATION.lock().unwrap()
}

static BACKEND: std::sync::OnceLock<LlamaBackend> = std::sync::OnceLock::new();
static BACKEND_ERROR: Mutex<Option<String>> = Mutex::new(None);
static CANCEL_FLAG: AtomicBool = AtomicBool::new(false);
static ENGINE_STATE: Lazy<Mutex<Option<Arc<LoadedModel>>>> = Lazy::new(|| Mutex::new(None));

struct LoadedModel {
    model_path: String,
    threads: u32,
    context_size: u32,
    /// GPU layers requested for this load (0 = CPU only). Part of the
    /// load identity: a reload under a different hardware_backend marker
    /// must not be served by the cache-hit early return in load_model.
    gpu_layers: u32,
    /// The learned KV-cache quantization preference. It is written once,
    /// by the first generation that probes it, so it keeps its own lock:
    /// the state lock is never held across a generation (see `generate`),
    /// and this one must not be held across one either.
    quantize_kv: Mutex<Option<bool>>,
    model: LlamaModel,
}

#[cfg(target_os = "android")]
fn purge_native_allocator() {
    use std::os::raw::c_int;
    const M_PURGE: c_int = -101;
    const M_PURGE_ALL: c_int = -104;
    unsafe extern "C" {
        fn mallopt(param: c_int, value: c_int) -> c_int;
    }
    // SAFETY: Bionic `mallopt` (API 26+) is thread-safe and returns 0 cleanly
    unsafe {
        if mallopt(M_PURGE_ALL, 0) == 0 {
            let _ = mallopt(M_PURGE, 0);
        }
    }
}

#[cfg(not(target_os = "android"))]
fn purge_native_allocator() {}

fn get_backend() -> Result<&'static LlamaBackend> {
    if let Some(backend) = BACKEND.get() {
        return Ok(backend);
    }
    match LlamaBackend::init().map(|mut backend| {
        backend.void_logs();
        backend
    }) {
        Ok(backend) => {
            // A racing init may have won; the loser's backend is
            // dropped, which is its normal teardown.
            let _ = BACKEND.set(backend);
            match BACKEND.get() {
                Some(stored) => Ok(stored),
                None => Err(anyhow!("backend init raced and vanished")),
            }
        }
        Err(e) => {
            let msg = format!("failed to initialize llama backend: {e}");
            *BACKEND_ERROR.lock().unwrap_or_else(|p| p.into_inner()) = Some(msg.clone());
            Err(anyhow!("{msg}"))
        }
    }
}

fn lock_state() -> std::sync::MutexGuard<'static, Option<Arc<LoadedModel>>> {
    ENGINE_STATE.lock().unwrap_or_else(|poisoned| {
        log::warn!("aura-llm engine mutex was poisoned; recovering state");
        poisoned.into_inner()
    })
}

fn lock_quantize_kv(model: &LoadedModel) -> std::sync::MutexGuard<'_, Option<bool>> {
    model.quantize_kv.lock().unwrap_or_else(|poisoned| {
        log::warn!("aura-llm quantize_kv mutex was poisoned; recovering state");
        poisoned.into_inner()
    })
}

/// The boundary guard's captured C++ exception message, formatted as
/// an error-context suffix (empty when the guard caught nothing).
fn guard_note() -> String {
    match llama_cpp_2::guard::take_last_error() {
        Some(message) => format!(" (C++ exception caught at the boundary: {message})"),
        None => String::new(),
    }
}

fn build_context_params(threads: u32, context_size: u32, quantize_kv: bool) -> LlamaContextParams {
    let n_batch = context_size.min(MAX_PREFILL_BATCH as u32);
    let params = LlamaContextParams::default()
        .with_n_ctx(NonZeroU32::new(context_size))
        .with_n_batch(n_batch)
        .with_n_threads(threads as i32)
        .with_n_threads_batch(threads as i32);
    if quantize_kv {
        params
            .with_type_k(KvCacheType::Q8_0)
            .with_type_v(KvCacheType::Q8_0)
    } else {
        params
    }
}

/// The cancel epoch (Rust B6): every cancel() bumps it, and a
/// generation honours only cancels issued after it started. The
/// previous protocol — a plain flag the next generation reset at
/// its start — could eat a cancel aimed at the generation that
/// had just finished, or lose one issued in the gap.
static CANCEL_EPOCH: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

pub fn cancel() {
    CANCEL_EPOCH.fetch_add(1, Ordering::SeqCst);
    CANCEL_FLAG.store(true, Ordering::SeqCst);
}

pub fn is_cancelled() -> bool {
    CANCEL_FLAG.load(Ordering::SeqCst)
}

pub fn is_model_loaded() -> bool {
    let guard = lock_state();
    guard.is_some()
}

pub fn unload() {
    CANCEL_FLAG.store(true, Ordering::SeqCst);
    // The state lock is only held long enough to detach the model. If a
    // generation is in flight it keeps its own Arc alive and stops at
    // the next cancel-flag check; the model memory is freed when that
    // generation ends, and `is_model_loaded` already reports false.
    let dropped = {
        let mut guard = lock_state();
        guard.take()
    };
    if dropped.is_some() {
        drop(dropped);
        purge_native_allocator();
        log::info!("aura-llm: unloaded local GGUF model");
    }
}

/// GPU offload for the local LLM (P7 GPU spike).
///
/// The `hardware_backend` marker lives in the app's files dir; LLM models
/// live one level below it (`files/llm_models/`, see LocalLlmModelStore),
/// so the marker for a model is `<model path>/../../hardware_backend` —
/// the same file the ASR engine reads. A `"vulkan"` marker asks for full
/// layer offload; anything else (missing file included) is CPU only,
/// which is also what the Models screen currently forces the marker to,
/// so today's behavior is unchanged until the backend is both compiled
/// in (the crate's `vulkan` feature) and un-forced in the UI.
///
/// Offload failure degrades one-way, mirroring the ASR backend module:
/// a load that fails with GPU layers requested is retried once on CPU
/// and the process never asks for GPU layers again.
pub const GPU_LAYERS_ALL: u32 = 999;

static GPU_DEGRADED: AtomicBool = AtomicBool::new(false);

/// Map a `hardware_backend` marker value to a GPU layer count.
pub fn parse_gpu_layers(raw: Option<&str>) -> u32 {
    match raw.map(|s| s.trim().to_ascii_lowercase()).as_deref() {
        Some("vulkan") => GPU_LAYERS_ALL,
        _ => 0,
    }
}

/// The `hardware_backend` marker file governing a model at
/// `<files>/llm_models/<name>`: two levels up, next to the models dir.
pub fn marker_path_for_model(model_path: &Path) -> Option<std::path::PathBuf> {
    model_path
        .parent()?
        .parent()
        .map(|files_dir| files_dir.join("hardware_backend"))
}

/// GPU layers to request for the next load of `model_path`, honoring the
/// one-way degradation latch.
pub fn gpu_layers_for_model_path(model_path: &Path) -> u32 {
    if GPU_DEGRADED.load(Ordering::Relaxed) {
        return 0;
    }
    let Some(marker) = marker_path_for_model(model_path) else {
        return 0;
    };
    let raw = std::fs::read_to_string(marker).ok();
    parse_gpu_layers(raw.as_deref())
}

pub fn load_model(model_path: &str, threads: i32, context_size: i32) -> Result<()> {
    let trimmed_path = model_path.trim();
    if trimmed_path.is_empty() {
        return Err(anyhow!("model path is empty"));
    }
    let path = Path::new(trimmed_path);
    if !path.is_file() {
        return Err(anyhow!("model file does not exist"));
    }
    let gpu_layers = gpu_layers_for_model_path(path);
    match load_model_with_layers(trimmed_path, path, threads, context_size, gpu_layers) {
        Ok(()) => Ok(()),
        Err(e) if gpu_layers > 0 => {
            if !GPU_DEGRADED.swap(true, Ordering::Relaxed) {
                log::warn!(
                    "aura-llm: GPU layer offload failed ({e:#}); degrading to CPU for this process"
                );
            }
            load_model_with_layers(trimmed_path, path, threads, context_size, 0)
        }
        Err(e) => Err(e),
    }
}

fn load_model_with_layers(
    trimmed_path: &str,
    path: &Path,
    threads: i32,
    context_size: i32,
    gpu_layers: u32,
) -> Result<()> {
    let threads = clamp_threads(threads);
    let context_size = clamp_context_size(context_size);

    let mut guard = lock_state();
    if let Some(loaded) = guard.as_ref()
        && loaded.model_path == trimmed_path
        && loaded.threads == threads
        && loaded.context_size == context_size
        && loaded.gpu_layers == gpu_layers
    {
        return Ok(());
    }

    if let Some(prev) = guard.take() {
        drop(prev);
        purge_native_allocator();
    }

    let backend = get_backend()?;
    let model_params = LlamaModelParams::default()
        .with_n_gpu_layers(gpu_layers)
        .with_use_mmap(true)
        .with_use_mlock(false);
    let model = LlamaModel::load_from_file(backend, path, &model_params)
        .context("failed to load GGUF model")?;

    *guard = Some(Arc::new(LoadedModel {
        model_path: trimmed_path.to_string(),
        threads,
        context_size,
        gpu_layers,
        quantize_kv: Mutex::new(None),
        model,
    }));
    log::info!(
        "aura-llm: loaded model (threads={}, context_size={}, gpu_layers={})",
        threads,
        context_size,
        gpu_layers
    );
    Ok(())
}

fn render_prompt(model: &LlamaModel, system_prompt: &str, user_prompt: &str) -> String {
    (|| -> Option<String> {
        let template = model.chat_template(None).ok()?;
        let mut messages = Vec::with_capacity(2);
        if !system_prompt.trim().is_empty() {
            messages.push(
                LlamaChatMessage::new("system".to_string(), system_prompt.trim().to_string())
                    .ok()?,
            );
        }
        messages.push(LlamaChatMessage::new("user".to_string(), user_prompt.to_string()).ok()?);
        let formatted = model.apply_chat_template(&template, &messages, true).ok()?;
        (!formatted.trim().is_empty()).then_some(formatted)
    })()
    .unwrap_or_else(|| format_chatml_prompt(system_prompt, user_prompt))
}

pub fn generate(system_prompt: &str, user_prompt: &str, max_tokens: i32) -> Result<Option<String>> {
    // Consume any cancel latched while nothing was running (it
    // was aimed at no generation) and snapshot the epoch: only a
    // cancel issued from here on aborts this generation (B6).
    let cancel_epoch = CANCEL_EPOCH.load(Ordering::SeqCst);
    CANCEL_FLAG.store(false, Ordering::SeqCst);
    let cancelled = || CANCEL_EPOCH.load(Ordering::SeqCst) != cancel_epoch;
    let max_tokens = clamp_max_tokens(max_tokens);
    let started = std::time::Instant::now();

    // Clone the Arc under the state lock and release the lock for the
    // whole generation: inference can run for seconds, and load_model,
    // unload and is_model_loaded must not queue behind it. Concurrency
    // stays defined — unload() detaches the model from the state and
    // sets the cancel flag, so a generation racing an unload stops at
    // its next token check and its Arc keeps the model alive until it
    // is done with it; a load_model racing a generation replaces the
    // state and the in-flight generation finishes on the old model.
    let loaded = {
        let guard = lock_state();
        guard
            .as_ref()
            .cloned()
            .ok_or_else(|| anyhow!("no local LLM model loaded"))?
    };
    let LoadedModel {
        ref model,
        threads,
        context_size,
        ..
    } = *loaded;
    let backend = get_backend()?;

    let prompt = render_prompt(model, system_prompt, user_prompt);
    // llama-cpp-2 0.1.158 moved tokenization from LlamaModel to LlamaVocab;
    // tokenize() is infallible and (add_special=true, parse_special=true)
    // matches the old str_to_token(prompt, AddBos::Always) call.
    let prompt_tokens = model.vocab().tokenize(prompt.as_bytes(), true, true);

    if prompt_tokens.is_empty() {
        return Err(anyhow!("tokenized prompt is empty"));
    }

    let prompt_token_count = prompt_tokens.len();
    let ctx_limit = context_size as usize;
    if prompt_token_count + 8 > ctx_limit {
        return Err(anyhow!(
            "prompt token count ({}) exceeds context window ({})",
            prompt_token_count,
            ctx_limit
        ));
    }

    let make_ctx = |q8| {
        model
            .new_context(backend, build_context_params(threads, context_size, q8))
            .context("failed to create llama context")
    };
    // Read the learned preference and drop that lock before probing:
    // the probe below writes it back through a fresh lock.
    let probed_q8 = *lock_quantize_kv(&loaded);
    let (mut ctx, used_q8) = match probed_q8 {
        Some(q8) => (make_ctx(q8)?, q8),
        None => match make_ctx(true) {
            Ok(ctx) => {
                *lock_quantize_kv(&loaded) = Some(true);
                (ctx, true)
            }
            Err(err) => {
                log::info!(
                    "aura-llm: Q8_0 KV cache unavailable ({err}); falling back to default KV cache"
                );
                let ctx = make_ctx(false)?;
                *lock_quantize_kv(&loaded) = Some(false);
                (ctx, false)
            }
        },
    };

    let batch_cap = MAX_PREFILL_BATCH.min(ctx_limit);
    let mut batch = LlamaBatch::new(batch_cap, 1);

    let generation_res: Result<Option<(Vec<u8>, usize)>> = (|| {
        let mut pos: i32 = 0;
        for chunk in prompt_tokens.chunks(batch_cap) {
            if cancelled() {
                return Ok(None);
            }
            batch.clear();
            let is_last_chunk = (pos as usize) + chunk.len() == prompt_token_count;
            for (idx, token) in chunk.iter().enumerate() {
                let need_logits = is_last_chunk && idx + 1 == chunk.len();
                batch
                    .add(*token, pos, &[0], need_logits)
                    .context("failed to add prompt token to batch")?;
                pos += 1;
            }
            ctx.decode(&mut batch).with_context(|| {
                format!("prompt prefill decode failed{}", guard_note())
            })?;
        }

        let mut sampler = LlamaSampler::chain_simple([
            LlamaSampler::top_p(SAMPLER_TOP_P, 1),
            LlamaSampler::temp(SAMPLER_TEMP),
            LlamaSampler::dist(SAMPLER_SEED),
        ]);

        let remaining_ctx = ctx_limit.saturating_sub(prompt_token_count);
        let token_budget = max_tokens.min(remaining_ctx);
        let mut output_bytes: Vec<u8> = Vec::with_capacity(token_budget.saturating_mul(4));
        let mut generated_tokens: usize = 0;

        for _ in 0..token_budget {
            if cancelled() {
                return Ok(None);
            }
            let token = sampler.sample(&ctx, batch.n_tokens() - 1);
            if let Some(message) = llama_cpp_2::guard::take_last_error() {
                return Err(anyhow!(
                    "llama.cpp C++ exception caught at the guarded boundary during sampling: {message}"
                ));
            }
            if model.vocab().is_eog(token) {
                break;
            }
            generated_tokens += 1;
            // token_to_bytes() is gone in 0.1.158; token_to_piece() with
            // special=false matches the old Special::Plaintext call (it
            // returns an empty Vec instead of an error for undecodable
            // tokens, which the old `if let Ok(...)` skipped the same way).
            output_bytes.extend_from_slice(&model.vocab().token_to_piece(token, false, None));

            if cancelled() {
                return Ok(None);
            }
            batch.clear();
            batch
                .add(token, pos, &[0], true)
                .context("failed to add generated token to batch")?;
            pos += 1;
            ctx.decode(&mut batch).with_context(|| {
                format!("token decode failed{}", guard_note())
            })?;
        }

        if cancelled() {
            return Ok(None);
        }

        Ok(Some((output_bytes, generated_tokens)))
    })();

    drop(batch);
    drop(ctx);
    let loaded_gpu_layers = loaded.gpu_layers;
    let loaded_model_bytes = loaded.model.size();
    drop(loaded);
    purge_native_allocator();

    let Some((output_bytes, generated_tokens)) = generation_res? else {
        return Ok(None);
    };
    let elapsed = started.elapsed();
    let elapsed_ms = elapsed.as_millis();
    let tok_per_sec = if elapsed.as_secs_f64() > 0.0 {
        generated_tokens as f64 / elapsed.as_secs_f64()
    } else {
        0.0
    };
    *LAST_GENERATION.lock().unwrap() = Some(LastGeneration {
        generated_tokens: generated_tokens as u32,
        prompt_tokens: prompt_token_count as u32,
        elapsed_ms,
        tokens_per_second: tok_per_sec,
        gpu_layers: loaded_gpu_layers,
        model_bytes: loaded_model_bytes,
    });
    log::info!(
        "aura-llm: generated {} tokens (prompt={}) in {}ms ({:.1} tok/s, kv_q8={})",
        generated_tokens,
        prompt_token_count,
        elapsed_ms,
        tok_per_sec,
        used_q8
    );
    let raw_output = String::from_utf8_lossy(&output_bytes);
    Ok(Some(sanitize_output(&raw_output)))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    /// The engine keeps process-global state (`CANCEL_FLAG` and
    /// `ENGINE_STATE`), and the Rust test harness runs tests in parallel
    /// within one process: a neighbouring test's `unload()` sets the shared
    /// cancel flag, which used to flip this module's absolute assertions
    /// about it (`cancel_flag_sets_and_unload_is_safe_when_empty` flaked in
    /// CI exactly that way). Every test in this module holds this lock for
    /// its whole run; assertions stay exactly as strict as before.
    static TEST_LOCK: Mutex<()> = Mutex::new(());

    fn serialized() -> std::sync::MutexGuard<'static, ()> {
        TEST_LOCK.lock().unwrap_or_else(|p| p.into_inner())
    }

    #[test]
    fn load_nonexistent_model_returns_error_without_panicking() {
        let _guard = serialized();
        unload();
        let res = load_model("/nonexistent/path/to/model.gguf", 4, 2048);
        assert!(res.is_err());
        assert!(!is_model_loaded());
    }

    #[test]
    fn load_empty_path_returns_error_without_panicking() {
        let _guard = serialized();
        unload();
        let res = load_model("   ", 4, 2048);
        assert!(res.is_err());
        assert!(!is_model_loaded());
    }

    #[test]
    fn load_invalid_gguf_file_returns_error_without_panicking() {
        let _guard = serialized();
        unload();
        let nonce = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let tmp_path = std::env::temp_dir().join(format!("aura_llm_invalid_{nonce}.gguf"));
        fs::write(&tmp_path, b"not a valid gguf file").expect("write temp file");
        let res = load_model(tmp_path.to_str().unwrap(), 2, 512);
        let _ = fs::remove_file(&tmp_path);
        assert!(res.is_err());
        assert!(!is_model_loaded());
    }

    #[test]
    fn generate_without_model_returns_error_without_panicking() {
        let _guard = serialized();
        unload();
        let res = generate("system", "user", 16);
        assert!(res.is_err());
        assert!(!is_model_loaded());
    }

    #[test]
    fn gpu_layers_parse_only_accepts_an_explicit_vulkan_marker() {
        assert_eq!(parse_gpu_layers(None), 0);
        assert_eq!(parse_gpu_layers(Some("")), 0);
        assert_eq!(parse_gpu_layers(Some("cpu")), 0);
        assert_eq!(parse_gpu_layers(Some("npu")), 0);
        assert_eq!(parse_gpu_layers(Some("vulkan")), GPU_LAYERS_ALL);
        assert_eq!(parse_gpu_layers(Some("  Vulkan \n")), GPU_LAYERS_ALL);
    }

    #[test]
    fn gpu_layers_marker_sits_two_levels_above_the_model() {
        // files/llm_models/<name>.gguf -> files/hardware_backend
        let model = Path::new("/data/files/llm_models/qwen.gguf");
        assert_eq!(
            marker_path_for_model(model),
            Some(std::path::PathBuf::from("/data/files/hardware_backend"))
        );
        // A bare file name has no grandparent: no marker, CPU only.
        assert_eq!(marker_path_for_model(Path::new("qwen.gguf")), None);
    }

    #[test]
    fn gpu_layers_read_the_marker_next_to_the_models_dir() {
        let _guard = serialized();
        let nonce = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let files_dir = std::env::temp_dir().join(format!("aura_llm_marker_{nonce}"));
        let models_dir = files_dir.join("llm_models");
        fs::create_dir_all(&models_dir).expect("create temp models dir");
        let model = models_dir.join("qwen.gguf");

        // No marker file: CPU only (today's behavior).
        assert_eq!(gpu_layers_for_model_path(&model), 0);
        // The marker the Models screen forces today: still CPU only.
        fs::write(files_dir.join("hardware_backend"), "cpu").expect("write cpu marker");
        assert_eq!(gpu_layers_for_model_path(&model), 0);
        // An explicit vulkan marker: full offload requested.
        fs::write(files_dir.join("hardware_backend"), "vulkan").expect("write vulkan marker");
        assert_eq!(gpu_layers_for_model_path(&model), GPU_LAYERS_ALL);

        let _ = fs::remove_dir_all(&files_dir);
    }

    #[test]
    fn cancel_flag_sets_and_unload_is_safe_when_empty() {
        let _guard = serialized();
        CANCEL_FLAG.store(false, Ordering::SeqCst);
        assert!(!is_cancelled());
        cancel();
        assert!(is_cancelled());
        unload();
        assert!(!is_model_loaded());
    }
}
