use std::collections::HashMap;
use std::sync::Mutex;

use crate::bigram::{compute_bigrams, cosine_similarity_precomputed};
use crate::phonetic::{levenshtein_distance, phonetic_key};
use crate::proximity::{
    PROXIMITY_THRESHOLD, ProximityEntry, Substitution, apply_entry_groups_with_substitutions,
};

pub const MAX_PHONETIC_DISTANCE: usize = 2;

/// Longest transcript candidate (a single word, or the joined words of a
/// multi-word window) the matcher will consider, in characters. Borrowed
/// from Handy's custom-word matcher: beyond this length a "word" is a
/// URL, a filename or pasted code, not a mishearing, and phonetic
/// matching over it is all downside. The companion length guard needs no
/// separate rule here: the edit-distance budget above is absolute
/// (≤ 2), and a match's length difference can never exceed its edit
/// distance, so Aura's cap is equal or stricter than a 25% length-ratio
/// rule at every candidate length.
pub const MAX_CANDIDATE_CHARS: usize = 50;

/// Most transcript words one spoken term may have been split into by
/// the ASR and still be rejoined to match a one-word term («charge b»
/// for ChargeBee). Handy caps the transcript-side run it joins at 3
/// words; the same cap keeps the rejoined match from reaching across
/// real phrases.
pub const MAX_SPLIT_WINDOW: usize = 3;

/// A word's precomputed bigram counts paired with its vector norm.
type WordBigrams = (HashMap<(char, char), u32>, f64);

const EPHEMERAL_MIN_CHARS_DIST_1: usize = 5;
const EPHEMERAL_MIN_CHARS_DIST_2: usize = 7;
const EPHEMERAL_MIN_COSINE_DIST_1: f64 = 0.35;
const EPHEMERAL_MIN_COSINE_DIST_2: f64 = 0.45;

#[derive(Clone, Debug, PartialEq)]
pub struct Term {
    pub text: String,
    pub lower: String,
    pub key: String,
    pub key_chars: usize,
    pub bigrams: HashMap<(char, char), u32>,
    pub bigram_norm: f64,
}

/// A replacement pair parsed from a `wrong => right` dictionary line: the
/// `wrong` side is matched with the same rules as a plain term, and a match
/// is replaced by `right` exactly as written.
#[derive(Clone, Debug, PartialEq)]
pub struct Pair {
    pub wrong: Term,
    pub right: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Dictionary {
    pub single: Vec<Term>,
    pub multi: HashMap<usize, Vec<Term>>,
    /// Replacement pairs, keyed by the word count of the wrong side.
    pub pairs: HashMap<usize, Vec<Pair>>,
}

impl Dictionary {
    /// Folds another dictionary into this one: its terms and pairs are
    /// appended after the existing entries. This is how the engine
    /// combines the dictionary's two sources — the replacement pairs
    /// (`custom_words`) and the terms list (`dictionary_terms`) — into
    /// the single dictionary the final stage applies. Entry order
    /// cannot change precedence: the matcher always tries pairs before
    /// plain terms on any span, whichever file an entry came from.
    pub fn merge(&mut self, other: Dictionary) {
        self.single.extend(other.single);
        for (count, mut terms) in other.multi {
            self.multi.entry(count).or_default().append(&mut terms);
        }
        for (count, mut pairs) in other.pairs {
            self.pairs.entry(count).or_default().append(&mut pairs);
        }
    }

    pub fn is_empty(&self) -> bool {
        self.single.is_empty() && self.multi.is_empty() && self.pairs.is_empty()
    }

    pub fn len(&self) -> usize {
        self.single.len()
            + self.multi.values().map(|v| v.len()).sum::<usize>()
            + self.pairs.values().map(|v| v.len()).sum::<usize>()
    }
}

pub fn build_term(raw: &str) -> Option<Term> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    let lower = trimmed.to_lowercase();
    let key = phonetic_key(&lower);
    let key_chars = key.chars().count();
    let (bigrams, bigram_norm) = compute_bigrams(&lower);
    Some(Term {
        text: trimmed.to_string(),
        lower,
        key,
        key_chars,
        bigrams,
        bigram_norm,
    })
}

pub fn build_ephemeral_terms(terms: &[String]) -> Vec<Term> {
    terms.iter().filter_map(|t| build_term(t)).collect()
}

/// Pathological-input bounds for the dictionary parsers (Rust
/// B3): the files are user-editable and the learner appends to
/// them, so an unbounded file would tax every dictation. The
/// caps sit far above any real dictionary.
pub const MAX_DICT_LINES: usize = 20_000;
pub const MAX_DICT_LINE_CHARS: usize = 256;

pub fn parse_dict(raw: &str) -> Dictionary {
    let mut single = Vec::new();
    let mut multi: HashMap<usize, Vec<Term>> = HashMap::new();
    let mut pairs: HashMap<usize, Vec<Pair>> = HashMap::new();
    for line in raw.lines().take(MAX_DICT_LINES) {
        if line.chars().count() > MAX_DICT_LINE_CHARS {
            continue;
        }
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            continue;
        }
        if let Some((wrong, right)) = trimmed.split_once("=>") {
            let wrong = wrong.trim();
            let right = right.trim();
            if wrong.is_empty() || right.is_empty() {
                continue;
            }
            let Some(term) = build_term(wrong) else {
                continue;
            };
            let word_count = wrong.split_whitespace().count();
            pairs.entry(word_count).or_default().push(Pair {
                wrong: term,
                right: right.to_string(),
            });
            continue;
        }
        let Some(term) = build_term(trimmed) else {
            continue;
        };
        let word_count = trimmed.split_whitespace().count();
        if word_count > 1 {
            multi.entry(word_count).or_default().push(term);
        } else {
            single.push(term);
        }
    }
    Dictionary {
        single,
        multi,
        pairs,
    }
}

/// Parses the terms list (the `dictionary_terms` file): one term per
/// line, each carrying its correct spelling — a name, a brand, a piece
/// of jargon — with no wrong side. A term is matched against the final
/// text with the same exact/phonetic rules as a dictionary word, so the
/// first mishearing of a known term is caught before any correction
/// pair exists for it. Pair lines are not terms and are skipped (a
/// `wrong => right` line belongs in `custom_words`); `#` comments and
/// blank lines are ignored, exactly as in [`parse_dict`].
pub fn parse_terms(raw: &str) -> Dictionary {
    let mut single = Vec::new();
    let mut multi: HashMap<usize, Vec<Term>> = HashMap::new();
    for line in raw.lines().take(MAX_DICT_LINES) {
        if line.chars().count() > MAX_DICT_LINE_CHARS {
            continue;
        }
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') || trimmed.contains("=>") {
            continue;
        }
        let Some(term) = build_term(trimmed) else {
            continue;
        };
        let word_count = trimmed.split_whitespace().count();
        if word_count > 1 {
            multi.entry(word_count).or_default().push(term);
        } else {
            single.push(term);
        }
    }
    Dictionary {
        single,
        multi,
        pairs: HashMap::new(),
    }
}

fn best_match(word_lower: &str, terms: &[Term], ephemeral: bool) -> Option<usize> {
    if word_lower.chars().count() > MAX_CANDIDATE_CHARS {
        return None;
    }
    if let Some(idx) = terms.iter().position(|t| t.lower == word_lower) {
        return Some(idx);
    }
    let key = phonetic_key(word_lower);
    let key_chars = key.chars().count();
    if ephemeral && key_chars < 3 {
        return None;
    }

    let mut best: Option<(usize, f64, usize)> = None;
    let mut word_bigrams: Option<WordBigrams> = None;

    for (idx, t) in terms.iter().enumerate() {
        if ephemeral && t.key_chars < 3 {
            continue;
        }
        let max_dist = if ephemeral {
            if key_chars >= EPHEMERAL_MIN_CHARS_DIST_2 && t.key_chars >= EPHEMERAL_MIN_CHARS_DIST_2
            {
                MAX_PHONETIC_DISTANCE
            } else if key_chars >= EPHEMERAL_MIN_CHARS_DIST_1
                && t.key_chars >= EPHEMERAL_MIN_CHARS_DIST_1
            {
                1
            } else {
                0
            }
        } else if key_chars <= 4 || t.key_chars <= 4 {
            1
        } else {
            MAX_PHONETIC_DISTANCE
        };
        if key_chars.abs_diff(t.key_chars) > max_dist {
            continue;
        }
        let dist = levenshtein_distance(&key, &t.key);
        if dist > max_dist {
            continue;
        }

        let (wb, wb_norm) = word_bigrams.get_or_insert_with(|| compute_bigrams(word_lower));
        let sim = cosine_similarity_precomputed(wb, *wb_norm, &t.bigrams, t.bigram_norm);
        if ephemeral
            && ((dist == 1 && sim < EPHEMERAL_MIN_COSINE_DIST_1)
                || (dist >= 2 && sim < EPHEMERAL_MIN_COSINE_DIST_2))
        {
            continue;
        }
        let neg = -sim;
        if !matches!(best, Some((bd, bn, _)) if (dist, neg) >= (bd, bn)) {
            best = Some((dist, neg, idx));
        }
    }
    best.map(|(_, _, idx)| idx)
}

pub fn best_term(word_lower: &str, terms: &[Term]) -> Option<String> {
    best_match(word_lower, terms, false).map(|idx| terms[idx].text.clone())
}

pub fn best_term_ephemeral(word_lower: &str, terms: &[Term]) -> Option<String> {
    best_match(word_lower, terms, true).map(|idx| terms[idx].text.clone())
}

/// Finds the replacement pair whose wrong side best matches `joined`
/// (already lowercased), using the same exact/phonetic rules as plain terms.
fn best_pair<'a>(joined: &str, pairs: &'a [Pair], wrong_terms: &[Term]) -> Option<&'a Pair> {
    best_match(joined, wrong_terms, false).map(|idx| &pairs[idx])
}

pub fn apply_case(term: &str, original: &str) -> String {
    let letters: Vec<char> = original.chars().filter(|c| c.is_alphabetic()).collect();
    if letters.is_empty() {
        return term.to_string();
    }
    if letters.iter().all(|c| c.is_uppercase()) {
        return term.to_uppercase();
    }
    if letters[0].is_uppercase() {
        // Capitalised pattern (sentence start): the replacement keeps
        // the capital of the token it replaces. This matters most at
        // the pipeline's final dictionary stage, which runs after the
        // cleanup has already capitalised sentence initials — a
        // lowercase-stored term must not undo that.
        let mut chars = term.chars();
        if let Some(first) = chars.next() {
            return first.to_uppercase().collect::<String>() + chars.as_str();
        }
    }
    term.to_string()
}

/// The replacement text for a pair whose wrong side matched starting at
/// a word with the given original form. Pair right sides are emitted
/// exactly as written — with one exception, carried from the final-stage
/// placement: when the replaced span starts capitalised (sentence
/// start, after the cleanup's capitalisation), the right side takes
/// that initial capital, so the dictionary never undoes the cleanup's
/// sentence case. All-caps spans deliberately keep the stored form
/// verbatim (unlike plain terms, whose all-caps adaptation is pinned
/// separately).
fn pair_replacement(right: &str, original: &str) -> String {
    let mut letters = original.chars().filter(|c| c.is_alphabetic());
    let Some(first) = letters.next() else {
        return right.to_string();
    };
    if !first.is_uppercase() || letters.all(|c| c.is_uppercase()) {
        return right.to_string();
    }
    let mut chars = right.chars();
    match chars.next() {
        Some(c) => c.to_uppercase().collect::<String>() + chars.as_str(),
        None => right.to_string(),
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Segment {
    Word(String),
    Sep(String),
}

pub fn is_word_char(c: char, prev: char, next: char) -> bool {
    c.is_alphanumeric()
        || c == '\''
        || c == '\u{2019}'
        || ((c == '.' || c == '-' || c == '_') && prev.is_alphanumeric() && next.is_alphanumeric())
}

pub fn tokenize(text: &str) -> Vec<Segment> {
    let chars: Vec<char> = text.chars().collect();
    let mut out = Vec::new();
    let mut buf = String::new();
    let mut is_word = false;
    let push_seg = |out: &mut Vec<Segment>, word: bool, s: String| {
        if !s.is_empty() {
            out.push(if word {
                Segment::Word(s)
            } else {
                Segment::Sep(s)
            });
        }
    };
    for (i, &c) in chars.iter().enumerate() {
        let prev = if i > 0 { chars[i - 1] } else { '\0' };
        let next = chars.get(i + 1).copied().unwrap_or('\0');
        let wc = is_word_char(c, prev, next);
        if wc != is_word {
            push_seg(&mut out, is_word, std::mem::take(&mut buf));
            is_word = wc;
        }
        buf.push(c);
    }
    push_seg(&mut out, is_word, buf);
    out
}

/// Builds the proximity stage's entry groups from the dictionary:
/// replacement pairs first (the sovereign group), then the plain
/// terms. Construction order is deterministic — pairs by wrong-side
/// word count, then file order; single terms in file order, then
/// multi-word terms by word count — because entry order is the
/// tiebreak when two entries score exactly alike.
fn proximity_entries(dict: &Dictionary) -> (Vec<ProximityEntry>, Vec<ProximityEntry>) {
    let mut pair_counts: Vec<usize> = dict.pairs.keys().copied().collect();
    pair_counts.sort_unstable();
    let pairs: Vec<ProximityEntry> = pair_counts
        .iter()
        .flat_map(|count| &dict.pairs[count])
        .map(|pair| ProximityEntry::pair(&pair.wrong.text, &pair.right))
        .collect();

    let mut terms: Vec<ProximityEntry> = dict
        .single
        .iter()
        .map(|term| ProximityEntry::term(&term.text))
        .collect();
    let mut multi_counts: Vec<usize> = dict.multi.keys().copied().collect();
    multi_counts.sort_unstable();
    for count in multi_counts {
        terms.extend(
            dict.multi[&count]
                .iter()
                .map(|term| ProximityEntry::term(&term.text)),
        );
    }

    (pairs, terms)
}

/// Applies the persistent dictionary to a text — the dictionary
/// stage of the pipeline. Since the M6 piece this is Handy's
/// proximity mechanism (see [`crate::proximity`]): n-grams of up to
/// three words scored by normalized Levenshtein with the Soundex
/// discount, under the 0.18 threshold, pairs sovereign over terms on
/// any span. The ES+EN phonetic-key matcher this function used before
/// survives only in the ephemeral aid below.
/// The substitutions the latest [`correct`] run claimed (piece
/// M7c), for the history entry of that dictation. Every run replaces
/// the record whole — a run that claims nothing leaves it empty, so
/// a later dictation can never inherit an earlier one's pairs. The
/// ephemeral aid does not feed it: its terms are an ASR-time aid,
/// not history material.
static LAST_SUBSTITUTIONS: Mutex<Vec<Substitution>> = Mutex::new(Vec::new());

/// The substitutions claimed by the latest [`correct`] run.
pub fn last_substitutions() -> Vec<Substitution> {
    LAST_SUBSTITUTIONS
        .lock()
        .unwrap_or_else(|p| p.into_inner())
        .clone()
}

pub fn correct(text: &str, dict: &Dictionary) -> String {
    *LAST_SUBSTITUTIONS.lock().unwrap_or_else(|p| p.into_inner()) = Vec::new();
    if text.trim().is_empty() || dict.is_empty() {
        return text.to_string();
    }
    let (pairs, terms) = proximity_entries(dict);
    let (corrected, substitutions) =
        apply_entry_groups_with_substitutions(text, &[&pairs, &terms], PROXIMITY_THRESHOLD);
    *LAST_SUBSTITUTIONS.lock().unwrap_or_else(|p| p.into_inner()) = substitutions;
    corrected
}

pub fn correct_with_ephemeral(text: &str, dict: &Dictionary, ephemeral: &[String]) -> String {
    if text.trim().is_empty() || (dict.is_empty() && ephemeral.is_empty()) {
        return text.to_string();
    }
    let ephemeral_terms = build_ephemeral_terms(ephemeral);
    correct_with_ephemeral_terms(text, dict, &ephemeral_terms)
}

/// The ephemeral context aid: the persistent dictionary plus the
/// ephemeral terms extracted from the field around the cursor,
/// applied by the ES+EN phonetic matcher with its stricter ephemeral
/// guards. This is an ASR-time disambiguation aid, a separate stage
/// from the dictionary stage ([`correct`]) — the contract keeps the
/// two apart (§8 of AGENTS.md), so it keeps its own matcher; the
/// dictionary stage's mechanism is Handy's proximity stage.
pub fn correct_with_ephemeral_terms(text: &str, dict: &Dictionary, ephemeral: &[Term]) -> String {
    if text.trim().is_empty() || (dict.is_empty() && ephemeral.is_empty()) {
        return text.to_string();
    }

    let segments = tokenize(text);
    let mut word_indices = Vec::new();
    let mut words = Vec::new();
    for (idx, seg) in segments.iter().enumerate() {
        if let Segment::Word(w) = seg {
            word_indices.push(idx);
            words.push(w.to_lowercase());
        }
    }

    // Wrong sides of the replacement pairs, prebuilt once so the loop can run
    // the ordinary term matcher over them and map a hit back to its pair.
    let pair_terms: HashMap<usize, Vec<Term>> = dict
        .pairs
        .iter()
        .map(|(count, ps)| {
            (
                *count,
                ps.iter().map(|p| p.wrong.clone()).collect::<Vec<Term>>(),
            )
        })
        .collect();
    let max_window = dict
        .multi
        .keys()
        .copied()
        .max()
        .unwrap_or(0)
        .max(pair_terms.keys().copied().max().unwrap_or(0));
    let mut output: Vec<String> = segments
        .iter()
        .map(|s| match s {
            Segment::Word(t) | Segment::Sep(t) => t.clone(),
        })
        .collect();

    // True when the words at positions `i..i + window` are separated only by
    // whitespace, so a multi-word match may span them.
    let contiguous = |i: usize, window: usize| -> bool {
        (word_indices[i] + 1..word_indices[i + window - 1]).all(|idx| match &segments[idx] {
            Segment::Sep(sep) => sep.chars().all(char::is_whitespace),
            Segment::Word(_) => true,
        })
    };
    // Writes `replacement` over the whole span of `window` words starting at
    // word position `i`: the text lands in the first word's segment and the
    // remaining word segments and the whitespace between them are blanked,
    // because the right side of a pair may have a different word count.
    let replace_span = |output: &mut Vec<String>, i: usize, window: usize, replacement: &str| {
        output[word_indices[i]] = replacement.to_string();
        for j in 1..window {
            let seg_idx = word_indices[i + j];
            output[seg_idx] = String::new();
            for k in (word_indices[i + j - 1] + 1)..seg_idx {
                if let Segment::Sep(_) = &segments[k] {
                    output[k] = String::new();
                }
            }
        }
    };

    let mut i = 0;
    while i < words.len() {
        let mut matched = false;
        if max_window >= 2 {
            let upper = max_window.min(words.len() - i);
            for window in (2..=upper).rev() {
                if !contiguous(i, window) {
                    continue;
                }
                let joined = words[i..i + window].join(" ");
                // An explicit pair wins over a plain multi-word term.
                if let (Some(pairs), Some(wrong_terms)) =
                    (dict.pairs.get(&window), pair_terms.get(&window))
                    && let Some(pair) = best_pair(&joined, pairs, wrong_terms)
                {
                    let right = match &segments[word_indices[i]] {
                        Segment::Word(orig) => pair_replacement(&pair.right, orig),
                        Segment::Sep(_) => pair.right.clone(),
                    };
                    replace_span(&mut output, i, window, &right);
                    matched = true;
                    i += window;
                    break;
                }
                if let Some(candidates) = dict.multi.get(&window).filter(|c| !c.is_empty())
                    && let Some(term) = best_term(&joined, candidates)
                {
                    for (j, tw) in term.split_whitespace().enumerate() {
                        let seg_idx = word_indices[i + j];
                        if let Segment::Word(orig) = &segments[seg_idx] {
                            output[seg_idx] = apply_case(tw, orig);
                        }
                    }
                    matched = true;
                    i += window;
                    break;
                }
            }
        }
        if !matched && !dict.single.is_empty() {
            // A one-word term can also claim a window when the ASR
            // split the spoken term into pieces («charge b» heard for
            // ChargeBee): the window's words, squashed together, go
            // through the same matcher (Handy's custom-word matcher
            // joins transcript-side runs the same way). Pairs and
            // multi-word terms have already had their claim on every
            // window starting here, so pair sovereignty holds. Split
            // claims run smallest-window-first — the opposite order
            // from stored phrases — so the shortest rejoin that
            // matches is the split, and a longer window cannot pad
            // itself with a neighbouring real word.
            let split_upper = MAX_SPLIT_WINDOW.min(words.len() - i);
            for window in 2..=split_upper {
                if !contiguous(i, window) {
                    continue;
                }
                let joined = words[i..i + window].join(" ");
                let squashed: String = joined.chars().filter(|c| *c != ' ').collect();
                let Some(idx) = best_match(&squashed, &dict.single, false) else {
                    continue;
                };
                let term = &dict.single[idx];
                // A rejoined claim is only a split when the window's
                // first word is the term's own beginning — its
                // phonetic key a proper prefix of the term's key,
                // because the split cut the term and the first
                // fragment is its start — no later word already
                // reaches the same term on its own, and the last word
                // is not a whole extra word trailing past the term's
                // end. Without these, «a baca» squashes close to
                // «vaca» and «nemotrom a» close to «nemotron», and
                // the claim would eat the real word «a»; with them,
                // those fall through to the per-word path, which
                // corrects the loose mishearing and leaves every real
                // word standing.
                let first_key = phonetic_key(&words[i]);
                let squashed_key = phonetic_key(&squashed);
                let trailing_extra = squashed_key.len() > term.key.len()
                    && squashed_key.starts_with(&term.key)
                    && squashed_key[term.key.len()..] == phonetic_key(&words[i + window - 1]);
                let is_split = first_key.len() < term.key.len()
                    && term.key.starts_with(&first_key)
                    && !trailing_extra
                    && !words[i + 1..i + window]
                        .iter()
                        .any(|w| best_term(w, &dict.single).as_deref() == Some(term.text.as_str()));
                if is_split {
                    let replacement = match &segments[word_indices[i]] {
                        Segment::Word(orig) => apply_case(&term.text, orig),
                        Segment::Sep(_) => term.text.clone(),
                    };
                    replace_span(&mut output, i, window, &replacement);
                    matched = true;
                    i += window;
                    break;
                }
            }
        }
        if matched {
            continue;
        }

        let w = &words[i];
        // A single-word pair also wins over the plain term and the ephemeral
        // context terms, and its right side is emitted exactly as written
        // (modulo the sentence-initial capital — see `pair_replacement`).
        if let (Some(pairs), Some(wrong_terms)) = (dict.pairs.get(&1), pair_terms.get(&1))
            && let Some(pair) = best_pair(w, pairs, wrong_terms)
        {
            let right = match &segments[word_indices[i]] {
                Segment::Word(orig) => pair_replacement(&pair.right, orig),
                Segment::Sep(_) => pair.right.clone(),
            };
            replace_span(&mut output, i, 1, &right);
            i += 1;
            continue;
        }
        let matched_term = best_term(w, &dict.single).or_else(|| {
            (!ephemeral.is_empty())
                .then(|| best_term_ephemeral(w, ephemeral))
                .flatten()
        });
        if let Some(term) = matched_term {
            let seg_idx = word_indices[i];
            if let Segment::Word(orig) = &segments[seg_idx] {
                output[seg_idx] = apply_case(&term, orig);
            }
        }
        i += 1;
    }

    output.concat()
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
        // Under Handy's mechanism the old ES key's b/v equivalence is
        // gone: Soundex keeps the first letter raw, so "baca" (B200)
        // never sounds like "vaca" (V200), and its raw score (1/4 =
        // 0.25) is above the 0.18 threshold. The word stands as heard.
        // This is a known, measured cost of the literal port — see the
        // M6 calibration notes.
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
    fn test_apply_case() {
        assert_eq!(apply_case("madrid", "MADRID"), "MADRID");
        assert_eq!(apply_case("Madrid", "Mad"), "Madrid");
        assert_eq!(apply_case("madrid", "123"), "madrid");
    }

    #[test]
    fn multi_word_term_does_not_span_punctuation() {
        let d = parse_dict("New York");
        assert_eq!(
            correct("I saw new. york today", &d),
            "I saw new. york today"
        );
        assert_eq!(
            correct("I saw new, york today", &d),
            "I saw new, york today"
        );
    }

    #[test]
    fn multibyte_utf8_pruning_uses_char_count() {
        let d = parse_dict("Мир\nМосква");
        assert_eq!(best_term("мир", &d.single), Some("Мир".to_string()));

        assert_eq!(best_term("мис", &d.single), Some("Мир".to_string()));

        assert_eq!(best_term("абв", &d.single), None);

        let d_cjk = parse_dict("東京京都");
        assert_eq!(
            best_term("東京阪府", &d_cjk.single),
            None,
            "4-char CJK word must use max_dist=1 (not 2 from UTF-8 byte length)"
        );
    }

    #[test]
    fn ephemeral_terms_correct_phonetic_and_case_matches() {
        let persistent = Dictionary::default();
        let ephemeral = vec![
            "Nemotron".to_string(),
            "JNI".to_string(),
            "GGUF".to_string(),
            "Álvaro".to_string(),
            "Málaga".to_string(),
            "Q5_K_M".to_string(),
        ];

        assert_eq!(
            correct_with_ephemeral(
                "probando nemotrón con jni y gguf para albaro en malaga usando q5_k_m",
                &persistent,
                &ephemeral
            ),
            "probando Nemotron con JNI y GGUF para Álvaro en Málaga usando Q5_K_M"
        );
    }

    #[test]
    fn pair_exact_match_outputs_right_side() {
        let d = parse_dict("madriz => Madrid");
        assert_eq!(correct("I live in madriz", &d), "I live in Madrid");
    }

    #[test]
    fn pair_phonetic_match_outputs_right_side() {
        let d = parse_dict("madris => Madrid");
        assert_eq!(correct("I live in madriz", &d), "I live in Madrid");
    }

    #[test]
    fn pair_right_side_follows_the_spans_case_pattern() {
        // Handy's preserve_case_pattern, which the port adopts whole:
        // an all-caps span uppercases the replacement (the old stage
        // deliberately kept a pair's right side verbatim here; that
        // exception was Aura's, not Handy's, and the literal port
        // retires it).
        let d = parse_dict("madriz => Madrid");
        assert_eq!(correct("MADRIZ is great", &d), "MADRID is great");
        assert_eq!(correct("Madriz is great", &d), "Madrid is great");
        assert_eq!(correct("madriz is great", &d), "Madrid is great");
    }

    #[test]
    fn pair_wins_over_plain_term() {
        let d = parse_dict("madrid\nmadriz => Madrid");
        assert_eq!(correct("visiting madriz", &d), "visiting Madrid");
    }

    #[test]
    fn pair_multiword_wrong_side_with_longer_right_side() {
        let d = parse_dict("nueva york => New York City");
        assert_eq!(
            correct("vivo en nueva york hoy", &d),
            "vivo en New York City hoy"
        );
    }

    #[test]
    fn pair_multiword_wrong_side_with_shorter_right_side() {
        let d = parse_dict("New York City => NYC");
        assert_eq!(correct("I love new york city", &d), "I love NYC");
    }

    #[test]
    fn pair_does_not_span_punctuation() {
        let d = parse_dict("nueva york => Nueva York");
        assert_eq!(correct("vi nueva. york ayer", &d), "vi nueva. york ayer");
    }

    #[test]
    fn invalid_pair_lines_are_ignored() {
        let d = parse_dict("=> Madrid\nfoo =>\n=>");
        assert!(d.is_empty());
        assert_eq!(correct("foo madrid", &d), "foo madrid");
    }

    #[test]
    fn comment_line_with_arrow_is_not_a_pair() {
        let d = parse_dict("# madriz => Madrid");
        assert!(d.is_empty());
    }

    #[test]
    fn pair_only_dictionary_is_not_empty() {
        let d = parse_dict("madriz => Madrid");
        assert!(!d.is_empty());
        assert_eq!(d.len(), 1);
    }

    #[test]
    fn persistent_custom_words_always_override_ephemeral_terms() {
        let persistent = dict_single(&["MyCustomNemotron", "Madrid"]);
        let ephemeral = vec!["mycustomnemotron".to_string(), "Madriz".to_string()];

        assert_eq!(
            correct_with_ephemeral("usando mycustomnemotron en madriz", &persistent, &ephemeral),
            "usando MyCustomNemotron en Madrid"
        );
    }

    // ---- The proximity stage on post-cleanup shapes ----
    //
    // The dictionary stage now runs inside the engine, immediately
    // after the deterministic cleanup and before any refinement
    // (piece M6 — Handy's mechanism at Handy's position). These tests
    // pin the stage's behaviour on the shapes it actually sees there:
    // sentence capitalisation and punctuation as the cleanup left
    // them, digits and command output already resolved. The battery
    // predates the move — it pinned the same shapes at the stage's
    // old final position; the expectations that belonged to the old
    // mechanism rather than to the shapes are re-expressed in place
    // and say so.

    #[test]
    fn proximity_stage_phrase_pair_fixes_a_split_word_error() {
        // The spoken word is one («alma»); the ASR split it into two
        // («mi arma»). A phrase pair repairs it on the final text.
        let d = parse_dict("mi arma => mi alma");
        assert_eq!(
            correct("te lo digo desde mi arma, de verdad", &d),
            "te lo digo desde mi alma, de verdad"
        );
    }

    #[test]
    fn proximity_stage_phrase_pair_matches_a_hearing_variant() {
        // Same pair, the wrong side heard with a silent-h slip: the
        // squashed candidate "miharma" is one edit from the pair's key
        // "miarma" (1/7 ≈ 0.143 < 0.18), so the phrase still matches.
        let d = parse_dict("mi arma => mi alma");
        assert_eq!(correct("me salió del mi harma", &d), "me salió del mi alma");
    }

    #[test]
    fn proximity_stage_matches_post_cleanup_capitalisation_and_punctuation() {
        // Sentence-initial capital on the wrong side still matches (the
        // match key folds case); the replacement keeps that capital
        // (see the case-pattern tests below), and the closing
        // punctuation is untouched.
        let d = parse_dict("mi arma => mi alma");
        assert_eq!(correct("Mi arma es mía.", &d), "Mi alma es mía.");
        assert_eq!(
            correct("¿De verdad? ¡Desde mi arma!", &d),
            "¿De verdad? ¡Desde mi alma!"
        );
    }

    // -- Handy's own guards, now the stage's own (the stage IS the
    // port of Handy's matcher; these pin its guard behaviour through
    // the dictionary's entry model).

    #[test]
    fn proximity_stage_pair_preserves_the_sentence_initial_capital() {
        // Critical at this stage: the cleanup has already capitalised
        // the sentence, so a replacement must preserve the case
        // pattern of what it replaces — sentence-initial capital
        // stays capital, mid-sentence stays as written.
        let d = parse_dict("nueva york => new york");
        assert_eq!(correct("Nueva york es grande", &d), "New york es grande");
        assert_eq!(correct("visito nueva york", &d), "visito new york");
    }

    #[test]
    fn proximity_stage_term_preserves_the_sentence_initial_capital() {
        // Same guarantee for a plain term stored lowercase: the
        // phonetic hit at sentence start is capitalised, mid-sentence
        // the stored form is used.
        let d = parse_dict("nemotron");
        assert_eq!(correct("Nemotrom va bien", &d), "Nemotron va bien");
        assert_eq!(
            correct("uso nemotrom a diario", &d),
            "uso nemotron a diario"
        );
    }

    #[test]
    fn proximity_stage_pair_never_crosses_punctuation() {
        // N-gram matching never crosses a punctuation boundary: the
        // separator between the words is not pure whitespace, so the
        // phrase window does not form.
        let d = parse_dict("mi arma => mi alma");
        assert_eq!(correct("vi mi, arma ayer", &d), "vi mi, arma ayer");
        assert_eq!(correct("vi mi. Arma ayer", &d), "vi mi. Arma ayer");
    }

    #[test]
    fn proximity_stage_overlong_candidate_is_not_matched() {
        // Candidate length cap (Handy: 50 chars): a 52-char token with
        // a single typo is NOT rewritten to the stored 52-char term…
        let term = "ab".repeat(26);
        let typo = format!("{}ac", "ab".repeat(25));
        let d = parse_dict(&term);
        assert_eq!(
            correct(&format!("uso {typo} hoy"), &d),
            format!("uso {typo} hoy")
        );
        // …while the same shape just under the cap still matches.
        let term = "ab".repeat(24);
        let typo = format!("{}ac", "ab".repeat(23));
        let d = parse_dict(&term);
        assert_eq!(
            correct(&format!("uso {typo} hoy"), &d),
            format!("uso {term} hoy")
        );
    }

    #[test]
    fn proximity_stage_length_guard_is_handy_pruning() {
        // Handy's length pruning: a candidate whose length differs
        // from an entry's key by more than 25% (minimum allowance 2)
        // is never scored against it. Pinned: a much longer real word
        // is never swallowed by a short entry.
        let d = parse_dict("openai\ncasa");
        assert_eq!(
            correct("uso openaigpt a diario", &d),
            "uso openaigpt a diario"
        );
        assert_eq!(
            correct("el casamiento fue ayer", &d),
            "el casamiento fue ayer"
        );
    }

    #[test]
    fn proximity_stage_stored_phrase_wins_over_its_tail_word() {
        // Selection is by best score (Handy's rule): the stored
        // phrase's two-word candidate scores 0, which no competing
        // single-word entry on its tail word can beat, so the phrase
        // is never shadowed by its own parts.
        let d = parse_dict("New York\nYork");
        assert_eq!(correct("i love new york", &d), "i love New York");
    }

    #[test]
    fn pairs_land_accented_and_enye_right_sides() {
        // What the ASCII limit governs is the key source: these pairs'
        // wrong sides are written unaccented, so their keys are ASCII
        // and they match — and the right side then lands exactly as
        // written, accents and ñ included. (An entry whose key source
        // itself carries the accent is outside the stage: see the
        // hybrid exclusion tests below.)
        let d = parse_dict("mi camara => mi cámara\nel ninio => el niño");
        assert_eq!(
            correct("uso mi camara a diario", &d),
            "uso mi cámara a diario"
        );
        assert_eq!(correct("el ninio juega fuera", &d), "el niño juega fuera");
    }

    #[test]
    fn proximity_stage_leaves_digits_and_resolved_commands_untouched() {
        // By the time this stage runs, the cleanup has already turned
        // number words into digits and spoken commands into punctuation:
        // neither may be mangled here.
        let d = parse_dict("madriz => Madrid");
        assert_eq!(
            correct("Vivo en madriz desde 1982, a las 3.5 en punto.", &d),
            "Vivo en Madrid desde 1982, a las 3.5 en punto."
        );
        assert_eq!(
            correct("Hola, ¿qué tal? Vivo en madriz.", &d),
            "Hola, ¿qué tal? Vivo en Madrid."
        );
    }

    #[test]
    fn proximity_stage_pair_applies_to_a_rewritten_sentence_shape() {
        // The stage corrects the error wherever it sits in the
        // sentence — including the rewritten-around shape a refinement
        // produces. (At the stage's old final position this was the
        // sovereignty guarantee; at the new pre-refinement position
        // what protects a correction from the LLM is the refinement's
        // no-lexical-substitution rule, and this test now pins only
        // the stage's own indifference to sentence shape.)
        let d = parse_dict("mi arma => mi alma");
        assert_eq!(
            correct("En resumen, te lo digo desde mi arma.", &d),
            "En resumen, te lo digo desde mi alma."
        );
    }

    #[test]
    fn proximity_stage_is_a_noop_on_already_correct_text() {
        let d = parse_dict("mi arma => mi alma\nmadriz => Madrid");
        let s = "Te lo digo desde mi alma: vivo en Madrid desde 1982.";
        assert_eq!(correct(s, &d), s);
    }

    #[test]
    fn proximity_stage_pairs_do_not_chain_within_one_application() {
        // A pair whose right side is another pair's wrong side applies
        // once per application: the scan continues past the replacement,
        // so the replacement text is never rescanned in the same pass.
        // (The stage runs exactly once per dictation, inside the
        // engine.) The comma in the third case keeps the two pairs on
        // their own words — without it, Handy's n-gram scoring absorbs
        // the conjunction into the second pair's match (pinned
        // separately in short_function_words_next_to_an_entry).
        let d = parse_dict("casa => hogar\nhogar => vivienda");
        assert_eq!(correct("la casa", &d), "la hogar");
        assert_eq!(correct("el hogar", &d), "el vivienda");
        assert_eq!(correct("casa, hogar", &d), "hogar, vivienda");
    }

    #[test]
    fn short_function_words_next_to_an_entry_can_be_absorbed() {
        // Handy's mechanism, verified against its own code run
        // verbatim: at «y», the squashed candidate "yhogar" is one
        // edit from the pair's key "hogar" (1/6 ≈ 0.167 < 0.18), so
        // the conjunction is absorbed into the match and the second
        // pair fires on the combined span. The old phonetic stage
        // could never do this (it matched whole stored windows); the
        // literal port does, and the M6 calibration reports it as the
        // port's sharpest measured cost for Spanish dictation.
        let d = parse_dict("casa => hogar\nhogar => vivienda");
        assert_eq!(correct("casa y hogar", &d), "hogar vivienda");
    }

    #[test]
    fn proximity_stage_application_is_idempotent() {
        let d = parse_dict("mi arma => mi alma\nmadriz => Madrid\nMadrid");
        for s in [
            "te lo digo desde mi arma",
            "Vivo en madriz desde 1982.",
            "Mi arma es mía, y madriz también.",
            "sin errores en absoluto",
        ] {
            let once = correct(s, &d);
            assert_eq!(correct(&once, &d), once, "not idempotent for {s:?}");
        }
    }

    // ---- The maintainer's canonical case ----
    //
    // He says «picapollas»; the ASR writes «pica polla sí»; he adds
    // «picapollas» to the dictionary and the proximity stage must fix
    // it from the next dictation on. What the literal mechanism does
    // with it is pinned exactly — both halves of it.

    #[test]
    fn canonical_picapollas_three_word_ngram_when_the_tail_is_unaccented() {
        // With the tail heard unaccented, the three-word n-gram forms:
        // "picapollasi" is one edit from the key "picapollas" and the
        // two share a Soundex code (P214), so the discounted score
        // lands far under the threshold and the whole span is the term.
        let d = parse_dict("picapollas");
        assert_eq!(
            correct("dijo pica polla si ayer", &d),
            "dijo picapollas ayer"
        );
        assert_eq!(correct("pica polla si", &d), "picapollas");
    }

    #[test]
    fn canonical_picapollas_accented_tail_blocks_the_three_word_ngram() {
        // With the tail heard as «sí», the three-word candidate
        // "picapollasí" is not an ASCII key, so Handy's matcher never
        // scores it — the n-gram cannot form. The two-word n-gram
        // still recovers the term ("picapolla" is one edit from the
        // key, Soundex-equal) and the stray «sí» stands. This is the
        // literal mechanism's real behaviour on the maintainer's own
        // example, pinned rather than smoothed over: the calibration
        // reports it as the port's first measured cost.
        let d = parse_dict("picapollas");
        assert_eq!(
            correct("dijo pica polla sí ayer", &d),
            "dijo picapollas sí ayer"
        );
        assert_eq!(correct("pica polla sí", &d), "picapollas sí");
    }

    #[test]
    fn accented_candidate_is_outside_the_fuzzy_stage() {
        // The ASCII limit binds the candidate side too: a heard word
        // carrying an accent is never scored, even against the
        // unaccented term it came from.
        let d = parse_dict("camara");
        assert_eq!(correct("la cámara está lista", &d), "la cámara está lista");
        assert_eq!(correct("la camara está lista", &d), "la camara está lista");
    }

    // ---- The hybrid: a terms list alongside the pairs ----
    //
    // The dictionary's second source (`dictionary_terms`, parsed by
    // `parse_terms` and merged over the pairs by the engine) holds
    // correct spellings with no wrong side. Its job is the FIRST
    // mishearing of a known term — before the user has corrected it
    // anywhere, so no pair can exist yet. These tests build the
    // dictionary exactly as the engine does: `parse_dict` for the
    // pairs file, `parse_terms` for the terms file, `merge` to combine.

    fn hybrid_dict(pairs_raw: &str, terms_raw: &str) -> Dictionary {
        let mut d = parse_dict(pairs_raw);
        d.merge(parse_terms(terms_raw));
        d
    }

    #[test]
    fn hybrid_parse_terms_skips_pairs_comments_and_blanks() {
        let d = parse_terms("Nemotron\n# a note\n\nmadriz => Madrid\n  Málaga  \nNew York");
        assert_eq!(d.len(), 3);
        assert!(d.pairs.is_empty());
        assert_eq!(d.single.len(), 2);
        assert_eq!(d.multi.get(&2).map(|v| v.len()), Some(1));
    }

    #[test]
    fn hybrid_merge_combines_both_sources() {
        let d = hybrid_dict("madriz => Madrid", "Nemotron");
        assert!(!d.is_empty());
        assert_eq!(d.len(), 2);
        // A terms-only dictionary is a working dictionary.
        let terms_only = hybrid_dict("", "Nemotron");
        assert!(!terms_only.is_empty());
        assert_eq!(correct("uso nemotrom", &terms_only), "uso Nemotron");
    }

    #[test]
    fn hybrid_first_time_mishearing_is_corrected_to_the_listed_spelling() {
        // No pair mentions Nemotron anywhere: the term alone catches
        // the mishearing the first time it happens.
        let d = hybrid_dict("madriz => Madrid", "Nemotron");
        assert_eq!(
            correct("uso nemotrom a diario", &d),
            "uso Nemotron a diario"
        );
        assert_eq!(correct("probando nemotron", &d), "probando Nemotron");
    }

    #[test]
    fn hybrid_accented_multiword_term_is_outside_the_fuzzy_stage() {
        // A term whose own spelling carries an accent builds no fuzzy
        // key (Handy's matcher is ASCII-only on the key side), so it
        // is inert in this stage: the unaccented hearing stands. This
        // is the exclusion the maintainer accepted with the literal
        // port; the calibration counts how much of a real dictionary
        // it covers. (The old ES phonetic stage matched this case.)
        let d = hybrid_dict("", "Miguel Ángel");
        assert_eq!(correct("habla miguel angel", &d), "habla miguel angel");
    }

    #[test]
    fn hybrid_one_word_term_matches_from_split_words() {
        // The spoken term is one word; the ASR split it in two. The
        // rejoined window still reaches the listed spelling (Handy's
        // «Charge B» → ChargeBee case).
        let d = hybrid_dict("", "ChargeBee");
        assert_eq!(correct("uso charge b hoy", &d), "uso ChargeBee hoy");
        assert_eq!(
            correct("uso charge bee a diario", &d),
            "uso ChargeBee a diario"
        );
    }

    #[test]
    fn hybrid_split_match_never_crosses_punctuation() {
        // The rejoined window obeys the same punctuation boundary as
        // every other multi-word match: split by a full stop, the two
        // fragments are never rejoined (and neither fragment reaches
        // the term on its own, so the text stands as dictated).
        let d = hybrid_dict("", "WhatsApp");
        assert_eq!(correct("vi whats. app ayer", &d), "vi whats. app ayer");
        assert_eq!(correct("vi whats app ayer", &d), "vi WhatsApp ayer");
    }

    #[test]
    fn hybrid_split_match_never_eats_a_real_word() {
        // The rejoined claim must not swallow real words that merely
        // sit next to a mishearing: "nemotrom a" never becomes
        // "nemotron" by eating the article — the per-word path
        // corrects the loose word and its neighbours stand. ("baca"
        // also stands: not a split at all, and no longer a match for
        // "vaca" — see initial_letter_mismatch_is_not_a_phonetic_match.)
        let d = hybrid_dict("", "vaca\nnemotron");
        assert_eq!(correct("I saw a baca", &d), "I saw a baca");
        assert_eq!(
            correct("uso nemotrom a diario", &d),
            "uso nemotron a diario"
        );
    }

    #[test]
    fn hybrid_pair_beats_term_on_the_same_span() {
        // Pairs are sovereign: where a pair and a term could both claim
        // a span, the pair's right side is what lands.
        let d = hybrid_dict("nueva york => NYC", "Nueva York");
        assert_eq!(correct("vivo en nueva york", &d), "vivo en NYC");
        let d = hybrid_dict("madriz => Madrid", "Madriz");
        assert_eq!(correct("visito madriz", &d), "visito Madrid");
        // …including against the split-window claim of a one-word term.
        let d = hybrid_dict("charge b => ChargeBee Pro", "ChargeBee");
        assert_eq!(correct("uso charge b", &d), "uso ChargeBee Pro");
    }

    #[test]
    fn hybrid_already_correct_term_is_a_noop() {
        let d = hybrid_dict("", "Nemotron\nMálaga");
        let s = "Uso Nemotron en Málaga a diario.";
        assert_eq!(correct(s, &d), s);
    }

    #[test]
    fn hybrid_term_preserves_the_sentence_initial_capital() {
        // Same guarantee as for pairs: the term stored lowercase must
        // not undo the cleanup's sentence capital.
        let d = hybrid_dict("", "nemotron");
        assert_eq!(correct("Nemotrom va bien", &d), "Nemotron va bien");
        assert_eq!(
            correct("uso nemotrom a diario", &d),
            "uso nemotron a diario"
        );
    }

    #[test]
    fn hybrid_accented_terms_are_outside_the_fuzzy_stage() {
        // The single-word form of the exclusion pinned above: a term
        // written with an accent or an ñ builds no fuzzy key, so the
        // stage never touches its hearings — in either direction. The
        // remedy the dictionary offers today is a pair whose wrong
        // side is written unaccented (see
        // pairs_land_accented_and_enye_right_sides).
        let d = hybrid_dict("", "Málaga\nel niño");
        assert_eq!(correct("vivo en malaga", &d), "vivo en malaga");
        assert_eq!(correct("el ninio juega fuera", &d), "el ninio juega fuera");
    }

    #[test]
    fn hybrid_unrelated_word_is_not_swallowed_by_a_term() {
        // Handy's length pruning guards the terms path exactly as it
        // guards pairs: a longer real word that merely starts like a
        // term is left alone.
        let d = hybrid_dict("", "openai\ncasa");
        assert_eq!(
            correct("uso openaigpt a diario", &d),
            "uso openaigpt a diario"
        );
        assert_eq!(
            correct("el casamiento fue ayer", &d),
            "el casamiento fue ayer"
        );
    }
}
