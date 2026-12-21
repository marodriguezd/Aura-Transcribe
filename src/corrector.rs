use once_cell::sync::Lazy;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::SystemTime;

pub use aura_core::bigram::*;
pub use aura_core::cleanup::*;
pub use aura_core::context::*;
pub use aura_core::corrector::*;
pub use aura_core::phonetic::*;

pub const CUSTOM_WORDS_FILE: &str = "custom_words";

/// The dictionary's second source: the terms list (one correct spelling
/// per line, no wrong side), edited by hand on the Dictionary screen
/// and merged over `custom_words` by [`load_dict`].
pub const DICTIONARY_TERMS_FILE: &str = "dictionary_terms";

pub const DICTATION_CLEANUP_FILE: &str = "dictation_cleanup";

/// Whether the deterministic dictation cleanup runs on final dictation
/// text. Same flag semantics as `SettingsManager.readFlagMarker` on the
/// Java side: an absent or empty marker means ON (cleanup is the default),
/// `0` or `false` means the user turned it off in Settings.
pub fn cleanup_enabled() -> bool {
    let dir = FILES_DIR.lock().unwrap_or_else(|p| p.into_inner()).clone();
    let Some(dir) = dir else { return true };
    match std::fs::read_to_string(dir.join(DICTATION_CLEANUP_FILE)) {
        Ok(raw) => {
            let value = raw.trim();
            value.is_empty() || (value != "0" && !value.eq_ignore_ascii_case("false"))
        }
        Err(_) => true,
    }
}

static CACHE: Lazy<Mutex<Option<CachedDict>>> = Lazy::new(|| Mutex::new(None));

/// One ephemeral context for the whole process, shared by the
/// IME, the bubble and the popup (Rust B9 — a conscious decision,
/// not an oversight): the single-capture-surface invariant means
/// only one surface dictates at a time, and the generation
/// counter clears the context when a session ends, so one
/// surface's field terms can only leak into another's dictation
/// if the surfaces actually overlap, which the invariant
/// forbids. Per-surface contexts would buy isolation the
/// invariant already provides.
static EPHEMERAL: Lazy<Mutex<EphemeralState>> = Lazy::new(|| Mutex::new(EphemeralState::default()));

static FILES_DIR: Lazy<Mutex<Option<PathBuf>>> = Lazy::new(|| Mutex::new(None));

#[derive(Clone)]
struct CachedDict {
    /// Modification times of the two dictionary sources; `None` for a
    /// source that does not exist. Either one changing reloads both.
    custom_words_mtime: Option<SystemTime>,
    terms_mtime: Option<SystemTime>,
    dict: Arc<Dictionary>,
}

#[derive(Clone, Default)]
struct EphemeralState {
    generation: u64,
    terms: Arc<Vec<Term>>,
}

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

pub fn clear_ephemeral_context() -> u64 {
    let mut guard = EPHEMERAL.lock().unwrap_or_else(|p| p.into_inner());
    guard.generation = guard.generation.wrapping_add(1);
    if !guard.terms.is_empty() {
        guard.terms = Arc::new(Vec::new());
    }
    guard.generation
}

pub fn clear_ephemeral_context_if_gen(expected_gen: u64) {
    let mut guard = EPHEMERAL.lock().unwrap_or_else(|p| p.into_inner());
    if guard.generation == expected_gen && !guard.terms.is_empty() {
        guard.generation = guard.generation.wrapping_add(1);
        guard.terms = Arc::new(Vec::new());
    }
}

pub fn current_ephemeral_gen() -> u64 {
    EPHEMERAL
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .generation
}

pub fn set_files_dir(dir: &Path) {
    *FILES_DIR.lock().unwrap_or_else(|p| p.into_inner()) = Some(dir.to_path_buf());
}

/// The directory the engine reads its marker/dictionary files from,
/// once `set_files_dir` has run (every surface's init does).
pub fn files_dir() -> Option<PathBuf> {
    FILES_DIR.lock().unwrap_or_else(|p| p.into_inner()).clone()
}

/// The persistent dictionary's spellings as ASR vocabulary-bias
/// candidates (the P7 spike seam in `crate::vocab_bias`), in priority
/// order: replacement pairs' right sides first — the words the user
/// demonstrably says and wants written that way — then single terms,
/// then multi-word terms, each group in dictionary order. Raw: the
/// caller shapes the list (dedupe, cap). Empty when no dictionary is
/// loaded. This is a *hint list for the recogniser*; the dictionary
/// stage itself runs in the engine, after the cleanup and before any
/// refinement (§8.3 of AGENTS.md).
pub fn bias_candidates() -> Vec<String> {
    let Some(dict) = load_dict() else {
        return Vec::new();
    };
    let mut out: Vec<String> = Vec::new();
    let mut counts: Vec<usize> = dict.pairs.keys().copied().collect();
    counts.sort_unstable();
    for count in counts {
        for pair in &dict.pairs[&count] {
            out.push(pair.right.clone());
        }
    }
    for term in &dict.single {
        out.push(term.text.clone());
    }
    let mut counts: Vec<usize> = dict.multi.keys().copied().collect();
    counts.sort_unstable();
    for count in counts {
        for term in &dict.multi[&count] {
            out.push(term.text.clone());
        }
    }
    out
}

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

/// The dictionary stage's engine entry: the persistent dictionary
/// (both sources, merged by [`load_dict`]) applied by the proximity
/// stage (`aura_core::proximity`, Handy's mechanism). No ephemeral
/// context terms — those are the separate ASR-time aid.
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

fn file_mtime(dir: &Path, name: &str) -> Option<SystemTime> {
    std::fs::metadata(dir.join(name)).ok()?.modified().ok()
}

fn read_source(dir: &Path, name: &str) -> String {
    match std::fs::read_to_string(dir.join(name)) {
        Ok(s) => s,
        Err(e) => {
            if e.kind() != std::io::ErrorKind::NotFound {
                log::warn!(
                    "{}: failed to read {}: {}",
                    name,
                    dir.join(name).display(),
                    e
                );
            }
            String::new()
        }
    }
}

/// The persistent dictionary, combined from its two sources: the
/// replacement pairs in `custom_words` and the terms list in
/// `dictionary_terms`. The terms are merged over the pairs file's own
/// entries; precedence between a pair and a term is the matcher's, not
/// the merge order's (pairs always claim a span before plain terms).
fn load_dict() -> Option<Arc<Dictionary>> {
    let dir = FILES_DIR
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .clone()?;
    let custom_words_mtime = file_mtime(&dir, CUSTOM_WORDS_FILE);
    let terms_mtime = file_mtime(&dir, DICTIONARY_TERMS_FILE);
    if custom_words_mtime.is_none() && terms_mtime.is_none() {
        *CACHE.lock().unwrap_or_else(|p| p.into_inner()) = None;
        return None;
    }

    {
        let cache = CACHE.lock().unwrap_or_else(|p| p.into_inner());
        if let Some(cached) = cache.as_ref()
            && cached.custom_words_mtime == custom_words_mtime
            && cached.terms_mtime == terms_mtime
        {
            return Some(cached.dict.clone());
        }
    }

    let mut dict = parse_dict(&read_source(&dir, CUSTOM_WORDS_FILE));
    let terms = parse_terms(&read_source(&dir, DICTIONARY_TERMS_FILE));
    let terms_count = terms.len();
    dict.merge(terms);
    log::info!(
        "dictionary: loaded {} single + {} multi term(s) and {} pair(s), {} of them from the terms list",
        dict.single.len(),
        dict.multi.values().map(|v| v.len()).sum::<usize>(),
        dict.pairs.values().map(|v| v.len()).sum::<usize>(),
        terms_count
    );
    let dict = Arc::new(dict);
    *CACHE.lock().unwrap_or_else(|p| p.into_inner()) = Some(CachedDict {
        custom_words_mtime,
        terms_mtime,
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
    fn initial_letter_mismatch_is_not_a_phonetic_match() {
        // Under Handy's proximity mechanism (M6) the b/v equivalence
        // of the old ES phonetic key is gone — Soundex keeps the
        // first letter raw (B200 ≠ V200) and the raw score 0.25
        // clears nothing. The word stands as heard; see the same
        // test in aura-core's corrector.
        let d = dict_single(&["vaca"]);
        assert_eq!(correct("I saw a baca", &d), "I saw a baca");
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
    fn cleanup_marker_defaults_on_and_honours_opt_out() {
        let dir =
            std::env::temp_dir().join(format!("aura_cleanup_marker_test_{}", std::process::id()));
        std::fs::create_dir_all(&dir).expect("temp dir");
        set_files_dir(&dir);
        // Absent marker: cleanup is on by default.
        assert!(cleanup_enabled());
        std::fs::write(dir.join(DICTATION_CLEANUP_FILE), "0").expect("write marker");
        assert!(!cleanup_enabled());
        std::fs::write(dir.join(DICTATION_CLEANUP_FILE), "1").expect("write marker");
        assert!(cleanup_enabled());
        std::fs::remove_dir_all(&dir).ok();
    }

    #[test]
    fn ephemeral_context_generation_prevents_stale_clear() {
        let gen1 = set_ephemeral_context("Working on Nemotron and GGUF in Málaga");
        assert_eq!(
            correct_if_enabled("probando nemotrón en malaga"),
            "probando Nemotron en Málaga"
        );

        let gen2 = set_ephemeral_context("Inspecting PostProcessor and JNI");
        assert_ne!(gen1, gen2);

        clear_ephemeral_context_if_gen(gen1);
        assert_eq!(
            correct_if_enabled("llamando a postprocessor por jni"),
            "llamando a PostProcessor por JNI"
        );

        clear_ephemeral_context_if_gen(gen2);
        assert_eq!(
            correct_if_enabled("llamando a postprocessor por jni"),
            "llamando a postprocessor por jni"
        );
    }
}
