//! Pure-Rust helpers for prompt formatting, output sanitization, and parameter
//! clamping. Kept independent of `llama-cpp-2` and JNI so every edge case is
//! fast and deterministic to unit test.

pub const DEFAULT_THREADS: u32 = 4;
pub const MIN_THREADS: u32 = 1;
pub const MAX_THREADS: u32 = 8;

pub const DEFAULT_CONTEXT_SIZE: u32 = 1024;
pub const MIN_CONTEXT_SIZE: u32 = 512;
pub const MAX_CONTEXT_SIZE: u32 = 4096;

pub const DEFAULT_MAX_TOKENS: usize = 512;
pub const MIN_MAX_TOKENS: usize = 16;
pub const MAX_MAX_TOKENS: usize = 1024;

/// Clamps requested CPU thread count to `1..=8`, defaulting to `4` when `<= 0`.
pub fn clamp_threads(threads: i32) -> u32 {
    if threads <= 0 {
        return DEFAULT_THREADS;
    }
    (threads as u32).clamp(MIN_THREADS, MAX_THREADS)
}

/// Clamps requested KV context window to `512..=4096`, defaulting to `1024` when `<= 0`.
pub fn clamp_context_size(context_size: i32) -> u32 {
    if context_size <= 0 {
        return DEFAULT_CONTEXT_SIZE;
    }
    (context_size as u32).clamp(MIN_CONTEXT_SIZE, MAX_CONTEXT_SIZE)
}

/// Clamps requested maximum generated tokens to `16..=1024`, defaulting to `512` when `<= 0`.
pub fn clamp_max_tokens(max_tokens: i32) -> usize {
    if max_tokens <= 0 {
        return DEFAULT_MAX_TOKENS;
    }
    (max_tokens as usize).clamp(MIN_MAX_TOKENS, MAX_MAX_TOKENS)
}

/// Formats system and user prompts using a standard ChatML template as a
/// fallback when a GGUF model does not embed a chat template in its metadata.
pub fn format_chatml_prompt(system_prompt: &str, user_prompt: &str) -> String {
    let mut out = String::with_capacity(system_prompt.len() + user_prompt.len() + 96);
    if !system_prompt.trim().is_empty() {
        out.push_str("<|im_start|>system\n");
        out.push_str(system_prompt.trim());
        out.push_str("<|im_end|>\n");
    }
    out.push_str("<|im_start|>user\n");
    out.push_str(user_prompt);
    out.push_str("<|im_end|>\n<|im_start|>assistant\n");
    out
}

/// Sanitizes raw model output for dictation post-processing:
/// - Strips `<think>...</think>` reasoning blocks (case-insensitive, multiline).
/// - Strips unclosed `<think>...` trailing blocks and orphan leading `... </think>` prefixes.
/// - Trims surrounding whitespace.
/// - Strips empty markdown code fences (e.g. ```` ```\n``` ````) to `""`.
pub fn sanitize_output(raw: &str) -> String {
    let stripped = strip_think_blocks(raw);
    let trimmed = stripped.trim();
    if is_empty_code_fence(trimmed) {
        return String::new();
    }
    trimmed.to_string()
}

fn strip_think_blocks(input: &str) -> String {
    let lower = input.to_ascii_lowercase();
    let open_tag = "<think>";
    let close_tag = "</think>";

    // Fast path: neither tag is present.
    if !lower.contains(open_tag) && !lower.contains(close_tag) {
        return input.to_string();
    }

    let mut result = String::with_capacity(input.len());
    let mut cursor = 0;

    // If an orphan `</think>` appears before any `<think>` (e.g., when a model
    // template pre-opens `<think>` in the prompt), drop everything up to it.
    if let Some(first_close) = lower.find(close_tag) {
        let first_open = lower.find(open_tag);
        if first_open.map_or(true, |o| first_close < o) {
            cursor = first_close + close_tag.len();
        }
    }

    while cursor < input.len() {
        if let Some(rel_open) = lower[cursor..].find(open_tag) {
            let open_idx = cursor + rel_open;
            result.push_str(&input[cursor..open_idx]);
            let after_open = open_idx + open_tag.len();
            if let Some(rel_close) = lower[after_open..].find(close_tag) {
                cursor = after_open + rel_close + close_tag.len();
            } else {
                // Unclosed `<think>`: drop the remainder to avoid leaking reasoning.
                break;
            }
        } else {
            result.push_str(&input[cursor..]);
            break;
        }
    }

    result
}

fn is_empty_code_fence(trimmed: &str) -> bool {
    if !trimmed.starts_with("```") || !trimmed.ends_with("```") || trimmed.len() < 6 {
        return false;
    }
    let inner = &trimmed[3..trimmed.len() - 3];
    // Allow an optional language tag on the opening fence line (e.g. ```text\n```).
    if let Some(newline_idx) = inner.find('\n') {
        let lang_line = inner[..newline_idx].trim();
        let body = inner[newline_idx + 1..].trim();
        !lang_line.contains(' ') && body.is_empty()
    } else {
        inner.trim().is_empty()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clamps_threads_to_mobile_bounds() {
        assert_eq!(clamp_threads(-5), DEFAULT_THREADS);
        assert_eq!(clamp_threads(0), DEFAULT_THREADS);
        assert_eq!(clamp_threads(1), 1);
        assert_eq!(clamp_threads(4), 4);
        assert_eq!(clamp_threads(8), 8);
        assert_eq!(clamp_threads(32), MAX_THREADS);
    }

    #[test]
    fn clamps_context_size_to_bounds() {
        assert_eq!(clamp_context_size(-1), DEFAULT_CONTEXT_SIZE);
        assert_eq!(clamp_context_size(0), DEFAULT_CONTEXT_SIZE);
        assert_eq!(clamp_context_size(128), MIN_CONTEXT_SIZE);
        assert_eq!(clamp_context_size(2048), 2048);
        assert_eq!(clamp_context_size(16384), MAX_CONTEXT_SIZE);
    }

    #[test]
    fn clamps_max_tokens_to_bounds() {
        assert_eq!(clamp_max_tokens(-10), DEFAULT_MAX_TOKENS);
        assert_eq!(clamp_max_tokens(0), DEFAULT_MAX_TOKENS);
        assert_eq!(clamp_max_tokens(4), MIN_MAX_TOKENS);
        assert_eq!(clamp_max_tokens(256), 256);
        assert_eq!(clamp_max_tokens(4096), MAX_MAX_TOKENS);
    }

    #[test]
    fn formats_chatml_with_and_without_system_prompt() {
        let with_sys = format_chatml_prompt("Clean punctuation.", "hola mundo");
        assert_eq!(
            with_sys,
            "<|im_start|>system\nClean punctuation.<|im_end|>\n\
             <|im_start|>user\nhola mundo<|im_end|>\n\
             <|im_start|>assistant\n"
        );

        let without_sys = format_chatml_prompt("   ", "hello world");
        assert_eq!(
            without_sys,
            "<|im_start|>user\nhello world<|im_end|>\n\
             <|im_start|>assistant\n"
        );
    }

    #[test]
    fn sanitizes_single_and_multiline_think_blocks() {
        let raw =
            "<think>\nStep 1: analyze Spanish punctuation.\nStep 2: fix.\n</think>\n\nHola, mundo.";
        assert_eq!(sanitize_output(raw), "Hola, mundo.");

        let multi = "<THINK>first</THINK>Hello <think>second\nline</think>world!";
        assert_eq!(sanitize_output(multi), "Hello world!");
    }

    #[test]
    fn sanitizes_unclosed_and_orphan_think_tags() {
        assert_eq!(sanitize_output("<think>still reasoning without end"), "");
        assert_eq!(
            sanitize_output("Visible prefix<think>leaked reasoning"),
            "Visible prefix"
        );
        assert_eq!(
            sanitize_output("pre-opened reasoning</think>\nFinal answer."),
            "Final answer."
        );
    }

    #[test]
    fn preserves_normal_text_and_strips_empty_code_fences() {
        assert_eq!(
            sanitize_output("  ¿Cómo estás, mañana?  \n"),
            "¿Cómo estás, mañana?"
        );
        assert_eq!(sanitize_output("```\n```"), "");
        assert_eq!(sanitize_output("```text\n  \n```"), "");
        assert_eq!(sanitize_output("```\nhello\n```"), "```\nhello\n```");
    }
}
