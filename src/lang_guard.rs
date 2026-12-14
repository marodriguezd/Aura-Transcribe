//! Deterministic script guard for ASR runs.
//!
//! In the batch path (`Engine::transcribe_with_task`) every piece is an
//! independent cold run of the model, and a streaming session
//! (`Engine::run_stream`) is one run of the same kind. With the model
//! language on Auto, a native-detect model decides the language per
//! run, and a short or ambiguous piece can flip to a wrong language —
//! the observed case is Spanish audio coming back in Greek letters.
//! This module classifies the dominant script of a finished piece or
//! session final and decides, deterministically, whether it should be
//! re-run once with the expected language forced. It is deliberately
//! script-level only: telling Spanish from French is not its job, and
//! when the evidence is weak it stays silent.

/// Minimum number of letters a piece must contain before its dominant
/// script is trusted at all.
const MIN_SCRIPT_LETTERS: usize = 10;

/// A writing system the guard can recognise, by Unicode range.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Script {
    Latin = 0,
    Greek = 1,
    Cyrillic = 2,
    Arabic = 3,
    Hebrew = 4,
    Armenian = 5,
    Georgian = 6,
    Devanagari = 7,
    Cjk = 8,
    Hiragana = 9,
    Katakana = 10,
    Hangul = 11,
    Thai = 12,
}

const SCRIPT_COUNT: usize = 13;

/// Every script, in discriminant order — index `script as usize`.
const ALL_SCRIPTS: [Script; SCRIPT_COUNT] = [
    Script::Latin,
    Script::Greek,
    Script::Cyrillic,
    Script::Arabic,
    Script::Hebrew,
    Script::Armenian,
    Script::Georgian,
    Script::Devanagari,
    Script::Cjk,
    Script::Hiragana,
    Script::Katakana,
    Script::Hangul,
    Script::Thai,
];

fn script_of(ch: char) -> Option<Script> {
    Some(match ch as u32 {
        0x0041..=0x005A | 0x0061..=0x007A | 0x00C0..=0x024F | 0x1E00..=0x1EFF => Script::Latin,
        0x0370..=0x03FF | 0x1F00..=0x1FFF => Script::Greek,
        0x0400..=0x052F => Script::Cyrillic,
        0x0590..=0x05FF => Script::Hebrew,
        0x0600..=0x06FF | 0x0750..=0x077F | 0x08A0..=0x08FF | 0xFB50..=0xFDFF | 0xFE70..=0xFEFF => {
            Script::Arabic
        }
        0x0530..=0x058F => Script::Armenian,
        0x10A0..=0x10FF | 0x2D00..=0x2D2F => Script::Georgian,
        0x0900..=0x097F => Script::Devanagari,
        0x0E00..=0x0E7F => Script::Thai,
        0x3040..=0x309F => Script::Hiragana,
        0x30A0..=0x30FF | 0x31F0..=0x31FF => Script::Katakana,
        0x3400..=0x4DBF | 0x4E00..=0x9FFF => Script::Cjk,
        0x1100..=0x11FF | 0xAC00..=0xD7AF => Script::Hangul,
        _ => return None,
    })
}

/// The dominant script of `text`, counting letters only. Returns `None`
/// when there are too few letters to judge or no single script covers at
/// least 60% of them — insufficient evidence, the guard stays silent.
pub fn dominant_script(text: &str) -> Option<Script> {
    let mut counts = [0usize; SCRIPT_COUNT];
    let mut total = 0usize;
    for ch in text.chars() {
        if !ch.is_alphabetic() {
            continue;
        }
        total += 1;
        if let Some(script) = script_of(ch) {
            counts[script as usize] += 1;
        }
    }
    if total < MIN_SCRIPT_LETTERS {
        return None;
    }
    let mut best: Option<Script> = None;
    let mut best_count = 0usize;
    for (index, &count) in counts.iter().enumerate() {
        if count > best_count {
            best_count = count;
            best = Some(ALL_SCRIPTS[index]);
        }
    }
    // A clear dominance means at least 60% of all letters.
    if best_count * 5 >= total * 3 {
        best
    } else {
        None
    }
}

/// A set of scripts that count as compatible with one expectation.
/// Japanese legitimately mixes kanji and both kana syllabaries, so its
/// family accepts all three; `Han` (Chinese) accepts CJK ideographs only.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum ScriptFamily {
    Latin,
    Greek,
    Cyrillic,
    Arabic,
    Hebrew,
    Armenian,
    Georgian,
    Devanagari,
    Han,
    Japanese,
    Hangul,
    Thai,
}

impl ScriptFamily {
    fn scripts(self) -> &'static [Script] {
        match self {
            ScriptFamily::Latin => &[Script::Latin],
            ScriptFamily::Greek => &[Script::Greek],
            ScriptFamily::Cyrillic => &[Script::Cyrillic],
            ScriptFamily::Arabic => &[Script::Arabic],
            ScriptFamily::Hebrew => &[Script::Hebrew],
            ScriptFamily::Armenian => &[Script::Armenian],
            ScriptFamily::Georgian => &[Script::Georgian],
            ScriptFamily::Devanagari => &[Script::Devanagari],
            ScriptFamily::Han => &[Script::Cjk],
            ScriptFamily::Japanese => &[Script::Cjk, Script::Hiragana, Script::Katakana],
            ScriptFamily::Hangul => &[Script::Hangul],
            ScriptFamily::Thai => &[Script::Thai],
        }
    }

    pub fn contains(self, script: Script) -> bool {
        self.scripts().contains(&script)
    }

    /// Two families match when one's script set covers the other's —
    /// `Han` matches `Japanese` because ideographs are common to both.
    pub fn matches(self, other: ScriptFamily) -> bool {
        let (a, b) = (self.scripts(), other.scripts());
        a.iter().all(|s| b.contains(s)) || b.iter().all(|s| a.contains(s))
    }
}

/// The script family a language tag implies, from its primary subtag.
/// `None` for languages the table does not cover — the guard cannot
/// judge those and stays silent.
pub fn family_for_language(tag: &str) -> Option<ScriptFamily> {
    let primary = tag
        .split(['-', '_'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    Some(match primary.as_str() {
        "es" | "en" | "fr" | "de" | "it" | "pt" | "nl" | "ca" | "gl" | "eu" | "sv" | "da"
        | "nb" | "nn" | "no" | "fi" | "is" | "pl" | "cs" | "sk" | "sl" | "hr" | "ro" | "hu"
        | "tr" | "vi" | "id" | "ms" | "fil" | "sw" | "cy" | "ga" | "sq" | "et" | "lv" | "lt"
        | "mt" | "af" | "la" => ScriptFamily::Latin,
        "el" => ScriptFamily::Greek,
        "ru" | "uk" | "bg" | "sr" | "mk" | "be" | "kk" | "ky" | "tg" | "mn" => {
            ScriptFamily::Cyrillic
        }
        "ar" | "fa" | "ur" | "ps" | "sd" => ScriptFamily::Arabic,
        "he" | "yi" => ScriptFamily::Hebrew,
        "hy" => ScriptFamily::Armenian,
        "ka" => ScriptFamily::Georgian,
        "hi" | "mr" | "ne" | "sa" => ScriptFamily::Devanagari,
        "zh" | "yue" => ScriptFamily::Han,
        "ja" => ScriptFamily::Japanese,
        "ko" => ScriptFamily::Hangul,
        "th" => ScriptFamily::Thai,
        _ => return None,
    })
}

/// The family a single observed script establishes on its own. Only the
/// unambiguous mappings are used: kana establish Japanese, ideographs
/// establish Han (Japanese kanji pieces still fit, via `matches`).
pub fn family_of_script(script: Script) -> ScriptFamily {
    match script {
        Script::Latin => ScriptFamily::Latin,
        Script::Greek => ScriptFamily::Greek,
        Script::Cyrillic => ScriptFamily::Cyrillic,
        Script::Arabic => ScriptFamily::Arabic,
        Script::Hebrew => ScriptFamily::Hebrew,
        Script::Armenian => ScriptFamily::Armenian,
        Script::Georgian => ScriptFamily::Georgian,
        Script::Devanagari => ScriptFamily::Devanagari,
        Script::Cjk => ScriptFamily::Han,
        Script::Hiragana | Script::Katakana => ScriptFamily::Japanese,
        Script::Hangul => ScriptFamily::Hangul,
        Script::Thai => ScriptFamily::Thai,
    }
}

/// What the guard decides for one finished piece.
#[derive(Clone, PartialEq, Eq, Debug)]
pub enum GuardAction {
    /// Keep the piece as it came out.
    NoRetry,
    /// Re-run the piece once with this language tag forced.
    RetryWith(String),
}

/// The pure guard decision: retry only when the observed script is
/// confidently incompatible with the expected family AND a concrete
/// language tag is known to force. Anything else is kept as-is.
pub fn guard_decision(
    observed: Option<Script>,
    expected: Option<ScriptFamily>,
    force_tag: Option<&str>,
) -> GuardAction {
    let (Some(script), Some(family)) = (observed, expected) else {
        return GuardAction::NoRetry;
    };
    if family.contains(script) {
        return GuardAction::NoRetry;
    }
    match force_tag {
        Some(tag) => GuardAction::RetryWith(tag.to_string()),
        None => GuardAction::NoRetry,
    }
}

/// Per-call guard state for one `transcribe_with_task` invocation or
/// one streaming session: the expected family plus the tags a retry
/// could force. The expectation resolves from a fixed tag (the pinned
/// model language, or the subtitle source language) when one is set,
/// falls back to the device language as the prior, and otherwise is
/// established by the first piece that yields a confident script.
pub struct LangGuard {
    expected: Option<ScriptFamily>,
    fixed_tag: Option<String>,
    device_tag: Option<String>,
}

impl LangGuard {
    pub fn new(fixed_tag: Option<String>, device_tag: Option<String>) -> LangGuard {
        let expected = fixed_tag
            .as_deref()
            .and_then(family_for_language)
            .or_else(|| device_tag.as_deref().and_then(family_for_language));
        LangGuard {
            expected,
            fixed_tag,
            device_tag,
        }
    }

    /// A guard with nothing to judge and nothing to force: every check
    /// is `NoRetry`. Used where the output language is by design not
    /// the source language (translate runs).
    pub fn inactive() -> LangGuard {
        LangGuard::new(None, None)
    }

    /// The concrete tag a retry would force right now, if any: the
    /// fixed tag when one is set, otherwise the device language when
    /// its family matches the current expectation.
    fn force_tag(&self) -> Option<&str> {
        if let Some(tag) = &self.fixed_tag {
            return Some(tag);
        }
        let device = self.device_tag.as_deref()?;
        let device_family = family_for_language(device)?;
        let expected = self.expected?;
        if device_family.matches(expected) {
            Some(device)
        } else {
            None
        }
    }

    /// Decide what to do with a finished piece's text.
    pub fn check(&self, text: &str) -> GuardAction {
        guard_decision(dominant_script(text), self.expected, self.force_tag())
    }

    /// Record a piece's accepted text, establishing the expected
    /// family from it when none is known yet.
    pub fn observe(&mut self, text: &str) {
        if self.expected.is_none() {
            if let Some(script) = dominant_script(text) {
                self.expected = Some(family_of_script(script));
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const SPANISH: &str =
        "Esto es una prueba de transcripción en español con varias palabras claras";
    const GREEK: &str = "Αυτό είναι ένα κείμενο μεταγραφής στα ελληνικά με αρκετές λέξεις";
    const RUSSIAN: &str = "Это тестовая транскрипция на русском языке с несколькими словами";
    const JAPANESE: &str = "これはテストです。漢字も含まれています、ひらがなとカタカナも";

    // -- dominant_script -------------------------------------------------

    #[test]
    fn classifies_spanish_as_latin() {
        assert_eq!(dominant_script(SPANISH), Some(Script::Latin));
    }

    #[test]
    fn classifies_greek_as_greek() {
        assert_eq!(dominant_script(GREEK), Some(Script::Greek));
    }

    #[test]
    fn classifies_russian_as_cyrillic() {
        assert_eq!(dominant_script(RUSSIAN), Some(Script::Cyrillic));
    }

    #[test]
    fn classifies_japanese_mix_as_a_japanese_script() {
        let script = dominant_script(JAPANESE).expect("japanese text has a dominant script");
        assert!(matches!(
            script,
            Script::Cjk | Script::Hiragana | Script::Katakana
        ));
        assert!(ScriptFamily::Japanese.contains(script));
    }

    #[test]
    fn digits_and_punctuation_only_give_no_script() {
        assert_eq!(dominant_script("1234 56.78 — ¡¿?!… 100%"), None);
    }

    #[test]
    fn short_text_gives_no_script() {
        assert_eq!(dominant_script("Hola"), None);
        assert_eq!(dominant_script("Sí, vale"), None);
    }

    #[test]
    fn latin_with_digits_stays_latin() {
        assert_eq!(
            dominant_script("Tengo 1982 razones y 25 motivos más para seguir hablando"),
            Some(Script::Latin)
        );
    }

    #[test]
    fn no_clear_dominance_gives_no_script() {
        // Six Latin and six Greek letters: neither reaches 60%.
        assert_eq!(dominant_script("abcdef αβγδεζ"), None);
    }

    // -- family_for_language ---------------------------------------------

    #[test]
    fn maps_language_tags_to_families() {
        assert_eq!(family_for_language("es"), Some(ScriptFamily::Latin));
        assert_eq!(family_for_language("es-ES"), Some(ScriptFamily::Latin));
        assert_eq!(family_for_language("en_US"), Some(ScriptFamily::Latin));
        assert_eq!(family_for_language("el"), Some(ScriptFamily::Greek));
        assert_eq!(family_for_language("ru"), Some(ScriptFamily::Cyrillic));
        assert_eq!(family_for_language("ja"), Some(ScriptFamily::Japanese));
        assert_eq!(family_for_language("zh"), Some(ScriptFamily::Han));
        assert_eq!(family_for_language("ko"), Some(ScriptFamily::Hangul));
        assert_eq!(family_for_language("ar"), Some(ScriptFamily::Arabic));
    }

    #[test]
    fn unknown_language_tags_have_no_family() {
        assert_eq!(family_for_language("xx"), None);
        assert_eq!(family_for_language(""), None);
    }

    // -- guard_decision ----------------------------------------------------

    #[test]
    fn matching_script_needs_no_retry() {
        assert_eq!(
            guard_decision(Some(Script::Latin), Some(ScriptFamily::Latin), Some("es")),
            GuardAction::NoRetry
        );
    }

    #[test]
    fn greek_against_latin_expectation_retries_with_the_known_tag() {
        assert_eq!(
            guard_decision(Some(Script::Greek), Some(ScriptFamily::Latin), Some("es")),
            GuardAction::RetryWith("es".to_string())
        );
    }

    #[test]
    fn greek_against_latin_expectation_without_a_tag_is_kept() {
        assert_eq!(
            guard_decision(Some(Script::Greek), Some(ScriptFamily::Latin), None),
            GuardAction::NoRetry
        );
    }

    #[test]
    fn latin_against_latin_is_never_a_mismatch() {
        // Script-level only by design: French-looking output under a
        // Spanish expectation is not the guard's business.
        assert_eq!(
            guard_decision(Some(Script::Latin), Some(ScriptFamily::Latin), Some("es")),
            GuardAction::NoRetry
        );
    }

    #[test]
    fn empty_output_needs_no_retry() {
        assert_eq!(
            guard_decision(dominant_script(""), Some(ScriptFamily::Latin), Some("es")),
            GuardAction::NoRetry
        );
        assert_eq!(
            guard_decision(None, Some(ScriptFamily::Latin), Some("es")),
            GuardAction::NoRetry
        );
    }

    #[test]
    fn no_expectation_needs_no_retry() {
        assert_eq!(
            guard_decision(Some(Script::Greek), None, Some("es")),
            GuardAction::NoRetry
        );
    }

    #[test]
    fn kana_fits_the_japanese_family_but_greek_does_not() {
        assert_eq!(
            guard_decision(
                Some(Script::Hiragana),
                Some(ScriptFamily::Japanese),
                Some("ja")
            ),
            GuardAction::NoRetry
        );
        assert_eq!(
            guard_decision(
                Some(Script::Greek),
                Some(ScriptFamily::Japanese),
                Some("ja")
            ),
            GuardAction::RetryWith("ja".to_string())
        );
    }

    // -- LangGuard state ---------------------------------------------------

    #[test]
    fn fixed_tag_guards_from_the_first_piece() {
        let guard = LangGuard::new(Some("es".to_string()), None);
        assert_eq!(guard.check(GREEK), GuardAction::RetryWith("es".to_string()));
        assert_eq!(guard.check(SPANISH), GuardAction::NoRetry);
    }

    #[test]
    fn device_language_is_the_prior_when_nothing_is_fixed() {
        let guard = LangGuard::new(None, Some("el".to_string()));
        assert_eq!(
            guard.check(SPANISH),
            GuardAction::RetryWith("el".to_string())
        );
        assert_eq!(guard.check(GREEK), GuardAction::NoRetry);
    }

    #[test]
    fn without_any_tag_a_flip_is_observed_but_never_retried() {
        let mut guard = LangGuard::new(None, None);
        assert_eq!(guard.check(GREEK), GuardAction::NoRetry);
        guard.observe(SPANISH);
        // The family is established now, but there is no tag to force.
        assert_eq!(guard.check(GREEK), GuardAction::NoRetry);
        assert_eq!(guard.check(SPANISH), GuardAction::NoRetry);
    }

    #[test]
    fn inactive_guard_never_retries() {
        let mut guard = LangGuard::inactive();
        guard.observe(SPANISH);
        assert_eq!(guard.check(GREEK), GuardAction::NoRetry);
    }
}
