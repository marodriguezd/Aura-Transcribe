//! SPIKE (P7, plan 1.3 decision D4): ASR-time vocabulary biasing.
//!
//! Question: can the recogniser itself be biased toward the user's
//! dictionary — the spellings in `custom_words` / `dictionary_terms`
//! that today only correct the transcript after recognition (the
//! proximity stage, AGENTS.md §8.3) — so names and terms come out
//! right at recognition time instead of only being repaired
//! afterwards?
//!
//! transcribe-cpp 0.6.0 already carries the mechanism: the generic
//! `RunOptions::vocabulary` field (`Feature::Vocabulary`). Per family
//! it lands as token-level phrase boosting over an Aho-Corasick
//! automaton (Parakeet TDT/RNNT heads), as terms rendered into the
//! `<|startofprev|>` prompt slot (Whisper, Qwen3-ASR), or is stripped
//! with a warning by the dispatcher (models without the feature:
//! Canary, SenseVoice, Cohere, Parakeet CTC head). The engine's
//! streaming entry points accept the same field but the 0.6.0
//! streaming implementations ignore it, so today the bias reaches
//! batch runs only (dictation pieces, file transcription, the
//! subtitle batch fallback and the stream guard's forced re-runs).
//!
//! This module is the seam, and it is **off by default**: nothing is
//! biased unless the `asr_vocab_bias` marker file in filesDir()
//! contains `1`/`true`. The marker is deliberately NOT a registered
//! settings marker yet — adopting this spike in production means
//! registering it in `MarkerStore` (+ its test) and adding a
//! Settings toggle in the same change (AGENTS.md §10). With the
//! marker absent the engine passes an empty vocabulary, which the
//! library guarantees is bit-exact with unbiased decoding.
//!
//! The bias complements the dictionary stage, never replaces it:
//! biasing shifts the recogniser's probabilities toward the terms,
//! the deterministic corrector still runs last on the delivered text
//! and remains the guarantee (see the spike report for the full
//! interaction contract).

/// Marker file (in filesDir()) that turns the spike seam on. Only
/// `1`/`true` enables it — unlike `dictation_cleanup`, absence means
/// OFF: an experimental decode-time input must never arrive uninvited.
pub const BIAS_MARKER_FILE: &str = "asr_vocab_bias";

/// Hard cap on the terms handed to one decode. Whisper's prompt slot
/// holds at most half the decoder window minus one (≈223 tokens for
/// Whisper Small, ≈511 for Large-v3-Turbo); at 1–4 tokens per term,
/// 100 terms stay well inside it, and overflow there drops terms from
/// the end of the list — the cap keeps the priority order meaningful
/// instead of letting the library trim silently. For Parakeet the cap
/// bounds the per-session automaton rebuild.
pub const MAX_BIAS_TERMS: usize = 100;

/// Whether the spike marker is on. Read on every call, like the other
/// engine markers, so flipping the file applies without a reload.
pub fn bias_enabled() -> bool {
    let Some(dir) = crate::corrector::files_dir() else {
        return false;
    };
    match std::fs::read_to_string(dir.join(BIAS_MARKER_FILE)) {
        Ok(raw) => {
            let value = raw.trim();
            value == "1" || value.eq_ignore_ascii_case("true")
        }
        Err(_) => false,
    }
}

/// The terms for one run: empty unless the marker is on. The source is
/// the persistent dictionary (pairs' right sides, then terms, in
/// priority order — `corrector::bias_candidates`), shaped by
/// [`shape_terms`].
pub fn bias_terms() -> Vec<String> {
    if !bias_enabled() {
        return Vec::new();
    }
    shape_terms(crate::corrector::bias_candidates(), MAX_BIAS_TERMS)
}

/// Trim, drop empties, dedupe case-insensitively (first spelling
/// wins), and cap at `cap` entries.
fn shape_terms(candidates: Vec<String>, cap: usize) -> Vec<String> {
    let mut seen = std::collections::HashSet::new();
    let mut out: Vec<String> = Vec::new();
    for candidate in candidates {
        if out.len() >= cap {
            break;
        }
        let term = candidate.trim();
        if term.is_empty() || !seen.insert(term.to_lowercase()) {
            continue;
        }
        out.push(term.to_string());
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn marker_absent_means_off() {
        // No files dir was set in this test process (or it points at a
        // directory without the marker): the seam must stay off.
        assert!(!bias_enabled());
        assert!(bias_terms().is_empty());
    }

    #[test]
    fn shape_dedupes_case_insensitively_and_caps() {
        let input = vec![
            "Astel".to_string(),
            " astel ".to_string(),
            "ASTEL".to_string(),
            "".to_string(),
            "Verdigrís".to_string(),
            "Nemotron".to_string(),
        ];
        assert_eq!(
            shape_terms(input.clone(), 100),
            vec!["Astel", "Verdigrís", "Nemotron"]
        );
        assert_eq!(shape_terms(input, 2), vec!["Astel", "Verdigrís"]);
    }

    #[test]
    fn candidates_come_out_in_priority_order() {
        let dir = std::env::temp_dir().join(format!("aura_bias_terms_test_{}", std::process::id()));
        std::fs::create_dir_all(&dir).expect("temp dir");
        crate::corrector::set_files_dir(&dir);
        std::fs::write(
            dir.join(crate::corrector::CUSTOM_WORDS_FILE),
            "demotron => Nemotron\nAstel\n",
        )
        .expect("write custom words");
        std::fs::write(
            dir.join(crate::corrector::DICTIONARY_TERMS_FILE),
            "Verdigrís\nNew York\nnemotron\n",
        )
        .expect("write terms");
        // Pairs' right sides first, then the pairs file's own plain
        // terms, then the terms list; the case-variant duplicate of
        // the pair's right side in the terms list is dropped.
        assert_eq!(
            shape_terms(crate::corrector::bias_candidates(), MAX_BIAS_TERMS),
            vec!["Nemotron", "Astel", "Verdigrís", "New York"]
        );
        std::fs::remove_dir_all(&dir).ok();
    }
}
