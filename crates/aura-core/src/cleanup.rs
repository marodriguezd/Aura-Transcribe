//! Deterministic cleanup of final dictation text, applied on-device after
//! the phonetic corrector and before the optional LLM post-processing.
//!
//! Wispr Flow's cloud cleanup is always on; this is Aura's deterministic,
//! offline counterpart for the part that can be decided without a language
//! model. Every transform is deliberately conservative — it only fires
//! where the outcome is unambiguous:
//!
//! * standalone filler tokens are removed (EN `um`/`uh`/`erm`/`hmm`,
//!   ES `eh`/`mmm`) — whole words only, never parts of real words;
//! * an immediately repeated word collapses (`the the` → `the`) unless the
//!   repetition is a recognised legitimate pattern: a protected set
//!   (`muy muy`, `sí sí`, `no no`, `ha ha`, `had had`, `that that`,
//!   `what it is is`) and number sequences (digits or number words —
//!   dictated codes and phone numbers repeat on purpose);
//! * punctuation spacing is normalised: no space before `,.!?;:%`, runs of
//!   spaces collapse to one, no space after the opening `¿`/`¡`;
//! * sentence-initial capitalization: the first letter of the text and the
//!   letter after `.`/`!`/`?`/`…` or a newline is uppercased, with a small
//!   abbreviation set (`dr.`, `sr.`, `etc.`, `p. ej.`…) and decimal points
//!   (`3.5`) exempted.
//!
//! Spoken self-correction (`el martes, no, el jueves`) is intentionally NOT
//! handled: the same surface pattern is legitimate enumeration, ordering
//! and quoted speech, and no deterministic rule bounds its false positives.
//! Resolving it stays with the optional LLM post-processing prompt, whose
//! default already keeps only the final version of a self-correction.
//!
//! The function is pure and total: empty or whitespace-only input passes
//! through untouched, and if the transforms would erase everything (a
//! dictation made only of fillers) the original text is returned, so a
//! cleanup can never turn a delivered dictation into an empty insertion.

/// Standalone filler tokens (lowercase). Whole-word matches only.
const FILLERS: &[&str] = &["um", "uh", "erm", "hmm", "eh", "mmm"];

/// Words whose immediate repetition is a legitimate pattern, not a stutter.
const PROTECTED_REPETITIONS: &[&str] = &[
    "muy", "tan", "sí", "si", "no", "ya", "ha", // ES intensifiers, assent, laughter
    "had", "that", "is", // EN grammar doubles: "had had", "that that", "what it is is"
];

/// Number words: a repeated one is a dictated sequence, never a stutter.
const NUMBER_WORDS: &[&str] = &[
    "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
    "eleven", "twelve", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty",
    "ninety", "hundred", "thousand", // EN
    "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez",
    "once", "doce", "cien", "mil", // ES
];

/// Words after which a period does not end the sentence (lowercase).
const ABBREVIATIONS: &[&str] = &[
    "dr", "dra", "sr", "sra", "srta", "mr", "mrs", "ms", "st", "etc", "ej", "p", "pp", "vol",
    "núm", "num", "av", "ud", "uds", "vs", "aprox", "e", "g", "i", "a", "m",
];

/// Punctuation that never takes a space before it.
const NO_SPACE_BEFORE: &[char] = &[',', '.', '!', '?', ';', ':', '%'];

#[derive(Clone, Debug, PartialEq)]
enum Token {
    Word(String),
    Sep(String),
}

fn tokenize(text: &str) -> Vec<Token> {
    let mut tokens = Vec::new();
    let mut cur = String::new();
    let mut cur_is_word: Option<bool> = None;
    for c in text.chars() {
        let is_word = c.is_alphanumeric();
        match cur_is_word {
            Some(w) if w == is_word => cur.push(c),
            _ => {
                if !cur.is_empty() {
                    tokens.push(if cur_is_word == Some(true) {
                        Token::Word(std::mem::take(&mut cur))
                    } else {
                        Token::Sep(std::mem::take(&mut cur))
                    });
                }
                cur.push(c);
                cur_is_word = Some(is_word);
            }
        }
    }
    if !cur.is_empty() {
        tokens.push(if cur_is_word == Some(true) {
            Token::Word(cur)
        } else {
            Token::Sep(cur)
        });
    }
    tokens
}

/// A separator made only of spaces, tabs and commas can be swallowed with a
/// filler without losing sentence punctuation.
fn is_light_sep(s: &str) -> bool {
    s.chars().all(|c| c == ' ' || c == '\t' || c == ',')
}

fn remove_fillers(tokens: &[Token]) -> Vec<Token> {
    let mut out: Vec<Token> = Vec::with_capacity(tokens.len());
    let mut i = 0;
    while i < tokens.len() {
        if let Token::Word(w) = &tokens[i] {
            if FILLERS.contains(&w.to_lowercase().as_str()) {
                let next = tokens.get(i + 1);
                if let Some(Token::Sep(sep)) = next {
                    if is_light_sep(sep) {
                        // Drop the filler and its trailing separator; when a
                        // comma was involved and a word follows, keep one
                        // space so the comma keeps its following space.
                        let comma = sep.contains(',')
                            || matches!(out.last(), Some(Token::Sep(s)) if s.trim_end().ends_with(','));
                        let after = tokens.get(i + 2);
                        i += 2;
                        if comma && matches!(after, Some(Token::Word(_))) {
                            out.push(Token::Sep(" ".to_string()));
                        }
                        continue;
                    }
                }
                // Filler at the end (or before real punctuation): drop a
                // trailing comma from the separator before it, if any.
                enum Trailing {
                    None,
                    DropSep,
                    StripComma,
                }
                let action = match out.last() {
                    Some(Token::Sep(sep)) if is_light_sep(sep) => Trailing::DropSep,
                    Some(Token::Sep(sep)) if sep.trim_end().ends_with(',') => Trailing::StripComma,
                    _ => Trailing::None,
                };
                match action {
                    Trailing::DropSep => {
                        out.pop();
                    }
                    Trailing::StripComma => {
                        if let Some(Token::Sep(sep)) = out.last_mut() {
                            let trimmed = sep.trim_end().trim_end_matches(',').to_string();
                            *sep = format!("{trimmed} ");
                        }
                    }
                    Trailing::None => {}
                }
                i += 1;
                continue;
            }
        }
        out.push(tokens[i].clone());
        i += 1;
    }
    out
}

fn is_all_numeric(s: &str) -> bool {
    !s.is_empty() && s.chars().all(|c| c.is_numeric())
}

fn collapse_repetitions(tokens: &[Token]) -> Vec<Token> {
    let mut out: Vec<Token> = Vec::with_capacity(tokens.len());
    for token in tokens {
        if let Token::Word(w) = token {
            let collapsible = match (out.len(), out.last()) {
                (n, Some(Token::Sep(sep))) if n >= 2 => {
                    let whitespace_only = !sep.is_empty()
                        && sep.chars().all(|c| c == ' ' || c == '\t' || c == '\n')
                        && !sep.contains('\n');
                    if whitespace_only {
                        if let Token::Word(prev) = &out[out.len() - 2] {
                            let low = w.to_lowercase();
                            low == prev.to_lowercase()
                                && !PROTECTED_REPETITIONS.contains(&low.as_str())
                                && !NUMBER_WORDS.contains(&low.as_str())
                                && !is_all_numeric(w)
                                && !is_all_numeric(prev)
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
                _ => false,
            };
            if collapsible {
                out.pop(); // drop the separator; skip the repeated word
                continue;
            }
        }
        out.push(token.clone());
    }
    out
}

fn join(tokens: &[Token]) -> String {
    let mut s = String::new();
    for t in tokens {
        match t {
            Token::Word(w) | Token::Sep(w) => s.push_str(w),
        }
    }
    s
}

fn normalize_spacing(text: &str) -> String {
    let chars: Vec<char> = text.chars().collect();
    let mut out: Vec<char> = Vec::with_capacity(chars.len());
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        if c == '\n' {
            while out.last() == Some(&' ') {
                out.pop();
            }
            out.push('\n');
            i += 1;
            while i < chars.len() && (chars[i] == ' ' || chars[i] == '\t') {
                i += 1;
            }
            continue;
        }
        if c == ' ' || c == '\t' {
            let mut j = i;
            while j < chars.len() && (chars[j] == ' ' || chars[j] == '\t') {
                j += 1;
            }
            let next = chars.get(j);
            if matches!(next, Some(n) if NO_SPACE_BEFORE.contains(n)) {
                i = j;
                continue;
            }
            if out.is_empty()
                || matches!(out.last(), Some('\n') | Some('¿') | Some('¡') | Some(' '))
            {
                i = j;
                continue;
            }
            out.push(' ');
            i = j;
            continue;
        }
        out.push(c);
        i += 1;
    }
    out.into_iter().collect()
}

fn capitalize_sentences(text: &str) -> String {
    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len());
    let mut cap_next = true;
    let mut word_buf = String::new();
    let mut prev = '\0';
    for (idx, &c) in chars.iter().enumerate() {
        if c.is_alphabetic() {
            if cap_next && c.is_lowercase() {
                out.extend(c.to_uppercase());
            } else {
                out.push(c);
            }
            cap_next = false;
            word_buf.extend(c.to_lowercase());
        } else if c == '.' || c == '!' || c == '?' || c == '…' {
            out.push(c);
            let next = chars.get(idx + 1).copied().unwrap_or('\0');
            let decimal = prev.is_numeric() && next.is_numeric();
            if c == '.' && (ABBREVIATIONS.contains(&word_buf.as_str()) || decimal) {
                cap_next = false;
            } else {
                cap_next = true;
            }
            word_buf.clear();
        } else if c == '\n' {
            out.push(c);
            cap_next = true;
            word_buf.clear();
        } else if c.is_numeric() {
            out.push(c);
            cap_next = false;
            word_buf.clear();
        } else {
            out.push(c);
            if c == ' ' || !"¿¡«\"'‘’“”(-—".contains(c) {
                word_buf.clear();
            }
        }
        prev = c;
    }
    out
}

/// Cleans one final dictation text. See the module docs for the exact,
/// deliberately conservative contract.
pub fn clean_dictation(text: &str) -> String {
    if text.trim().is_empty() {
        return text.to_string();
    }
    let tokens = remove_fillers(&tokenize(text));
    let tokens = collapse_repetitions(&tokens);
    let spaced = normalize_spacing(&join(&tokens));
    let capitalized = capitalize_sentences(&spaced);
    let cleaned = capitalized.trim_end().to_string();
    if cleaned.trim().is_empty() {
        return text.to_string();
    }
    cleaned
}

#[cfg(test)]
mod tests {
    use super::clean_dictation;

    fn check(input: &str, expected: &str) {
        assert_eq!(clean_dictation(input), expected, "input: {input:?}");
    }

    // ---- Fillers -------------------------------------------------------

    #[test]
    fn fillers_removed_en() {
        check(
            "um, I think uh the plan is ready",
            "I think the plan is ready",
        );
        check("hello um world", "Hello world");
        check("Um, um, the the plan", "The plan");
        check("gracias. eh, adiós", "Gracias. Adiós");
    }

    #[test]
    fn fillers_removed_es() {
        check("eh, quiero mmm el el informe", "Quiero el informe");
    }

    #[test]
    fn filler_at_end_drops_its_comma() {
        check("hello, um", "Hello");
        check("hello. um", "Hello.");
    }

    #[test]
    fn filler_between_commas_keeps_spacing() {
        check("the plan ,um, is ready", "The plan, is ready");
    }

    #[test]
    fn filler_only_dictation_is_never_erased() {
        check("um", "um");
        check("eh mmm", "eh mmm");
    }

    #[test]
    fn filler_substrings_of_real_words_survive() {
        // "hum" contains no standalone filler; "umbral" must not lose its head.
        check("el umbral de la puerta", "El umbral de la puerta");
        check("a humble summary", "A humble summary");
    }

    // ---- Repetitions ---------------------------------------------------

    #[test]
    fn accidental_repetitions_collapse() {
        check("the the report is done", "The report is done");
        check("quiero quiero ir", "Quiero ir");
        check("la casa es es grande", "La casa es grande");
        check("word word word", "Word");
        check("the cat, the the dog", "The cat, the dog");
        check("New York york", "New York");
    }

    #[test]
    fn legitimate_repetitions_survive() {
        check("muy muy bueno", "Muy muy bueno");
        check("sí sí, vale", "Sí sí, vale");
        check("no no quiero", "No no quiero");
        check("ha ha ha", "Ha ha ha");
        check("had had enough", "Had had enough");
        check("this is is a test", "This is is a test");
        check("what it is is a problem", "What it is is a problem");
    }

    #[test]
    fn number_sequences_survive() {
        check("one one two", "One one two");
        check("dos dos cuatro", "Dos dos cuatro");
        check("marca el 20 20", "Marca el 20 20");
    }

    #[test]
    fn repetition_across_punctuation_or_newline_survives() {
        check("casa, casa blanca", "Casa, casa blanca");
        check("casa\ncasa", "Casa\nCasa");
    }

    // ---- Spacing ---------------------------------------------------------

    #[test]
    fn punctuation_spacing_normalised() {
        check(
            "hello , world . this is great !",
            "Hello, world. This is great!",
        );
        check("una   casa    grande", "Una casa grande");
        check("¿ cómo estás ?", "¿Cómo estás?");
        check("¡ qué bien !", "¡Qué bien!");
    }

    // ---- Capitalization --------------------------------------------------

    #[test]
    fn sentence_initial_capitalization() {
        check("hola . ¿ qué tal ?", "Hola. ¿Qué tal?");
        check("son las 5. salimos ya", "Son las 5. Salimos ya");
    }

    #[test]
    fn abbreviations_and_decimals_do_not_start_sentences() {
        check("el dr. pérez llamó", "El dr. pérez llamó");
        check("tengo 3.5 litros", "Tengo 3.5 litros");
        check("e.g. this works", "E.g. this works");
    }

    // ---- Passthrough / idempotence ---------------------------------------

    #[test]
    fn empty_and_whitespace_passthrough() {
        check("", "");
        check("   ", "   ");
    }

    #[test]
    fn clean_text_is_unchanged_and_idempotent() {
        check("The plan is ready.", "The plan is ready.");
        check("¿Cómo estás? Muy bien.", "¿Cómo estás? Muy bien.");
        let once = clean_dictation("um, the the plan , is ready . eh, vale");
        assert_eq!(clean_dictation(&once), once);
    }

    #[test]
    fn self_correction_pattern_is_left_to_the_llm() {
        // Documented non-goal: only spacing/capitalization apply.
        check("palabra , no , otra", "Palabra, no, otra");
        check(
            "nos vemos el martes, no, el jueves",
            "Nos vemos el martes, no, el jueves",
        );
    }
}
