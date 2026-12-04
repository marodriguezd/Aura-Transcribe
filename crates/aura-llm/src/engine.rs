//! Isolated `llama.cpp` CPU-only inference engine singleton.
//!
//! Lifecycle & memory invariants:
//! - `LlamaBackend` is initialized lazily on first model load and logs are
//!   silenced via `void_logs()` to avoid verbose stderr spam.
//! - `LoadedModel` owns the loaded `LlamaModel` and its `(model_path, threads,
//!   context_size)` config. `LlamaContext` is created per `generate()` call and
//!   dropped immediately when generation finishes so KV-cache RAM is not held
//!   idle between dictations.
//! - `unload()` drops `LoadedModel` immediately so OS pages are reclaimed.
//! - `CANCEL_FLAG` is checked before every prefill chunk and every decoded token.

use std::num::NonZeroU32;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;

use anyhow::{anyhow, Context, Result};
use llama_cpp_2::context::params::{KvCacheType, LlamaContextParams};
use llama_cpp_2::llama_backend::LlamaBackend;
use llama_cpp_2::llama_batch::LlamaBatch;
use llama_cpp_2::model::params::LlamaModelParams;
use llama_cpp_2::model::{AddBos, LlamaChatMessage, LlamaModel, Special};
use llama_cpp_2::sampling::LlamaSampler;
use once_cell::sync::{Lazy, OnceCell};

use crate::sanitize::{
    clamp_context_size, clamp_max_tokens, clamp_threads, format_chatml_prompt, sanitize_output,
};

const MAX_PREFILL_BATCH: usize = 128;
const SAMPLER_TEMP: f32 = 0.1;
const SAMPLER_TOP_P: f32 = 0.9;
const SAMPLER_SEED: u32 = 42;

static BACKEND: OnceCell<Result<LlamaBackend, String>> = OnceCell::new();
static CANCEL_FLAG: AtomicBool = AtomicBool::new(false);
static ENGINE_STATE: Lazy<Mutex<Option<LoadedModel>>> = Lazy::new(|| Mutex::new(None));

struct LoadedModel {
    model_path: String,
    threads: u32,
    context_size: u32,
    quantize_kv: Option<bool>,
    model: LlamaModel,
}

#[cfg(target_os = "android")]
fn purge_native_allocator() {
    use std::os::raw::c_int;
    const M_PURGE: c_int = -101;
    const M_PURGE_ALL: c_int = -104;
    extern "C" {
        fn mallopt(param: c_int, value: c_int) -> c_int;
    }
    // SAFETY: Bionic `mallopt` (API 26+) is thread-safe and returns 0 cleanly
    // when an option is unsupported on older Android API levels.
    unsafe {
        if mallopt(M_PURGE_ALL, 0) == 0 {
            let _ = mallopt(M_PURGE, 0);
        }
    }
}

#[cfg(not(target_os = "android"))]
fn purge_native_allocator() {}

fn get_backend() -> Result<&'static LlamaBackend> {
    let result = BACKEND.get_or_init(|| {
        LlamaBackend::init()
            .map(|mut backend| {
                backend.void_logs();
                backend
            })
            .map_err(|e| format!("failed to initialize llama backend: {e}"))
    });
    match result {
        Ok(backend) => Ok(backend),
        Err(msg) => Err(anyhow!("{msg}")),
    }
}

fn lock_state() -> std::sync::MutexGuard<'static, Option<LoadedModel>> {
    ENGINE_STATE.lock().unwrap_or_else(|poisoned| {
        log::warn!("aura-llm engine mutex was poisoned; recovering state");
        poisoned.into_inner()
    })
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

/// Signals any in-flight generation to stop at the next prefill chunk or token.
pub fn cancel() {
    CANCEL_FLAG.store(true, Ordering::SeqCst);
}

/// Returns whether cancellation has been requested.
pub fn is_cancelled() -> bool {
    CANCEL_FLAG.load(Ordering::SeqCst)
}

/// Returns `true` if a GGUF model is currently loaded in memory.
pub fn is_model_loaded() -> bool {
    let guard = lock_state();
    guard.is_some()
}

/// Unloads the currently loaded model immediately so resident memory is reclaimed.
pub fn unload() {
    CANCEL_FLAG.store(true, Ordering::SeqCst);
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

/// Loads a GGUF model from `model_path` with clamped `(threads, context_size)`.
///
/// If the exact same `(model_path, threads, context_size)` is already loaded,
/// returns `Ok(())` immediately without reloading. Loading a different path or
/// configuration unloads the previous model first.
pub fn load_model(model_path: &str, threads: i32, context_size: i32) -> Result<()> {
    let trimmed_path = model_path.trim();
    if trimmed_path.is_empty() {
        return Err(anyhow!("model path is empty"));
    }
    let path = Path::new(trimmed_path);
    if !path.is_file() {
        return Err(anyhow!("model file does not exist"));
    }

    let threads = clamp_threads(threads);
    let context_size = clamp_context_size(context_size);

    let mut guard = lock_state();
    if let Some(loaded) = guard.as_ref() {
        if loaded.model_path == trimmed_path
            && loaded.threads == threads
            && loaded.context_size == context_size
        {
            return Ok(());
        }
    }

    // Drop any previously loaded model before allocating the new one.
    if let Some(prev) = guard.take() {
        drop(prev);
        purge_native_allocator();
    }

    let backend = get_backend()?;
    let model_params = LlamaModelParams::default()
        .with_n_gpu_layers(0)
        .with_use_mmap(true)
        .with_use_mlock(false);
    let model = LlamaModel::load_from_file(backend, path, &model_params)
        .context("failed to load GGUF model")?;

    *guard = Some(LoadedModel {
        model_path: trimmed_path.to_string(),
        threads,
        context_size,
        quantize_kv: None,
        model,
    });
    log::info!(
        "aura-llm: loaded model (threads={}, context_size={})",
        threads,
        context_size
    );
    Ok(())
}

fn render_prompt(model: &LlamaModel, system_prompt: &str, user_prompt: &str) -> String {
    if let Ok(template) = model.chat_template(None) {
        let mut messages = Vec::with_capacity(2);
        let mut valid = true;
        if !system_prompt.trim().is_empty() {
            match LlamaChatMessage::new("system".to_string(), system_prompt.trim().to_string()) {
                Ok(msg) => messages.push(msg),
                Err(_) => valid = false,
            }
        }
        if valid {
            match LlamaChatMessage::new("user".to_string(), user_prompt.to_string()) {
                Ok(msg) => messages.push(msg),
                Err(_) => valid = false,
            }
        }
        if valid {
            if let Ok(formatted) = model.apply_chat_template(&template, &messages, true) {
                if !formatted.trim().is_empty() {
                    return formatted;
                }
            }
        }
    }
    format_chatml_prompt(system_prompt, user_prompt)
}

/// Runs synchronous text generation using the currently loaded model.
///
/// Returns `Ok(None)` when cancelled, or `Ok(Some(sanitized_output))` on completion.
pub fn generate(system_prompt: &str, user_prompt: &str, max_tokens: i32) -> Result<Option<String>> {
    CANCEL_FLAG.store(false, Ordering::SeqCst);
    let max_tokens = clamp_max_tokens(max_tokens);
    let started = std::time::Instant::now();

    let mut guard = lock_state();
    let loaded = guard
        .as_mut()
        .ok_or_else(|| anyhow!("no local LLM model loaded"))?;
    let LoadedModel {
        ref model,
        ref mut quantize_kv,
        threads,
        context_size,
        ..
    } = *loaded;
    let backend = get_backend()?;

    let prompt = render_prompt(model, system_prompt, user_prompt);
    let prompt_tokens = model
        .str_to_token(&prompt, AddBos::Always)
        .context("failed to tokenize prompt")?;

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

    // Prefer Q8_0 KV cache quantization to minimize RAM on 4 GB devices,
    // probing lazily on first generation with automatic fallback to F16.
    let (mut ctx, used_q8) = if let Some(q8) = *quantize_kv {
        let params = build_context_params(threads, context_size, q8);
        let ctx = model
            .new_context(backend, params)
            .context("failed to create llama context")?;
        (ctx, q8)
    } else {
        let q8_params = build_context_params(threads, context_size, true);
        match model.new_context(backend, q8_params) {
            Ok(ctx) => {
                *quantize_kv = Some(true);
                (ctx, true)
            }
            Err(err) => {
                log::info!(
                    "aura-llm: Q8_0 KV cache unavailable ({err}); falling back to default KV cache"
                );
                let params = build_context_params(threads, context_size, false);
                let ctx = model
                    .new_context(backend, params)
                    .context("failed to create llama context")?;
                *quantize_kv = Some(false);
                (ctx, false)
            }
        }
    };

    let batch_cap = MAX_PREFILL_BATCH.min(ctx_limit);
    let mut batch = LlamaBatch::new(batch_cap, 1);

    let generation_res: Result<Option<(Vec<u8>, usize)>> = (|| {
        // Prefill prompt in chunks, checking cancellation before every chunk.
        let mut pos: i32 = 0;
        for chunk in prompt_tokens.chunks(batch_cap) {
            if is_cancelled() {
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
            ctx.decode(&mut batch)
                .context("prompt prefill decode failed")?;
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
            if is_cancelled() {
                return Ok(None);
            }
            let token = sampler.sample(&ctx, batch.n_tokens() - 1);
            if model.is_eog_token(token) {
                break;
            }
            generated_tokens += 1;
            if let Ok(bytes) = model.token_to_bytes(token, Special::Plaintext) {
                output_bytes.extend_from_slice(&bytes);
            }

            if is_cancelled() {
                return Ok(None);
            }
            batch.clear();
            batch
                .add(token, pos, &[0], true)
                .context("failed to add generated token to batch")?;
            pos += 1;
            ctx.decode(&mut batch).context("token decode failed")?;
        }

        if is_cancelled() {
            return Ok(None);
        }

        Ok(Some((output_bytes, generated_tokens)))
    })();

    drop(batch);
    drop(ctx);
    drop(guard);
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

    #[test]
    fn load_nonexistent_model_returns_error_without_panicking() {
        unload();
        let res = load_model("/nonexistent/path/to/model.gguf", 4, 2048);
        assert!(res.is_err());
        assert!(!is_model_loaded());
    }

    #[test]
    fn load_empty_path_returns_error_without_panicking() {
        unload();
        let res = load_model("   ", 4, 2048);
        assert!(res.is_err());
        assert!(!is_model_loaded());
    }

    #[test]
    fn load_invalid_gguf_file_returns_error_without_panicking() {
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
    fn cancel_flag_sets_and_unload_is_safe_when_empty() {
        CANCEL_FLAG.store(false, Ordering::SeqCst);
        assert!(!is_cancelled());
        cancel();
        assert!(is_cancelled());
        unload();
        assert!(!is_model_loaded());
    }
}
