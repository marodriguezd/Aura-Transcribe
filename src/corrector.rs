//! Custom-word phonetic correction (post-ASR, pre-delivery).
//!
//! Applies a user-maintained dictionary of "correct" terms to transcript text.
//! Pure phonetic matching, bigram similarity, and dictionary parsing logic
//! are implemented in the decoupled pure Rust `aura-core` workspace crate.

use once_cell::sync::Lazy;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::SystemTime;

pub use aura_core::bigram::*;
pub use aura_core::context::*;
pub use aura_core::corrector::*;
pub use aura_core::phonetic::*;

/// Marker file in filesDir holding the user's terms, one per line. Lines
/// starting with `#` are comments; blank lines are ignored.
pub const CUSTOM_WORDS_FILE: &str = "custom_words";

/// Cached dictionary + the mtime of the file it was loaded from, so we only
/// re-read when the user edits the list.
static CACHE: Lazy<Mutex<Option<CachedDict>>> = Lazy::new(|| Mutex::new(None));

/// Ephemeral per-session terms extracted from the active editor's
/// `DictationContext`, guarded by a monotonic generation counter so a late
/// teardown from a superseded session can never wipe a newer session's terms.
static EPHEMERAL: Lazy<Mutex<EphemeralState>> = Lazy::new(|| Mutex::new(EphemeralState::default()));

/// filesDir path, published by the engine once it has resolved it. Stored
/// globally because `transcribe_shared` runs on worker threads without JNI
/// access; the engine's `do_load` (which has JNIEnv) sets it via
/// [`set_files_dir`].
static FILES_DIR: Lazy<Mutex<Option<PathBuf>>> = Lazy::new(|| Mutex::new(None));

#[derive(Clone)]
struct CachedDict {
    mtime: SystemTime,
    dict: Arc<Dictionary>,
}

#[derive(Clone, Default)]
struct EphemeralState {
    generation: u64,
    terms: Arc<Vec<Term>>,
}

/// Extracts high-signal terms from `raw_context` and stores them as the active
/// ephemeral session vocabulary. Blank input clears any existing ephemeral
/// terms. Returns the generation token assigned to this update.
pub fn set_ephemeral_context(raw_context: &str) -> u64 {
    if raw_context.trim().is_empty() {
        return clear_ephemeral_context();
    }
    let extracted = extract_ephemeral_terms(raw_context, DEFAULT_MAX_EPHEMERAL_TERMS);
    let terms = Arc::new(build_ephemeral_terms(&extracted));
    let count = terms.len();
    let mut guard = EPHEMERAL.lock().unwrap_or_else(|p| p.into_inner());
    guard.generation = guard.generation.wrapping_add(1);
    guard.terms = terms;
    let generation = guard.generation;
    drop(guard);
    log::debug!("ephemeral_context: loaded {} term(s)", count);
    generation
}

/// Unconditionally clears the active ephemeral session vocabulary.
pub fn clear_ephemeral_context() -> u64 {
    let mut guard = EPHEMERAL.lock().unwrap_or_else(|p| p.into_inner());
    guard.generation = guard.generation.wrapping_add(1);
    if !guard.terms.is_empty() {
        guard.terms = Arc::new(Vec::new());
    }
    guard.generation
}

/// Clears the ephemeral session vocabulary only if its generation still matches
/// `expected_gen`, preventing a late cancelled session from wiping a newer
/// session's context.
pub fn clear_ephemeral_context_if_gen(expected_gen: u64) {
    let mut guard = EPHEMERAL.lock().unwrap_or_else(|p| p.into_inner());
    if guard.generation == expected_gen && !guard.terms.is_empty() {
        guard.generation = guard.generation.wrapping_add(1);
        guard.terms = Arc::new(Vec::new());
    }
}

/// Returns the current generation counter of the ephemeral session vocabulary.
pub fn current_ephemeral_gen() -> u64 {
    EPHEMERAL
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .generation
}

/// Publish the filesDir path so the corrector can locate the dictionary.
/// Called once from `engine::do_load` after it resolves filesDir.
pub fn set_files_dir(dir: &Path) {
    *FILES_DIR.lock().unwrap_or_else(|p| p.into_inner()) = Some(dir.to_path_buf());
}

/// Corrects `text` against the user's persistent custom dictionary (highest
/// priority) overlaid with any active ephemeral session terms. Returns the text
/// unchanged when neither source has terms or on any I/O error — correction
/// must never lose text, so the safe fallback is always the raw transcript.
pub fn correct_if_enabled(text: &str) -> String {
    if text.trim().is_empty() {
        return text.to_string();
    }
    let ephemeral = EPHEMERAL
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .terms
        .clone();
    let dict = load_dict();
    match (dict, ephemeral.is_empty()) {
        (None, true) => text.to_string(),
        (Some(d), true) if d.is_empty() => text.to_string(),
        (Some(d), _) => correct_with_ephemeral_terms(text, &d, &ephemeral),
        (None, false) => correct_with_ephemeral_terms(text, &Dictionary::default(), &ephemeral),
    }
}

/// Corrects `text` against ONLY the user's persistent `custom_words` dictionary,
/// ignoring ephemeral dictation-session terms. Used by non-dictation surfaces
/// (e.g. live subtitles) so screen/cursor terms never leak into them.
pub fn correct_persistent_only(text: &str) -> String {
    if text.trim().is_empty() {
        return text.to_string();
    }
    let dict = match load_dict() {
        Some(d) if !d.is_empty() => d,
        _ => return text.to_string(),
    };
    correct(text, &dict)
}

/// Loads the dictionary from disk, returning the cached copy when the file's
/// mtime is unchanged. Returns `None` if no filesDir is set, the file is
/// absent, or reading fails — all treated as "no correction" (safe fallback).
fn load_dict() -> Option<Arc<Dictionary>> {
    let dir = FILES_DIR
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .clone()?;
    let path = dir.join(CUSTOM_WORDS_FILE);
    let metadata = match std::fs::metadata(&path) {
        Ok(m) => m,
        Err(_) => {
            *CACHE.lock().unwrap_or_else(|p| p.into_inner()) = None;
            return None;
        }
    };
    let mtime = match metadata.modified() {
        Ok(t) => t,
        Err(_) => {
            *CACHE.lock().unwrap_or_else(|p| p.into_inner()) = None;
            return None;
        }
    };

    {
        let cache = CACHE.lock().unwrap_or_else(|p| p.into_inner());
        if let Some(cached) = cache.as_ref() {
            if cached.mtime == mtime {
                return Some(cached.dict.clone());
            }
        }
    }

    let raw = match std::fs::read_to_string(&path) {
        Ok(s) => s,
        Err(e) => {
            log::warn!("custom_words: failed to read {}: {}", path.display(), e);
            return None;
        }
    };
    let dict = parse_dict(&raw);
    log::info!(
        "custom_words: loaded {} single + {} multi term(s)",
        dict.single.len(),
        dict.multi.values().map(|v| v.len()).sum::<usize>()
    );
    let dict = Arc::new(dict);
    *CACHE.lock().unwrap_or_else(|p| p.into_inner()) = Some(CachedDict {
        mtime,
        dict: dict.clone(),
    });
    Some(dict)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn dict_single(words: &[&str]) -> Dictionary {
        parse_dict(&words.join("\n"))
    }

    #[test]
    fn unrelated_words_are_never_replaced() {
        let d = dict_single(&["table", "Madrid", "Barcelona", "whisper", "modelo"]);
        assert_eq!(
            correct("I saw a house in the street and wanted to talk", &d),
            "I saw a house in the street and wanted to talk"
        );
    }

    #[test]
    fn exact_match_upgrades_casing() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("I live in madrid", &d), "I live in Madrid");
    }

    #[test]
    fn phonetic_match_replaces_misspelling() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("I love madriz", &d), "I love Madrid");
    }

    #[test]
    fn preserves_allcaps_context() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("MADRIZ is great", &d), "MADRID is great");
    }

    #[test]
    fn no_match_leaves_word_unchanged() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("hello world", &d), "hello world");
    }

    #[test]
    fn seseo_matches_barcelona() {
        let d = dict_single(&["Barcelona"]);
        assert_eq!(correct("I visited barselona", &d), "I visited Barcelona");
    }

    #[test]
    fn v_to_b_matches() {
        let d = dict_single(&["vaca"]);
        assert_eq!(correct("I saw a baca", &d), "I saw a vaca");
    }

    #[test]
    fn punctuation_preserved() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("madrid, city of", &d), "Madrid, city of");
    }

    #[test]
    fn empty_dictionary_passthrough() {
        let d = Dictionary::default();
        assert_eq!(correct("anything goes", &d), "anything goes");
    }

    #[test]
    fn multi_word_term_matched() {
        let d = parse_dict("New York");
        assert_eq!(correct("I live in new york", &d), "I live in New York");
    }

    #[test]
    fn phonetic_key_is_case_folded() {
        assert_eq!(phonetic_key("Madrid"), phonetic_key("madrid"));
        assert_eq!(phonetic_key("BARCELONA"), phonetic_key("Barcelona"));
    }

    #[test]
    fn apply_case_upper_original_uppers_term() {
        assert_eq!(apply_case("madrid", "MADRID"), "MADRID");
    }

    #[test]
    fn apply_case_mixed_keeps_term_casing() {
        assert_eq!(apply_case("Madrid", "Mad"), "Madrid");
    }

    #[test]
    fn apply_case_no_letters_returns_term() {
        assert_eq!(apply_case("madrid", "123"), "madrid");
    }

    #[test]
    fn word_not_in_dictionary_is_preserved() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("café", &d), "café");
    }

    #[test]
    fn empty_input_passthrough() {
        let d = dict_single(&["Madrid"]);
        assert_eq!(correct("", &d), "");
    }

    #[test]
    fn ephemeral_context_generation_prevents_stale_clear() {
        let gen1 = set_ephemeral_context("Working on Nemotron and GGUF in Málaga");
        assert_eq!(
            correct_if_enabled("probando nemotrón en malaga"),
            "probando Nemotron en Málaga"
        );

        // Session 2 replaces context before Session 1 clears.
        let gen2 = set_ephemeral_context("Inspecting PostProcessor and JNI");
        assert_ne!(gen1, gen2);

        // Stale clear from Session 1 must NOT wipe Session 2's terms.
        clear_ephemeral_context_if_gen(gen1);
        assert_eq!(
            correct_if_enabled("llamando a postprocessor por jni"),
            "llamando a PostProcessor por JNI"
        );

        // Matching clear from Session 2 wipes ephemeral terms cleanly.
        clear_ephemeral_context_if_gen(gen2);
        assert_eq!(
            correct_if_enabled("llamando a postprocessor por jni"),
            "llamando a postprocessor por jni"
        );
    }
}
