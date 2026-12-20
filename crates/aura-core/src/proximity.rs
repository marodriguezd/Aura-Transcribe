//! The proximity correction stage: Handy's `apply_custom_words`,
//! ported literally.
//!
//! The mechanism is cjpais/Handy's custom-word matcher
//! (`src-tauri/src/audio_toolkit/text.rs` in Handy, MIT — Copyright
//! (c) 2025 CJ Pais), adopted whole by the maintainer's express
//! resolution (2026-12-20): n-grams of up to three words, normalized
//! Levenshtein scoring, the `natural` crate's Soundex (ported below
//! function for function) discounting a phonetic match's score to
//! 30 %, and the 0.18 acceptance threshold as a calibrated constant —
//! never a user setting. It replaces Aura's ES+EN phonetic-key
//! corrector as the dictionary stage's mechanism; that matcher
//! survives only inside the ephemeral context aid
//! (`corrector::correct_with_ephemeral_terms`), a separate stage the
//! contract keeps apart from this one.
//!
//! The port is literal, including the limits Handy accepts: a custom
//! word only participates when its match key is pure ASCII
//! alphanumeric (a term written with `ñ` or accented vowels is inert
//! here — its unaccented spelling participates), a candidate longer
//! than 50 characters is never matched, and terms containing digits
//! can match by edit distance but never receive the phonetic boost.
//!
//! Aura's one structural adaptation is the entry model: where Handy
//! matches a list of correct spellings, Aura's dictionary has two
//! sources — replacement pairs (`wrong => right`) and plain terms —
//! so an entry pairs a *key source* (the term itself, or a pair's
//! wrong side) with the *replacement* it emits (the term itself, or
//! the pair's right side). With key source and replacement equal, the
//! behaviour is Handy's exactly. Entries are applied in priority
//! groups — pairs before terms, the standing sovereignty rule — and
//! inside a group Handy's best-score selection runs unchanged.

use strsim::levenshtein;

/// The acceptance threshold, Handy's default
/// (`word_correction_threshold` = 0.18): a candidate whose combined
/// score is not strictly below this is left as heard. A calibrated
/// constant of the stage, not a user setting.
pub const PROXIMITY_THRESHOLD: f64 = 0.18;

/// Longest transcript candidate the matcher will consider, in
/// characters (Handy's literal cap in `find_best_match`): beyond this
/// length a "word" is a URL, a filename or pasted code, not a
/// mishearing.
pub const MAX_CANDIDATE_CHARS: usize = 50;

// ---------------------------------------------------------------------------
// Soundex, as implemented by the `natural` crate (0.5.0) that Handy
// depends on — ported function for function, quirks included (the
// first letter is kept raw, `h`/`w` are marked `9` and removed before
// de-duplication so they never break the adjacency of equal codes,
// while vowels — `0` — are removed only after de-duplication, so they
// do break it).
// ---------------------------------------------------------------------------

fn get_char_digit(c: char) -> char {
    match c {
        'b' | 'f' | 'p' | 'v' => '1',
        'c' | 'g' | 'j' | 'k' | 'q' | 's' | 'x' | 'z' => '2',
        'd' | 't' => '3',
        'l' => '4',
        'm' | 'n' => '5',
        'r' => '6',
        'h' | 'w' => '9',
        _ => '0',
    }
}

fn strip_similar_chars(chars: &[char]) -> Vec<char> {
    let mut enc_chars = Vec::with_capacity(chars.len());
    enc_chars.push(chars[0]);
    for &c in &chars[1..] {
        enc_chars.push(get_char_digit(c));
    }
    let mut chars_no_hw: Vec<char> = enc_chars.into_iter().filter(|&c| c != '9').collect();
    chars_no_hw.dedup();
    chars_no_hw.into_iter().filter(|&c| c != '0').collect()
}

fn fix_length(mut chars: Vec<char>) -> Vec<char> {
    match chars.len() {
        4 => chars,
        0..=3 => {
            let mut out = Vec::with_capacity(4);
            for idx in 0..4 {
                out.push(if idx < chars.len() { chars[idx] } else { '0' });
            }
            out
        }
        _ => {
            chars.truncate(4);
            chars
        }
    }
}

fn soundex_encoding(chars: &[char]) -> Vec<char> {
    fix_length(strip_similar_chars(chars))
}

fn soundex_code(word: &str) -> Vec<char> {
    let chars: Vec<char> = word.chars().collect();
    soundex_encoding(&chars)
}

/// Whether two words sound alike under `natural`'s Soundex. Handy
/// only calls this on non-empty all-alphabetic ASCII keys
/// (`supports_soundex`); an empty word here simply never matches
/// (the crate would panic on it — this stage never panics).
pub fn soundex(word1: &str, word2: &str) -> bool {
    if word1.is_empty() || word2.is_empty() {
        return false;
    }
    soundex_code(word1) == soundex_code(word2)
}

// ---------------------------------------------------------------------------
// Match keys and candidate generation (Handy's, unchanged).
// ---------------------------------------------------------------------------

/// Builds an n-gram string by cleaning and concatenating words:
/// strips punctuation from each word, lowercases, and joins without
/// spaces. This allows matching "Charge B" against "ChargeBee".
fn build_ngram(words: &[&str]) -> String {
    words
        .iter()
        .map(|w| build_match_key(w))
        .collect::<Vec<_>>()
        .concat()
}

fn build_match_key(word: &str) -> String {
    word.chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(|c| c.to_lowercase())
        .collect()
}

struct CustomWordMatchKey {
    word_index: usize,
    key: String,
}

fn build_custom_word_match_keys(word: &str, word_index: usize) -> Vec<CustomWordMatchKey> {
    let primary_key = build_match_key(word);
    let mut keys = Vec::with_capacity(2);

    // The fallback matcher is intentionally limited to ASCII terms.
    // Its whitespace tokenization and Soundex scoring are not
    // suitable for CJK scripts. Unicode custom words remain available
    // to models that accept them as native decode prompts; they are
    // simply skipped by this fallback.
    if is_supported_fuzzy_key(&primary_key) {
        keys.push(CustomWordMatchKey {
            word_index,
            key: primary_key.clone(),
        });
    }

    if word.contains('&') {
        let expanded_key = build_match_key(&word.replace('&', " and "));
        if is_supported_fuzzy_key(&expanded_key) && expanded_key != primary_key {
            keys.push(CustomWordMatchKey {
                word_index,
                key: expanded_key,
            });
        }
    }

    keys
}

fn is_supported_fuzzy_key(key: &str) -> bool {
    !key.is_empty() && key.chars().all(|c| c.is_ascii_alphanumeric())
}

fn supports_soundex(key: &str) -> bool {
    !key.is_empty() && key.chars().all(|c| c.is_ascii_alphabetic())
}

// ---------------------------------------------------------------------------
// Entries: Handy's custom word, generalised to Aura's two sources.
// ---------------------------------------------------------------------------

/// One dictionary entry for the proximity stage: `key_source` is the
/// text the match keys are built from and `replacement` is the text
/// emitted when it wins. For a plain term the two are the same string
/// (Handy's custom word); for a replacement pair the key source is
/// the wrong side and the replacement is the right side, exactly as
/// written in the dictionary.
#[derive(Clone, Debug, PartialEq)]
pub struct ProximityEntry {
    pub key_source: String,
    pub replacement: String,
}

impl ProximityEntry {
    /// A plain term: matched against its own spelling, replaced by
    /// its own spelling (Handy's custom word).
    pub fn term(text: &str) -> Self {
        ProximityEntry {
            key_source: text.to_string(),
            replacement: text.to_string(),
        }
    }

    /// A replacement pair: matched against the wrong side, replaced
    /// by the right side exactly as written.
    pub fn pair(wrong: &str, right: &str) -> Self {
        ProximityEntry {
            key_source: wrong.to_string(),
            replacement: right.to_string(),
        }
    }
}

/// Finds the best matching entry for a candidate string, using
/// Levenshtein distance and Soundex phonetic matching (Handy's
/// `find_best_match`). Returns the entry index and its score.
fn find_best_match(
    candidate: &str,
    custom_word_match_keys: &[CustomWordMatchKey],
    threshold: f64,
) -> Option<(usize, f64)> {
    if !is_supported_fuzzy_key(candidate) || candidate.chars().count() > MAX_CANDIDATE_CHARS {
        return None;
    }

    let mut best_match: Option<usize> = None;
    let mut best_score = f64::MAX;

    for custom_word_key in custom_word_match_keys {
        // Skip if lengths are too different (optimization + prevents
        // over-matching). Percentage-based check: max 25% length
        // difference (prevents n-grams from matching significantly
        // shorter custom words, e.g., "openaigpt" vs "openai").
        let candidate_len = candidate.chars().count();
        let custom_word_len = custom_word_key.key.chars().count();
        let len_diff = candidate_len.abs_diff(custom_word_len) as f64;
        let max_len = candidate_len.max(custom_word_len) as f64;
        let max_allowed_diff = (max_len * 0.25).max(2.0);
        if len_diff > max_allowed_diff {
            continue;
        }

        // Levenshtein distance, normalized by length.
        let levenshtein_dist = levenshtein(candidate, &custom_word_key.key);
        let levenshtein_score = if max_len > 0.0 {
            levenshtein_dist as f64 / max_len
        } else {
            1.0
        };

        // Soundex is an English/ASCII phonetic algorithm. Numeric
        // terms can still use edit distance, but must not receive a
        // phonetic boost.
        let phonetic_match = supports_soundex(candidate)
            && supports_soundex(&custom_word_key.key)
            && soundex(candidate, &custom_word_key.key);

        // Favor phonetic matches: their score falls to 30%.
        let combined_score = if phonetic_match {
            levenshtein_score * 0.3
        } else {
            levenshtein_score
        };

        if combined_score < threshold && combined_score < best_score {
            best_match = Some(custom_word_key.word_index);
            best_score = combined_score;
        }
    }

    best_match.map(|m| (m, best_score))
}

/// Applies entry groups in priority order, with Handy's scanning
/// loop: at each word, n-grams of up to three words are scored and
/// the closest match wins (never across a punctuation boundary); a
/// matched span is replaced by the entry's replacement with the
/// first word's case pattern and the span's outer punctuation
/// preserved. At any position, the first group that matches claims
/// the span (Aura's pair sovereignty — pairs are group one, terms
/// group two). A single group reduces to Handy's
/// `apply_custom_words` exactly.
/// One substitution the stage claimed: the heard n-gram as it stood
/// in the input text, and the replacement as it landed (the entry's
/// replacement with the first word's case pattern applied, without
/// the span's outer punctuation, which stays in place around it).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Substitution {
    pub heard: String,
    pub written: String,
}

pub fn apply_entry_groups(text: &str, groups: &[&[ProximityEntry]], threshold: f64) -> String {
    apply_entry_groups_with_substitutions(text, groups, threshold).0
}

/// [`apply_entry_groups`], additionally returning every substitution
/// it claimed, in text order (piece M7c: the history underlines them
/// in the entry's original view). The corrected text is identical to
/// the plain function's — this is the single implementation.
pub fn apply_entry_groups_with_substitutions(
    text: &str,
    groups: &[&[ProximityEntry]],
    threshold: f64,
) -> (String, Vec<Substitution>) {
    if groups.iter().all(|g| g.is_empty()) {
        return (text.to_string(), Vec::new());
    }

    // The scan must interleave the groups per position, so this runs
    // the group loop inline rather than once per group over the whole
    // text: applying group after group to the full text would rescan
    // replacements and break pair sovereignty on shared spans.
    let group_keys: Vec<Vec<CustomWordMatchKey>> = groups
        .iter()
        .map(|entries| {
            entries
                .iter()
                .enumerate()
                .flat_map(|(index, entry)| build_custom_word_match_keys(&entry.key_source, index))
                .collect()
        })
        .collect();

    let words: Vec<&str> = text.split_whitespace().collect();
    let mut result = Vec::new();
    let mut substitutions = Vec::new();
    let mut i = 0;

    while i < words.len() {
        let mut best_match: Option<(usize, &ProximityEntry, f64)> = None;

        for (group_index, entries) in groups.iter().enumerate() {
            if entries.is_empty() {
                continue;
            }
            let mut group_best: Option<(usize, &ProximityEntry, f64)> = None;
            for n in (1..=3).rev() {
                if i + n > words.len() {
                    continue;
                }
                let ngram_words = &words[i..i + n];
                if ngram_words[..n.saturating_sub(1)]
                    .iter()
                    .any(|word| !extract_punctuation(word).1.is_empty())
                {
                    continue;
                }
                let ngram = build_ngram(ngram_words);
                if let Some((index, score)) =
                    find_best_match(&ngram, &group_keys[group_index], threshold)
                {
                    let is_better = group_best
                        .as_ref()
                        .is_none_or(|(_, _, best_score)| score < *best_score);
                    if is_better {
                        group_best = Some((n, &entries[index], score));
                    }
                }
            }
            if let Some(found) = group_best {
                best_match = Some(found);
                break;
            }
        }

        if let Some((n, entry, _)) = best_match {
            let ngram_words = &words[i..i + n];
            let (prefix, _) = extract_punctuation(ngram_words[0]);
            let (_, suffix) = extract_punctuation(ngram_words[n - 1]);
            let corrected = preserve_case_pattern(ngram_words[0], &entry.replacement);
            substitutions.push(Substitution {
                heard: ngram_words.join(" "),
                written: corrected.clone(),
            });
            result.push(format!("{}{}{}", prefix, corrected, suffix));
            i += n;
        } else {
            result.push(words[i].to_string());
            i += 1;
        }
    }

    (result.join(" "), substitutions)
}

/// Applies custom word corrections to transcribed text using fuzzy
/// matching — Handy's public function, with its exact semantics:
/// Levenshtein distance for string similarity, Soundex phonetic
/// matching for pronunciation similarity, and n-gram matching for
/// multi-word speech artifacts (e.g., "Charge B" -> "ChargeBee").
pub fn apply_custom_words(text: &str, custom_words: &[String], threshold: f64) -> String {
    if custom_words.is_empty() {
        return text.to_string();
    }
    let entries: Vec<ProximityEntry> = custom_words
        .iter()
        .map(|w| ProximityEntry::term(w))
        .collect();
    apply_entry_groups(text, &[&entries], threshold)
}

/// Preserves the case pattern of the original word when applying a
/// replacement (Handy's `preserve_case_pattern`).
fn preserve_case_pattern(original: &str, replacement: &str) -> String {
    if original.chars().all(|c| c.is_uppercase()) {
        replacement.to_uppercase()
    } else if original.chars().next().is_some_and(|c| c.is_uppercase()) {
        let mut chars: Vec<char> = replacement.chars().collect();
        if let Some(first_char) = chars.get_mut(0) {
            *first_char = first_char.to_uppercase().next().unwrap_or(*first_char);
        }
        chars.into_iter().collect()
    } else {
        replacement.to_string()
    }
}

/// Extracts punctuation prefix and suffix from a word (Handy's
/// `extract_punctuation`, char-boundary safe for multibyte
/// punctuation such as `。` and `「」`).
fn extract_punctuation(word: &str) -> (&str, &str) {
    let prefix_end = word
        .char_indices()
        .find(|(_, c)| c.is_alphanumeric())
        .map(|(index, _)| index)
        .unwrap_or(word.len());
    let suffix_start = word
        .char_indices()
        .rev()
        .find(|(_, c)| c.is_alphanumeric())
        .map(|(index, c)| index + c.len_utf8())
        .unwrap_or(0);

    let prefix = if prefix_end > 0 {
        &word[..prefix_end]
    } else {
        ""
    };

    let suffix = if suffix_start < word.len() {
        &word[suffix_start..]
    } else {
        ""
    };

    (prefix, suffix)
}

/// Whether `text` is the custom words read back instead of a
/// transcript — Handy's `echoes_vocabulary` guard, ported as a
/// defensive check for any engine that receives the dictionary as a
/// decoding-time vocabulary prompt: such a model can answer audio
/// with no speech in it by repeating the list, or the end of it, in
/// order. Three or more of the list's terms, in list order, covering
/// at least 75 % of the text, is the list — not speech.
pub fn echoes_vocabulary(text: &str, vocabulary: &[String]) -> bool {
    let words = |s: &str| -> Vec<String> {
        s.split(|c: char| !c.is_alphanumeric())
            .filter(|word| !word.is_empty())
            .map(str::to_lowercase)
            .collect()
    };
    let said = words(text);
    // Walk the text once, finding the custom words in the order of
    // the list.
    let (mut at, mut found, mut covered) = (0, 0, 0);
    for term in vocabulary.iter().map(|term| words(term)) {
        if term.is_empty() {
            continue;
        }
        if let Some(offset) = said[at..].windows(term.len()).position(|w| w == term) {
            at += offset + term.len();
            found += 1;
            covered += term.len();
        }
    }
    // A sentence that uses a few custom words is speech. Three or
    // more of them in list order, with next to nothing else, is the
    // list.
    found >= 3 && covered * 4 >= said.len() * 3
}

#[cfg(test)]
mod tests {
    use super::*;

    // ---- Handy's own tests for apply_custom_words, ported ----
    // (from audio_toolkit/text.rs in Handy; the filler/normalization
    // tests of that file belong to the cleanup stage, not this one).

    #[test]
    fn test_apply_custom_words_exact_match() {
        let text = "hello world";
        let custom_words = vec!["Hello".to_string(), "World".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert_eq!(result, "Hello World");
    }

    #[test]
    fn test_apply_custom_words_fuzzy_match() {
        let text = "helo wrold";
        let custom_words = vec!["hello".to_string(), "world".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert_eq!(result, "hello world");
    }

    #[test]
    fn test_preserve_case_pattern() {
        assert_eq!(preserve_case_pattern("HELLO", "world"), "WORLD");
        assert_eq!(preserve_case_pattern("Hello", "world"), "World");
        assert_eq!(preserve_case_pattern("hello", "WORLD"), "WORLD");
    }

    #[test]
    fn test_extract_punctuation() {
        assert_eq!(extract_punctuation("hello"), ("", ""));
        assert_eq!(extract_punctuation("!hello?"), ("!", "?"));
        assert_eq!(extract_punctuation("...hello..."), ("...", "..."));
    }

    #[test]
    fn test_extract_punctuation_uses_unicode_boundaries() {
        assert_eq!(extract_punctuation("你好。"), ("", "。"));
        assert_eq!(extract_punctuation("「你好」"), ("「", "」"));
        assert_eq!(extract_punctuation("你好！"), ("", "！"));
    }

    #[test]
    fn test_empty_custom_words() {
        let text = "hello world";
        let custom_words = vec![];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert_eq!(result, "hello world");
    }

    #[test]
    fn test_apply_custom_words_ngram_two_words() {
        let text = "il cui nome è Charge B, che permette";
        let custom_words = vec!["ChargeBee".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert!(result.contains("ChargeBee,"), "unexpected result: {result}");
        assert!(!result.contains("Charge B"));
    }

    #[test]
    fn test_instrumented_variant_matches_plain_and_reports_pairs() {
        // Piece M7c: the instrumented variant is the single
        // implementation — same corrected text as the plain function,
        // plus the claimed pairs in text order. The heard side is the
        // span as it stood, punctuation included ("Charge B,"), so
        // the history can find it verbatim in the entry's original.
        let charge: Vec<ProximityEntry> = ["ChargeBee"]
            .iter()
            .map(|w| ProximityEntry::term(w))
            .collect();
        let text = "il cui nome è Charge B, che permette";
        let (corrected, substitutions) =
            apply_entry_groups_with_substitutions(text, &[&charge], 0.5);
        assert_eq!(corrected, apply_entry_groups(text, &[&charge], 0.5));
        assert_eq!(
            substitutions,
            vec![Substitution {
                heard: "Charge B,".to_string(),
                written: "ChargeBee".to_string(),
            }]
        );

        let kube: Vec<ProximityEntry> = ["Kubernetes"]
            .iter()
            .map(|w| ProximityEntry::term(w))
            .collect();
        let (corrected, substitutions) = apply_entry_groups_with_substitutions(
            "uso kubernets a diario",
            &[&kube],
            PROXIMITY_THRESHOLD,
        );
        assert_eq!(corrected, "uso Kubernetes a diario");
        assert_eq!(
            substitutions,
            vec![Substitution {
                heard: "kubernets".to_string(),
                written: "Kubernetes".to_string(),
            }]
        );

        // No claim, no pairs.
        let (unchanged, none) =
            apply_entry_groups_with_substitutions("texto sin nada", &[&kube], 0.5);
        assert_eq!(unchanged, "texto sin nada");
        assert!(none.is_empty());
    }

    #[test]
    fn test_apply_custom_words_ngram_three_words() {
        let text = "use Chat G P T for this";
        let custom_words = vec!["ChatGPT".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert!(result.contains("ChatGPT"));
    }

    #[test]
    fn test_apply_custom_words_prefers_longer_ngram() {
        let text = "Open AI GPT model";
        let custom_words = vec!["OpenAI".to_string(), "GPT".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert_eq!(result, "OpenAI GPT model");
    }

    #[test]
    fn test_apply_custom_words_ngram_preserves_case() {
        let text = "CHARGE B is great";
        let custom_words = vec!["ChargeBee".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert!(result.contains("CHARGEBEE"));
    }

    #[test]
    fn test_apply_custom_words_ngram_with_spaces_in_custom() {
        // Custom word with space should also match against split words
        let text = "using Mac Book Pro";
        let custom_words = vec!["MacBook Pro".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert_eq!(result, "using MacBook Pro");
    }

    #[test]
    fn test_apply_custom_words_trailing_number_not_doubled() {
        // Verify that trailing non-alpha chars (like numbers) aren't
        // double-counted between build_ngram stripping them and
        // extract_punctuation capturing them
        let text = "use GPT4 for this";
        let custom_words = vec!["GPT-4".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        // Should NOT produce "GPT-44" (double-counting the trailing 4)
        assert!(
            !result.contains("GPT-44"),
            "got double-counted result: {}",
            result
        );
    }

    #[test]
    fn test_apply_custom_words_matches_ampersand_word() {
        let text = "send it to RD for review";
        let custom_words = vec!["R&D".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.18);
        assert_eq!(result, "send it to R&D for review");
    }

    #[test]
    fn test_apply_custom_words_matches_spoken_ampersand_word() {
        let text = "send it to R and D for review";
        let custom_words = vec!["R&D".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.18);
        assert_eq!(result, "send it to R&D for review");
    }

    #[test]
    fn test_apply_custom_words_preserves_ampersand_word() {
        let text = "send it to R&D for review";
        let custom_words = vec!["R&D".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.18);
        assert_eq!(result, "send it to R&D for review");
    }

    #[test]
    fn test_apply_custom_words_handles_unicode_punctuation() {
        let text = "「Handee。」";
        let custom_words = vec!["Handy".to_string()];
        let result = apply_custom_words(text, &custom_words, 0.5);
        assert_eq!(result, "「Handy。」");
    }

    #[test]
    fn test_apply_custom_words_skips_cjk_fuzzy_matching() {
        let text = "你好。";
        let custom_words = vec!["你号".to_string()];
        let result = apply_custom_words(text, &custom_words, 1.0);
        assert_eq!(result, text);
    }

    // ---- The Soundex port, pinned against the `natural` crate ----

    #[test]
    fn soundex_matches_natural_crate_codes() {
        // Equal-code pairs under natural 0.5.0's encoding, including
        // its quirks: the first letter is kept raw, so words that
        // differ only in the first letter never sound alike, and two
        // same-code letters separated by a vowel keep both codes
        // while `h`/`w` between them collapse to one.
        assert!(soundex("chargebee", "chargeb"));
        assert!(soundex("madrid", "madrid"));
        assert!(soundex("robert", "rupert"));
        assert!(soundex("ashcraft", "ashcroft"));
        assert!(!soundex("baca", "vaca"));
        assert!(!soundex("bb", "b"));
        assert!(!soundex("", "b"));
    }

    #[test]
    fn soundex_boost_is_what_lets_a_split_term_match() {
        // Raw normalized Levenshtein for "chargeb" -> "chargebee" is
        // 2/9 ≈ 0.222, above the 0.18 threshold; the Soundex discount
        // (× 0.3) is the only reason the split hearing matches.
        let custom_words = vec!["ChargeBee".to_string()];
        let result = apply_custom_words("uso charge b hoy", &custom_words, PROXIMITY_THRESHOLD);
        assert_eq!(result, "uso ChargeBee hoy");
    }

    #[test]
    fn handy_absorbs_a_short_word_before_a_match() {
        // Verified against Handy's own code, run verbatim (2026-12-20):
        // at the position of a short function word, the squashed
        // n-gram that includes the following entry can score under
        // the threshold — "ahandy" is one edit from "handy" (1/6 ≈
        // 0.167 < 0.18) — and the function word is absorbed into the
        // match. Handy produces exactly these outputs; the port pins
        // them rather than hiding them. In Spanish the exposed words
        // are «a», «e», «y», «o» before a dictionary entry. This is
        // the literal mechanism's sharpest known cost, and the M6
        // calibration reports it as such.
        let handy = vec!["Handy".to_string()];
        assert_eq!(
            apply_custom_words("a handy tool", &handy, PROXIMITY_THRESHOLD),
            "Handy tool"
        );
        let chargebee = vec!["ChargeBee".to_string()];
        assert_eq!(
            apply_custom_words("uso charge b a diario", &chargebee, PROXIMITY_THRESHOLD),
            "uso ChargeBee diario"
        );
    }

    // ---- The vocabulary echo guard (Handy's test, ported) ----

    #[test]
    fn custom_words_read_back_are_not_a_transcript() {
        let words = [
            "Handy",
            "Qwen",
            "VRAM",
            "Claude",
            "Opus",
            "Codex",
            "GPT-6.1 Sol",
        ]
        .map(String::from);

        // The shapes Qwen3-ASR returned for recordings of room noise.
        for echo in [
            "Handy Qwen VRAM Claude Opus Codex GPT-6.1 Sol.",
            "手 Handy Qwen VRAM Claude Opus Codex GPT-6.1 Sol.",
            // Only the end of the list, as with a long one.
            "Claude Opus Codex GPT-6.1 Sol",
            // With a word of its own in front.
            "Ich bin ein Handy Qwen VRAM Claude Opus Codex GPT-6.1 Sol",
        ] {
            assert!(echoes_vocabulary(echo, &words), "{echo}");
        }

        for speech in [
            "",
            "Okay.",
            "I asked Claude to compare Opus and Codex on my Handy fork.",
            // Too few of them to tell from someone saying them.
            "Claude Opus",
            "GPT-6.1 Sol",
            // Not the order of the list.
            "Codex, Opus, Claude",
        ] {
            assert!(!echoes_vocabulary(speech, &words), "{speech}");
        }
        assert!(!echoes_vocabulary("Handy Qwen VRAM", &[]));
    }

    // ---- Entry groups: pair sovereignty over shared spans ----

    #[test]
    fn pair_group_claims_a_span_before_the_term_group() {
        let pairs = vec![ProximityEntry::pair("charge b", "ChargeBee Pro")];
        let terms = vec![ProximityEntry::term("ChargeBee")];
        let result = apply_entry_groups("uso charge b", &[&pairs, &terms], PROXIMITY_THRESHOLD);
        assert_eq!(result, "uso ChargeBee Pro");
    }

    #[test]
    fn empty_groups_pass_the_text_through() {
        let none: &[ProximityEntry] = &[];
        assert_eq!(
            apply_entry_groups("sin diccionario", &[none], PROXIMITY_THRESHOLD),
            "sin diccionario"
        );
    }
}
