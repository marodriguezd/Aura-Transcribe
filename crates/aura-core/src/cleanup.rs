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
//! * spoken commands (see [`resolve_commands`]): punctuation dictated as
//!   words (`coma`, `punto y coma`, `dos puntos`, "comma", "period"…),
//!   line/paragraph breaks (`nueva línea`, `punto y aparte`,
//!   "new paragraph"…), spoken quotes and parentheses (`abre comillas`,
//!   "open parenthesis"…) and `borra eso` / "scratch that", which drops
//!   the last sentence. Commands only fire in unambiguous shapes — a
//!   guard word on either side that would make the phrase literal
//!   (`el punto de encuentro`, `está en coma`, `tiene dos puntos`,
//!   "a period of time", "colon cancer") always wins, multi-word phrases
//!   match before their single-word heads, a closing command needs an
//!   opening still pending in the same text, and "scratch that" only
//!   fires at the very end of the text and only when an earlier sentence
//!   survives it, so it can never erase a whole dictation.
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

/// What a matched spoken command does.
#[derive(Clone, Copy, PartialEq, Eq)]
enum CommandKind {
    /// Emits the punctuation char attached to the previous word.
    Punct(char),
    /// Emits a line break (`\n`) in place of the phrase.
    LineBreak,
    /// Emits a paragraph break (`\n\n`) in place of the phrase.
    ParagraphBreak,
    /// Emits an opening quote/paren attached to the following word.
    Open(char),
    /// Emits a closing quote/paren attached to the previous word; only
    /// fires while a matching opening is still unclosed in this text.
    Close(char),
    /// `borra eso` / "scratch that": drops the last sentence of the text
    /// being cleaned. Only fires at the very end of the text and only
    /// when an earlier sentence survives, so it can never erase a whole
    /// dictation; reaching back into already-delivered text is outside
    /// what this layer ever sees.
    Scratch,
}

/// A spoken command: one or more phrase spellings (lowercase words;
/// unaccented variants included because ASR does not always emit the
/// accent), the words that block it as a literal use on either side, and
/// its effect. The table is ordered longest-phrase-first so
/// `punto y coma` wins over `punto`.
struct Command {
    phrases: &'static [&'static [&'static str]],
    kind: CommandKind,
    block_prev: &'static [&'static str],
    block_next: &'static [&'static str],
}

/// Articles/determiners: before a command word they make it a noun being
/// talked about, not a command being given (`el punto`, "the comma").
const ARTICLES_ES: &[&str] = &[
    "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta", "ese",
    "esa", "su", "mi", "tu",
];
const ARTICLES_EN: &[&str] = &[
    "the", "a", "an", "this", "that", "my", "his", "her", "their", "our", "your", "its",
];

const COMMANDS: &[Command] = &[
    // ---- Three-word phrases (matched before their heads) ---------------
    Command {
        phrases: &[&["punto", "y", "aparte"]],
        kind: CommandKind::ParagraphBreak,
        block_prev: ARTICLES_ES,
        block_next: &[],
    },
    Command {
        phrases: &[&["punto", "y", "coma"]],
        kind: CommandKind::Punct(';'),
        block_prev: ARTICLES_ES,
        block_next: &[],
    },
    Command {
        phrases: &[&["punto", "y", "seguido"]],
        kind: CommandKind::Punct('.'),
        block_prev: ARTICLES_ES,
        block_next: &[],
    },
    // ---- Two-word phrases ----------------------------------------------
    Command {
        phrases: &[&["dos", "puntos"]],
        kind: CommandKind::Punct(':'),
        // Score/stitches readings: "tiene dos puntos", "suma dos puntos".
        block_prev: &[
            "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta",
            "ese", "esa", "su", "mi", "tu", "tiene", "tienen", "suma", "suman", "gana", "ganan",
            "hay", "quedan", "lleva", "llevan", "son",
        ],
        block_next: &["de"],
    },
    Command {
        phrases: &[&["nueva", "línea"], &["nueva", "linea"]],
        kind: CommandKind::LineBreak,
        block_prev: ARTICLES_ES,
        // "una nueva línea de productos" is a product line, not a break.
        block_next: &["de"],
    },
    Command {
        phrases: &[&["nuevo", "párrafo"], &["nuevo", "parrafo"]],
        kind: CommandKind::ParagraphBreak,
        block_prev: ARTICLES_ES,
        block_next: &[],
    },
    Command {
        phrases: &[&["new", "paragraph"]],
        kind: CommandKind::ParagraphBreak,
        block_prev: ARTICLES_EN,
        block_next: &[],
    },
    Command {
        phrases: &[&["full", "stop"]],
        kind: CommandKind::Punct('.'),
        block_prev: ARTICLES_EN,
        block_next: &[],
    },
    Command {
        phrases: &[&["new", "line"]],
        kind: CommandKind::LineBreak,
        block_prev: ARTICLES_EN,
        block_next: &["of"],
    },
    // Quotes and parentheses. The blockers add the meta-discourse words:
    // "la frase abre comillas es un comando" talks ABOUT the command.
    Command {
        phrases: &[&["abre", "comillas"]],
        kind: CommandKind::Open('«'),
        block_prev: &[
            "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta",
            "ese", "esa", "su", "mi", "tu", "cuando", "frase", "palabra", "comando",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["cierra", "comillas"]],
        kind: CommandKind::Close('»'),
        block_prev: &[
            "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta",
            "ese", "esa", "su", "mi", "tu", "cuando", "frase", "palabra", "comando",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["abre", "paréntesis"], &["abre", "parentesis"]],
        kind: CommandKind::Open('('),
        block_prev: &[
            "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta",
            "ese", "esa", "su", "mi", "tu", "cuando", "frase", "palabra", "comando",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["cierra", "paréntesis"], &["cierra", "parentesis"]],
        kind: CommandKind::Close(')'),
        block_prev: &[
            "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta",
            "ese", "esa", "su", "mi", "tu", "cuando", "frase", "palabra", "comando",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["open", "quote"]],
        kind: CommandKind::Open('“'),
        block_prev: &[
            "the", "a", "an", "this", "that", "my", "his", "her", "their", "our", "your", "its",
            "when", "phrase", "word", "words", "command",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["close", "quote"]],
        kind: CommandKind::Close('”'),
        block_prev: &[
            "the", "a", "an", "this", "that", "my", "his", "her", "their", "our", "your", "its",
            "when", "phrase", "word", "words", "command",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["open", "parenthesis"]],
        kind: CommandKind::Open('('),
        block_prev: &[
            "the", "a", "an", "this", "that", "my", "his", "her", "their", "our", "your", "its",
            "when", "phrase", "word", "words", "command",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["close", "parenthesis"]],
        kind: CommandKind::Close(')'),
        block_prev: &[
            "the", "a", "an", "this", "that", "my", "his", "her", "their", "our", "your", "its",
            "when", "phrase", "word", "words", "command",
        ],
        block_next: &[],
    },
    Command {
        phrases: &[&["borra", "eso"]],
        kind: CommandKind::Scratch,
        block_prev: &[],
        block_next: &[],
    },
    Command {
        phrases: &[&["scratch", "that"]],
        kind: CommandKind::Scratch,
        block_prev: &[],
        block_next: &[],
    },
    // ---- Single words ----------------------------------------------------
    Command {
        phrases: &[&["coma"]],
        kind: CommandKind::Punct(','),
        // "está en coma", "quiero que coma" (eat), "no coma carne".
        block_prev: &[
            "en", "que", "cuando", "no", "ni", "se", "el", "la", "un", "una", "a",
        ],
        // Medical readings: "coma etílico / diabético / profundo".
        block_next: &[
            "etílico",
            "etilico",
            "diabético",
            "diabetico",
            "profundo",
            "hepático",
            "hepatico",
            "inducido",
        ],
    },
    Command {
        phrases: &[&["punto"]],
        kind: CommandKind::Punct('.'),
        // "el punto de encuentro", "las tres en punto", "a punto de salir".
        block_prev: &[
            "el", "la", "los", "las", "un", "una", "unos", "unas", "al", "del", "este", "esta",
            "ese", "esa", "su", "mi", "tu", "en", "a",
        ],
        block_next: &["de", "y", "final"],
    },
    Command {
        phrases: &[&["comma"]],
        kind: CommandKind::Punct(','),
        block_prev: ARTICLES_EN,
        block_next: &["splice"],
    },
    Command {
        phrases: &[&["period"]],
        kind: CommandKind::Punct('.'),
        // "a period of time", "the last period", "class period".
        block_prev: &[
            "the", "a", "an", "this", "that", "my", "his", "her", "their", "our", "your", "its",
            "class", "first", "second", "third", "last",
        ],
        block_next: &["of", "drama", "pains", "pain", "costume", "piece"],
    },
    Command {
        phrases: &[&["semicolon"]],
        kind: CommandKind::Punct(';'),
        block_prev: ARTICLES_EN,
        block_next: &[],
    },
    Command {
        phrases: &[&["colon"]],
        kind: CommandKind::Punct(':'),
        block_prev: ARTICLES_EN,
        // Anatomy readings: "colon cancer", "colon surgery".
        block_next: &["cancer", "surgery", "oscopy", "cleansing", "cleanse"],
    },
];

/// Tries to match a command phrase starting at token `start` (a `Word`).
/// Phrase words must be joined by whitespace-only separators. Returns the
/// command and the token index just past the phrase.
fn match_command(tokens: &[Token], start: usize) -> Option<(&'static Command, usize)> {
    for cmd in COMMANDS {
        'phrase: for phrase in cmd.phrases {
            for (k, want) in phrase.iter().enumerate() {
                match tokens.get(start + 2 * k) {
                    Some(Token::Word(w)) if w.to_lowercase() == *want => {}
                    _ => continue 'phrase,
                }
                if k + 1 < phrase.len() {
                    match tokens.get(start + 2 * k + 1) {
                        Some(Token::Sep(s)) if s.chars().all(|c| c == ' ' || c == '\t') => {}
                        _ => continue 'phrase,
                    }
                }
            }
            return Some((cmd, start + 2 * phrase.len() - 1));
        }
    }
    None
}

/// After a punctuation or break command fires, the separator that followed
/// the phrase may still carry the ASR's own punctuation for that slot
/// (`hola punto, seguimos`); keep only its whitespace so the two never
/// stack. Returns the index to continue from.
fn skip_sanitized_sep(tokens: &[Token], end: usize, out: &mut Vec<Token>) -> usize {
    if let Some(Token::Sep(s)) = tokens.get(end) {
        let kept: String = s
            .chars()
            .filter(|c| *c == ' ' || *c == '\t' || *c == '\n')
            .collect();
        if !kept.is_empty() {
            out.push(Token::Sep(kept));
        }
        end + 1
    } else {
        end
    }
}

/// Fires the matched command, rewriting `out`'s tail and returning the
/// token index to continue from; `None` leaves the phrase literal.
fn fire_command(
    cmd: &Command,
    tokens: &[Token],
    end: usize,
    out: &mut Vec<Token>,
    open_quotes: &mut usize,
    open_parens: &mut usize,
) -> Option<usize> {
    let prev_word = out.iter().rev().find_map(|t| match t {
        Token::Word(w) => Some(w.to_lowercase()),
        _ => None,
    });
    if let Some(p) = &prev_word {
        if cmd.block_prev.contains(&p.as_str()) {
            return None;
        }
    }
    let next_word = tokens[end..].iter().find_map(|t| match t {
        Token::Word(w) => Some(w.to_lowercase()),
        _ => None,
    });
    if let Some(nx) = &next_word {
        if cmd.block_next.contains(&nx.as_str()) {
            return None;
        }
    }
    match cmd.kind {
        CommandKind::Punct(ch) => {
            match out.last_mut() {
                Some(Token::Word(_)) => out.push(Token::Sep(ch.to_string())),
                // A light separator (spaces/commas) is the slot the command
                // was dictated into: replace it with the punctuation.
                Some(Token::Sep(s)) if is_light_sep(s) => *s = ch.to_string(),
                // Right after a closing quote/paren the punctuation hugs it.
                Some(Token::Sep(s)) if s.ends_with(['»', '”', ')']) => s.push(ch),
                // Nothing to attach to, or the previous sentence already
                // ended in real punctuation: leave the word literal.
                _ => return None,
            }
            Some(skip_sanitized_sep(tokens, end, out))
        }
        CommandKind::LineBreak | CommandKind::ParagraphBreak => {
            let br = if cmd.kind == CommandKind::LineBreak {
                "\n"
            } else {
                "\n\n"
            };
            match out.last_mut() {
                Some(Token::Word(_)) => out.push(Token::Sep(br.to_string())),
                Some(Token::Sep(s)) => {
                    let trimmed = s.trim_end_matches([' ', '\t']);
                    if trimmed.ends_with('\n') {
                        return None; // already broken here
                    }
                    *s = format!("{trimmed}{br}");
                }
                None => return None,
            }
            Some(skip_sanitized_sep(tokens, end, out))
        }
        CommandKind::Open(ch) => {
            out.push(Token::Sep(ch.to_string()));
            if ch == '(' {
                *open_parens += 1;
            } else {
                *open_quotes += 1;
            }
            // The opening hugs the next word: swallow the separator after
            // the phrase, unless it carries a line break worth keeping.
            match tokens.get(end) {
                Some(Token::Sep(s)) if !s.contains('\n') => Some(end + 1),
                _ => Some(end),
            }
        }
        CommandKind::Close(ch) => {
            let open = if ch == ')' {
                *open_parens
            } else {
                *open_quotes
            };
            if open == 0 {
                return None; // nothing pending: the phrase is literal
            }
            match out.last_mut() {
                Some(Token::Word(_)) => out.push(Token::Sep(ch.to_string())),
                Some(Token::Sep(s)) => {
                    if s.contains('\n') {
                        return None;
                    }
                    let trimmed = s.trim_end().to_string();
                    if trimmed.is_empty() {
                        out.pop();
                        out.push(Token::Sep(ch.to_string()));
                    } else {
                        *s = trimmed;
                        if let Some(Token::Sep(s2)) = out.last_mut() {
                            s2.push(ch);
                        }
                    }
                }
                None => return None,
            }
            if ch == ')' {
                *open_parens -= 1;
            } else {
                *open_quotes -= 1;
            }
            Some(end)
        }
        CommandKind::Scratch => {
            // The phrase must end the text (one trailing separator at
            // most): mid-text it is ordinary prose, not a command.
            let tail_ok = matches!(&tokens[end..], [] | [Token::Sep(_)]);
            if !tail_ok {
                return None;
            }
            // Sentence boundaries already present in the output (real
            // punctuation, a break, or one a command just emitted).
            let mut bounds: Vec<usize> = Vec::new();
            for (idx, t) in out.iter().enumerate() {
                if let Token::Sep(s) = t {
                    if s.chars().any(|c| matches!(c, '.' | '!' | '?' | '…' | '\n')) {
                        bounds.push(idx);
                    }
                }
            }
            let last = *bounds.last()?;
            let words_after = out[last + 1..].iter().any(|t| matches!(t, Token::Word(_)));
            let keep = if words_after {
                // "S1. S2 borra eso": scratch the unpunctuated tail S2.
                last
            } else if bounds.len() >= 2 {
                // "S1. S2. borra eso": scratch the punctuated S2.
                let prev = bounds[bounds.len() - 2];
                let words_between = out[prev + 1..last]
                    .iter()
                    .any(|t| matches!(t, Token::Word(_)));
                if !words_between {
                    return None;
                }
                prev
            } else {
                // A lone sentence is never scratched: the layer's
                // never-erase invariant would resurrect the text anyway,
                // command words included.
                return None;
            };
            if !out[..keep].iter().any(|t| matches!(t, Token::Word(_))) {
                return None;
            }
            // Keep the boundary separator only through its boundary char.
            let trimmed = match &out[keep] {
                Token::Sep(s) => s
                    .char_indices()
                    .rev()
                    .find(|(_, c)| matches!(c, '.' | '!' | '?' | '…' | '\n'))
                    .map(|(idx, c)| s[..idx + c.len_utf8()].to_string()),
                _ => None,
            };
            out.truncate(keep + 1);
            if let (Some(t), Some(Token::Sep(s))) = (trimmed, out.last_mut()) {
                *s = t;
            }
            Some(tokens.len())
        }
    }
}

/// Resolves spoken commands (see the module docs) on the token stream.
/// Anything that does not match a command in an unambiguous shape passes
/// through untouched.
fn resolve_commands(tokens: &[Token]) -> Vec<Token> {
    let mut out: Vec<Token> = Vec::with_capacity(tokens.len());
    // Unclosed openings seen so far (from the raw text or from commands):
    // a spoken closing only fires while its pair is still pending.
    let mut open_quotes = 0usize;
    let mut open_parens = 0usize;
    let mut i = 0;
    while i < tokens.len() {
        if matches!(tokens[i], Token::Word(_)) {
            if let Some((cmd, end)) = match_command(tokens, i) {
                if let Some(next) = fire_command(
                    cmd,
                    tokens,
                    end,
                    &mut out,
                    &mut open_quotes,
                    &mut open_parens,
                ) {
                    i = next;
                    continue;
                }
            }
        }
        if let Token::Sep(s) = &tokens[i] {
            for c in s.chars() {
                match c {
                    '«' | '“' => open_quotes += 1,
                    '»' | '”' => open_quotes = open_quotes.saturating_sub(1),
                    '(' => open_parens += 1,
                    ')' => open_parens = open_parens.saturating_sub(1),
                    _ => {}
                }
            }
        }
        out.push(tokens[i].clone());
        i += 1;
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
            cap_next = !(c == '.' && (ABBREVIATIONS.contains(&word_buf.as_str()) || decimal));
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
    let tokens = resolve_commands(&tokens);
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

    // ---- Spoken punctuation commands ------------------------------------

    #[test]
    fn spoken_punctuation_es() {
        check("hola coma cómo estás", "Hola, cómo estás");
        check("nos vemos mañana punto", "Nos vemos mañana.");
        check(
            "esto es todo punto y seguido seguimos aquí",
            "Esto es todo. Seguimos aquí",
        );
        check("hola punto y coma seguimos", "Hola; seguimos");
        check(
            "lo importante dos puntos la lista",
            "Lo importante: la lista",
        );
        check("trae pan coma leche y huevos", "Trae pan, leche y huevos");
    }

    #[test]
    fn spoken_punctuation_en() {
        check("hello comma how are you", "Hello, how are you");
        check("see you tomorrow period", "See you tomorrow.");
        check("that is all full stop", "That is all.");
        check(
            "one thing semicolon another thing",
            "One thing; another thing",
        );
        check(
            "the rule is simple colon be kind",
            "The rule is simple: be kind",
        );
    }

    #[test]
    fn multiword_commands_match_before_their_heads() {
        // "punto y coma" must not degrade into ". y coma" via `punto`.
        check("vale punto y coma gracias", "Vale; gracias");
        check("vale punto y aparte", "Vale");
        // Trailing paragraph break is trimmed like trailing whitespace.
        check(
            "primera parte punto y aparte segunda parte",
            "Primera parte\n\nSegunda parte",
        );
    }

    #[test]
    fn spoken_breaks() {
        check(
            "primera línea nueva línea segunda línea",
            "Primera línea\nSegunda línea",
        );
        check("first line new line second line", "First line\nSecond line");
        check(
            "capítulo uno nuevo párrafo empieza aquí",
            "Capítulo uno\n\nEmpieza aquí",
        );
        check(
            "chapter one new paragraph it starts here",
            "Chapter one\n\nIt starts here",
        );
        // Unaccented ASR spellings resolve too.
        check(
            "primera linea nueva linea segunda",
            "Primera linea\nSegunda",
        );
    }

    #[test]
    fn spoken_punctuation_after_asr_punctuation_does_not_stack() {
        check("hola punto, seguimos", "Hola. Seguimos");
        check("hola coma. seguimos", "Hola, seguimos");
        // A sentence the ASR already closed keeps `punto` literal (and the
        // literal word is then capitalized like any sentence start).
        check("hola. punto", "Hola. Punto");
    }

    #[test]
    fn command_words_at_the_start_stay_literal() {
        // Nothing before the command to attach punctuation to.
        check("punto", "Punto");
        check("coma", "Coma");
        check("period", "Period");
    }

    // ---- Literal uses of the same words (must NOT convert) ---------------

    #[test]
    fn literal_punto_survives() {
        check(
            "el punto de encuentro es aquí",
            "El punto de encuentro es aquí",
        );
        check("son las tres en punto", "Son las tres en punto");
        check("está a punto de salir", "Está a punto de salir");
        check("un punto importante", "Un punto importante");
        check("hablamos del punto final", "Hablamos del punto final");
    }

    #[test]
    fn literal_coma_survives() {
        check("el paciente está en coma", "El paciente está en coma");
        check("quiero que coma algo", "Quiero que coma algo");
        check("no coma carne por la noche", "No coma carne por la noche");
        check("entró en coma etílico", "Entró en coma etílico");
    }

    #[test]
    fn literal_dos_puntos_survives() {
        check(
            "le dieron dos puntos de sutura",
            "Le dieron dos puntos de sutura",
        );
        check("el equipo suma dos puntos", "El equipo suma dos puntos");
        check(
            "tiene dos puntos en la frente",
            "Tiene dos puntos en la frente",
        );
    }

    #[test]
    fn literal_break_words_survive() {
        check(
            "una nueva línea de productos",
            "Una nueva línea de productos",
        );
        check("el nuevo párrafo dice esto", "El nuevo párrafo dice esto");
        check("a new line of work", "A new line of work");
        check("the new paragraph says this", "The new paragraph says this");
    }

    #[test]
    fn literal_punctuation_words_survive_en() {
        check("a period of time passed", "A period of time passed");
        check("the period after the war", "The period after the war");
        check("she studies period drama", "She studies period drama");
        check("he had colon cancer", "He had colon cancer");
        check("use the comma here", "Use the comma here");
        check(
            "a semicolon separates clauses",
            "A semicolon separates clauses",
        );
    }

    // ---- Spoken quotes and parentheses -----------------------------------

    #[test]
    fn spoken_quotes_es() {
        check(
            "dijo abre comillas ven aquí cierra comillas",
            "Dijo «ven aquí»",
        );
        check("abre comillas hola cierra comillas", "«Hola»");
        // Punctuation dictated after the closing still hugs the quote.
        check("abre comillas hola cierra comillas punto", "«Hola».");
    }

    #[test]
    fn spoken_quotes_en() {
        check(
            "she said open quote come here close quote",
            "She said “come here”",
        );
        check("open quote hello close quote", "“Hello”");
    }

    #[test]
    fn spoken_parentheses() {
        check(
            "el informe abre paréntesis borrador cierra paréntesis está listo",
            "El informe (borrador) está listo",
        );
        check(
            "the report open parenthesis draft close parenthesis is ready",
            "The report (draft) is ready",
        );
        // Unaccented spelling, and nested pairs close in order.
        check("abre parentesis nota cierra parentesis", "(Nota)");
        check(
            "abre paréntesis uno abre paréntesis dos cierra paréntesis cierra paréntesis",
            "(Uno (dos))",
        );
    }

    #[test]
    fn closing_without_opening_stays_literal() {
        check("cierra comillas", "Cierra comillas");
        check(
            "esto cierra comillas sin abrir",
            "Esto cierra comillas sin abrir",
        );
        check("close parenthesis now", "Close parenthesis now");
        // …but a quote the ASR itself opened can be closed by voice.
        check(
            "dijo «hola cierra comillas y siguió",
            "Dijo «hola» y siguió",
        );
    }

    #[test]
    fn meta_talk_about_commands_stays_literal() {
        check(
            "la frase abre comillas es un comando",
            "La frase abre comillas es un comando",
        );
        check(
            "the phrase open quote is a command",
            "The phrase open quote is a command",
        );
        check(
            "cuando abre comillas sale una marca",
            "Cuando abre comillas sale una marca",
        );
    }

    // ---- Scratch that ------------------------------------------------------

    #[test]
    fn scratch_that_removes_the_last_sentence() {
        check("primera frase. segunda frase borra eso", "Primera frase.");
        check("primera frase. segunda frase. borra eso", "Primera frase.");
        check(
            "this is the first part. this is the second scratch that",
            "This is the first part.",
        );
        // The boundary may be one a command emitted in the same pass…
        check(
            "primera frase punto segunda frase borra eso",
            "Primera frase.",
        );
        // …or a line/paragraph break.
        check("línea uno nueva línea línea dos borra eso", "Línea uno");
        check("parte uno punto y aparte parte dos borra eso", "Parte uno");
    }

    #[test]
    fn scratch_that_is_bounded() {
        // A lone sentence is never scratched.
        check("no sé qué decir borra eso", "No sé qué decir borra eso");
        check(
            "just one sentence scratch that",
            "Just one sentence scratch that",
        );
        check("borra eso", "Borra eso");
        // Mid-text the phrase is ordinary prose.
        check(
            "primera frase. borra eso y luego seguimos",
            "Primera frase. Borra eso y luego seguimos",
        );
        // The surviving sentence keeps its own ending untouched.
        check("¿vienes mañana? mejor no borra eso", "¿Vienes mañana?");
    }

    #[test]
    fn spoken_commands_are_idempotent() {
        let once = clean_dictation("hola coma qué tal punto y aparte nuevo tema punto");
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
