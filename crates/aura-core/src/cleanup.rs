//! Deterministic cleanup of final dictation text, applied on-device to
//! the raw ASR final, before the optional LLM post-processing. The
//! dictionary corrector is not part of this stage: for dictation it runs
//! last — after any post-processing — as the pipeline's final text stage,
//! so this stage's input shapes are the ASR's own, uncorrected forms.
//!
//! Wispr Flow's cloud cleanup is always on; this is Aura's deterministic,
//! offline counterpart for the part that can be decided without a language
//! model. Every transform is deliberately conservative — it only fires
//! where the outcome is unambiguous:
//!
//! * standalone filler tokens are removed — whole words only, never
//!   parts of real words. The lists are Handy's two tiers, ported
//!   literally (piece M9): a universal tier of tokens that are not
//!   lexical words in any language the models can output, applied
//!   always, and a per-language gated tier applied only when the
//!   caller supplies language evidence — without evidence the gated
//!   tier fails closed, because the same token is a real word
//!   elsewhere (Portuguese `um` = a/an, Spanish `ha` = has). A custom
//!   filler list, when one is ever supplied, replaces both tiers;
//! * an immediately repeated word collapses (`the the` → `the`) unless the
//!   repetition is a recognised legitimate pattern: a protected set
//!   (`muy muy`, `sí sí`, `no no`, `ha ha`, `had had`, `that that`,
//!   `what it is is`) and number sequences (digits or number words —
//!   dictated codes and phone numbers repeat on purpose). Independently,
//!   a run of three or more identical words always collapses to one
//!   (Handy's stutter rule: two repetitions are respected, three are a
//!   stutter), even for words the double rule protects;
//! * a text with no alphanumeric character at all is discarded (the
//!   empty string): silence or noise must not deliver an orphan `.`;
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
//!   survives it, so it can never erase a whole dictation. A dictation
//!   that is the scratch command alone is a separate shape: the cleanup
//!   leaves it literal, and [`is_scratch_command`] reports it so the
//!   delivering surface can take back its own previous delivery.
//! * number words that compose an unambiguous quantity are rewritten as
//!   digits (see [`convert_numbers`]): ES/EN cardinal compositions of
//!   two or more words (`mil novecientos ochenta y dos` → `1982`,
//!   "one thousand two hundred" → `1200`, "twenty-three" → `23`), up
//!   through the big scales — `millón`/`millones`, `mil millones`,
//!   "million", "billion" — to just below 10¹²
//!   (`un millón trescientos cincuenta y siete mil doscientos cincuenta
//!   y uno` → `1357251`). A lone number word always stays a word
//!   (`tengo dos coches`, `hay cien personas`, `mil gracias`) — the
//!   same convention written style follows — and so does a lone
//!   coefficient-one big-scale phrase (`un millón`, "a million"),
//!   unless the Spanish `de` continuation completes its noun phrase
//!   (`un millón de euros`). A composition a guard marks as literal or
//!   partial stays untouched: thanks idioms (`dos mil gracias`,
//!   "a thousand thanks", `un millón de gracias`), decimal heads
//!   (`mil doscientos coma cinco`, "one thousand point five") and
//!   dangling compositions (`veinte treinta`). Ordinals are not
//!   cardinals and never convert. ES `billón` and EN "trillion" are
//!   names outside the compositional grammar and never convert —
//!   `billón` is the long-scale 10¹², a false friend of the EN
//!   short-scale "billion" (10⁹), so the two are deliberately not
//!   mapped onto each other.
//!
//! Spoken self-correction (`el martes, no, el jueves`) is intentionally NOT
//! handled: the same surface pattern is legitimate enumeration, ordering
//! and quoted speech, and no deterministic rule bounds its false positives.
//! Resolving it stays with the optional LLM post-processing prompt, whose
//! default already keeps only the final version of a self-correction.
//!
//! The function is pure and total: if the transforms would erase
//! everything (a dictation made only of fillers) the original text is
//! returned, so a cleanup can never turn a delivered dictation into an
//! empty insertion. The one deliberate exception is the discard above:
//! input with no alphanumeric character at all returns the empty
//! string, which the pipeline reads as "nothing was dictated".

/// Handy's universal filler tier, ported literally (MIT, from
/// `audio_toolkit/text.rs` in Handy; piece M9): tokens that are not
/// lexical words in any language the models can output, so removing
/// them cannot corrupt text regardless of the output language.
/// Anything that is a real word somewhere belongs in the gated tier.
const UNIVERSAL_FILLERS: &[&str] = &[
    "uh", "uhm", "umm", "uhh", "uhhh", "ehh", "ehm", "ahm", "hmm", "hm", "mmm", "хм", "ммм",
];

/// Handy's per-language gated filler tier, ported literally: tokens
/// only safe to remove with evidence for the output language. The
/// `es` entry is Aura's one extension — Handy ships no Spanish
/// profile, and `eh` is a pure interjection in Spanish, never a
/// lexical word: the same status Handy's `en` list gives it.
fn gated_fillers(language: &str) -> &'static [&'static str] {
    let base = language
        .split(['-', '_'])
        .next()
        .unwrap_or(language)
        .to_ascii_lowercase();
    match base.as_str() {
        "en" => &["um", "ah", "eh"],
        "de" => &["äh", "ähm"],
        "fr" => &["euh"],
        "es" => &["eh"],
        _ => &[],
    }
}

/// The filler set for one cleanup run: a custom list replaces both
/// tiers outright (an empty custom list removes nothing); otherwise
/// the universal tier plus, with language evidence, the gated tier
/// for that language. Without evidence the gated tier fails closed.
fn filler_set(language: Option<&str>, custom: Option<&[String]>) -> Vec<String> {
    if let Some(custom) = custom {
        return custom.iter().map(|w| w.to_lowercase()).collect();
    }
    let mut set: Vec<String> = UNIVERSAL_FILLERS.iter().map(|s| s.to_string()).collect();
    if let Some(language) = language {
        set.extend(gated_fillers(language).iter().map(|s| s.to_string()));
    }
    set
}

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

fn remove_fillers(tokens: &[Token], fillers: &[String]) -> Vec<Token> {
    let mut out: Vec<Token> = Vec::with_capacity(tokens.len());
    let mut i = 0;
    while i < tokens.len() {
        if let Token::Word(w) = &tokens[i]
            && fillers.iter().any(|f| f == &w.to_lowercase())
        {
            let next = tokens.get(i + 1);
            if let Some(Token::Sep(sep)) = next
                && is_light_sep(sep)
            {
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
        out.push(tokens[i].clone());
        i += 1;
    }
    out
}

fn is_all_numeric(s: &str) -> bool {
    !s.is_empty() && s.chars().all(|c| c.is_numeric())
}

/// Handy's stutter rule, ported literally (piece M9): a run of three
/// or more identical alphabetic words (case-insensitive, separated
/// only by spaces or tabs) collapses to its first instance. Two
/// repetitions are respected — that is what distinguishes this pass
/// from [`collapse_repetitions`], whose protected doubles this pass
/// deliberately overrides at three.
fn collapse_stutters(tokens: &[Token]) -> Vec<Token> {
    let mut out: Vec<Token> = Vec::with_capacity(tokens.len());
    let mut i = 0;
    while i < tokens.len() {
        let Token::Word(word) = &tokens[i] else {
            out.push(tokens[i].clone());
            i += 1;
            continue;
        };
        if !word.chars().all(|c| c.is_alphabetic()) {
            out.push(tokens[i].clone());
            i += 1;
            continue;
        }
        let lower = word.to_lowercase();
        let mut run = 1;
        let mut j = i;
        while j + 2 < tokens.len() {
            let (Token::Sep(sep), Token::Word(next)) = (&tokens[j + 1], &tokens[j + 2]) else {
                break;
            };
            if sep.is_empty() || !sep.chars().all(|c| c == ' ' || c == '\t') {
                break;
            }
            if next.to_lowercase() != lower {
                break;
            }
            run += 1;
            j += 2;
        }
        out.push(tokens[i].clone());
        if run >= 3 {
            // Skip the run's remaining words and their separators; the
            // separator after the run stays with what follows.
            i = j + 1;
        } else {
            i += 1;
        }
    }
    out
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
    /// what this layer ever sees. A dictation that is the command alone
    /// is a different shape, reported by [`is_scratch_command`] for the
    /// delivering surface to act on.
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
    if let Some(p) = &prev_word
        && cmd.block_prev.contains(&p.as_str())
    {
        return None;
    }
    let next_word = tokens[end..].iter().find_map(|t| match t {
        Token::Word(w) => Some(w.to_lowercase()),
        _ => None,
    });
    if let Some(nx) = &next_word
        && cmd.block_next.contains(&nx.as_str())
    {
        return None;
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
                if let Token::Sep(s) = t
                    && s.chars().any(|c| matches!(c, '.' | '!' | '?' | '…' | '\n'))
                {
                    bounds.push(idx);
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
        if matches!(tokens[i], Token::Word(_))
            && let Some((cmd, end)) = match_command(tokens, i)
            && let Some(next) = fire_command(
                cmd,
                tokens,
                end,
                &mut out,
                &mut open_quotes,
                &mut open_parens,
            )
        {
            i = next;
            continue;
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

/// Words that block a number conversion when they follow the phrase:
/// decimal markers (the phrase is the integer part of a spelled-out
/// decimal) and the effusive-thanks idioms.
const NUMBER_BLOCK_NEXT: &[&str] = &[
    "coma",
    "punto",
    "point", // decimal readings
    "gracias",
    "perdones",
    "disculpas",
    "thanks", // thanks idioms
];

/// ES single-token cardinals below one hundred: units, the irregular
/// teens and the fused twenties (accented and unaccented spellings).
/// Zero is deliberately absent: it never composes (`mil cero` is not a
/// quantity), so it can only ever be a literal word.
fn es_small(w: &str) -> Option<u32> {
    Some(match w {
        "uno" | "una" => 1,
        "dos" => 2,
        "tres" => 3,
        "cuatro" => 4,
        "cinco" => 5,
        "seis" => 6,
        "siete" => 7,
        "ocho" => 8,
        "nueve" => 9,
        "diez" => 10,
        "once" => 11,
        "doce" => 12,
        "trece" => 13,
        "catorce" => 14,
        "quince" => 15,
        "dieciséis" | "dieciseis" => 16,
        "diecisiete" => 17,
        "dieciocho" => 18,
        "diecinueve" => 19,
        "veinte" => 20,
        "veintiuno" | "veintiuna" | "veintiún" | "veintiun" => 21,
        "veintidós" | "veintidos" => 22,
        "veintitrés" | "veintitres" => 23,
        "veinticuatro" => 24,
        "veinticinco" => 25,
        "veintiséis" | "veintiseis" => 26,
        "veintisiete" => 27,
        "veintiocho" => 28,
        "veintinueve" => 29,
        _ => return None,
    })
}

/// ES round tens: complete on their own and the only heads that take
/// the `y` connector (`treinta y cinco`).
fn es_tens(w: &str) -> Option<u32> {
    Some(match w {
        "treinta" => 30,
        "cuarenta" => 40,
        "cincuenta" => 50,
        "sesenta" => 60,
        "setenta" => 70,
        "ochenta" => 80,
        "noventa" => 90,
        _ => return None,
    })
}

/// ES hundred words: (value, complete). `cien` is complete — no tail may
/// follow inside its group; `ciento` requires a tail; the rest take an
/// optional tail.
fn es_hundred(w: &str) -> Option<(u32, bool)> {
    Some(match w {
        "cien" => (100, true),
        "ciento" => (100, false),
        "doscientos" | "doscientas" => (200, false),
        "trescientos" | "trescientas" => (300, false),
        "cuatrocientos" | "cuatrocientas" => (400, false),
        "quinientos" | "quinientas" => (500, false),
        "seiscientos" | "seiscientas" => (600, false),
        "setecientos" | "setecientas" => (700, false),
        "ochocientos" | "ochocientas" => (800, false),
        "novecientos" | "novecientas" => (900, false),
        _ => return None,
    })
}

fn es_unit(w: &str) -> Option<u32> {
    es_small(w).filter(|v| *v < 10)
}

/// Parses an ES tail (1–99) at word `i`: a single small cardinal, or a
/// round ten joined by `y` to a unit. Returns (value, end word index).
fn parse_es_tail(words: &[String], i: usize) -> Option<(u32, usize)> {
    let w = words.get(i)?.as_str();
    if let Some(t) = es_tens(w) {
        if words.get(i + 1).map(String::as_str) == Some("y")
            && let Some(u) = words.get(i + 2).and_then(|n| es_unit(n))
        {
            return Some((t + u, i + 3));
        }
        return Some((t, i + 1));
    }
    es_small(w).map(|v| (v, i + 1))
}

/// Parses an ES group (1–999) at word `i`: an optional hundred part
/// plus an optional tail, or a tail alone.
fn parse_es_group(words: &[String], i: usize) -> Option<(u32, usize)> {
    if let Some((h, complete)) = es_hundred(words.get(i)?.as_str()) {
        if complete {
            return Some((h, i + 1)); // cien: no tail may follow
        }
        if words[i] == "ciento" {
            let (t, end) = parse_es_tail(words, i + 1)?;
            return Some((h + t, end));
        }
        if let Some((t, end)) = parse_es_tail(words, i + 1) {
            return Some((h + t, end));
        }
        return Some((h, i + 1));
    }
    parse_es_tail(words, i)
}

/// Parses an ES sub-million cardinal at word `i`: a group, optionally
/// acting as the multiplier of `mil`, plus an optional remainder group
/// (`dos mil quinientos` → 2500). At most 999 999.
fn parse_es_thousands(words: &[String], i: usize) -> Option<(u32, usize)> {
    let g1 = parse_es_group(words, i);
    let after_g1 = g1.map(|(_, e)| e).unwrap_or(i);
    if words.get(after_g1).map(String::as_str) == Some("mil") {
        let mult = g1.map(|(v, _)| v).unwrap_or(1);
        let mut total = mult * 1000;
        let mut end = after_g1 + 1;
        if let Some((g2, e2)) = parse_es_group(words, end) {
            total += g2;
            end = e2;
        }
        return (total <= 999_999).then_some((total, end));
    }
    g1
}

/// Parses an ES millions segment at word `i`: a sub-million coefficient
/// plus `millón` (coefficient one only — spelled `un millón`, or the
/// bare unit) or `millones` (coefficient two or more). Returns
/// (segment value, end word index, coefficient). `mil millones` (10⁹)
/// needs no segment of its own: it is this segment with coefficient
/// 1000, and a coefficient that itself ends in `mil`
/// (`trescientos mil millones`) lands on the same value whichever way
/// it is bracketed, because (a × 1000) × 10⁶ = a × (1000 × 10⁶).
fn parse_es_millions(words: &[String], i: usize) -> Option<(u64, usize, u64)> {
    if words.get(i).map(String::as_str) == Some("un")
        && words.get(i + 1).map(String::as_str) == Some("millón")
    {
        return Some((1_000_000, i + 2, 1));
    }
    let (coeff, after) = parse_es_thousands(words, i)?;
    match words.get(after).map(String::as_str) {
        Some("millón") if coeff == 1 => Some((1_000_000, after + 1, 1)),
        Some("millones") if coeff > 1 => Some((coeff as u64 * 1_000_000, after + 1, coeff as u64)),
        _ => None,
    }
}

/// Parses a full ES cardinal at word `i`: descending scale groups — a
/// millions segment (whose `mil millones` readings reach 10⁹), then a
/// sub-million remainder — for a total below 10¹². Also reports
/// whether the composition is a LONE coefficient-one big-scale phrase
/// (`un millón` with nothing after it in the composition): those
/// follow the lone-number-word rule and stay words unless a `de`
/// continuation completes them (see [`convert_numbers`]).
fn parse_es(words: &[String], i: usize) -> Option<(u64, usize, bool)> {
    let mut total: u64 = 0;
    let mut pos = i;
    let mut lone = false;
    if let Some((v, e, coeff)) = parse_es_millions(words, pos) {
        total += v;
        pos = e;
        lone = coeff == 1;
    }
    if let Some((v, e)) = parse_es_thousands(words, pos) {
        total += v as u64;
        pos = e;
        lone = false;
    }
    if pos == i || total >= 1_000_000_000_000 {
        return None;
    }
    Some((total, pos, lone))
}

/// EN single-token cardinals from one to nineteen.
fn en_small(w: &str) -> Option<u32> {
    Some(match w {
        "one" => 1,
        "two" => 2,
        "three" => 3,
        "four" => 4,
        "five" => 5,
        "six" => 6,
        "seven" => 7,
        "eight" => 8,
        "nine" => 9,
        "ten" => 10,
        "eleven" => 11,
        "twelve" => 12,
        "thirteen" => 13,
        "fourteen" => 14,
        "fifteen" => 15,
        "sixteen" => 16,
        "seventeen" => 17,
        "eighteen" => 18,
        "nineteen" => 19,
        _ => return None,
    })
}

fn en_unit(w: &str) -> Option<u32> {
    en_small(w).filter(|v| *v < 10)
}

/// EN round tens: complete on their own, or joined (space or hyphen) to
/// a unit (`twenty three`, "twenty-three").
fn en_tens(w: &str) -> Option<u32> {
    Some(match w {
        "twenty" => 20,
        "thirty" => 30,
        "forty" => 40,
        "fifty" => 50,
        "sixty" => 60,
        "seventy" => 70,
        "eighty" => 80,
        "ninety" => 90,
        _ => return None,
    })
}

/// Parses an EN tail (1–99) at word `i`.
fn parse_en_tail(words: &[String], i: usize) -> Option<(u32, usize)> {
    let w = words.get(i)?.as_str();
    if let Some(t) = en_tens(w) {
        if let Some(u) = words.get(i + 1).and_then(|n| en_unit(n)) {
            return Some((t + u, i + 2));
        }
        return Some((t, i + 1));
    }
    en_small(w).map(|v| (v, i + 1))
}

/// Parses an EN group (1–999) at word `i`: `[unit|a] hundred` with an
/// optional tail (with or without the British `and`), or a tail alone.
fn parse_en_group(words: &[String], i: usize) -> Option<(u32, usize)> {
    let mult = if words.get(i + 1).map(String::as_str) == Some("hundred") {
        if words[i] == "a" {
            Some(1)
        } else {
            en_unit(&words[i])
        }
    } else {
        None
    };
    if let Some(m) = mult {
        let base = m * 100;
        if words.get(i + 2).map(String::as_str) == Some("and")
            && let Some((t, e)) = parse_en_tail(words, i + 3)
        {
            return Some((base + t, e));
        }
        if let Some((t, e)) = parse_en_tail(words, i + 2) {
            return Some((base + t, e));
        }
        return Some((base, i + 2));
    }
    parse_en_tail(words, i)
}

/// What may follow `thousand`: a full group, or `and` plus a sub-hundred
/// tail ("one thousand and five").
fn parse_en_after_thousand(words: &[String], j: usize) -> Option<(u32, usize)> {
    if words.get(j).map(String::as_str) == Some("and")
        && let Some((t, e)) = parse_en_tail(words, j + 1)
    {
        return Some((t, e));
    }
    parse_en_group(words, j)
}

/// Parses an EN sub-million cardinal at word `i`, mirroring
/// [`parse_es_thousands`]: `[group] thousand [group]`, with
/// `a thousand` as multiplier one. At most 999 999.
fn parse_en_thousands(words: &[String], i: usize) -> Option<(u32, usize)> {
    if words.get(i).map(String::as_str) == Some("a")
        && words.get(i + 1).map(String::as_str) == Some("thousand")
    {
        let mut total = 1000;
        let mut end = i + 2;
        if let Some((g, e)) = parse_en_after_thousand(words, end) {
            total += g;
            end = e;
        }
        return Some((total, end));
    }
    let g1 = parse_en_group(words, i);
    let after_g1 = g1.map(|(_, e)| e).unwrap_or(i);
    if words.get(after_g1).map(String::as_str) == Some("thousand") {
        let mult = g1.map(|(v, _)| v).unwrap_or(1);
        let mut total = mult * 1000;
        let mut end = after_g1 + 1;
        if let Some((g, e)) = parse_en_after_thousand(words, end) {
            total += g;
            end = e;
        }
        return (total <= 999_999).then_some((total, end));
    }
    g1
}

/// Parses an EN big-scale segment at word `i`: a sub-million
/// coefficient (or the determiner `a`, paralleling `a thousand`) plus
/// the scale word. Returns (segment value, end word index,
/// coefficient).
fn parse_en_scale(
    words: &[String],
    i: usize,
    scale_word: &str,
    scale: u64,
) -> Option<(u64, usize, u64)> {
    if words.get(i).map(String::as_str) == Some("a")
        && words.get(i + 1).map(String::as_str) == Some(scale_word)
    {
        return Some((scale, i + 2, 1));
    }
    let (coeff, after) = parse_en_thousands(words, i)?;
    if words.get(after).map(String::as_str) == Some(scale_word) {
        return Some((coeff as u64 * scale, after + 1, coeff as u64));
    }
    None
}

/// Parses a full EN cardinal at word `i`, mirroring [`parse_es`]:
/// descending scale groups — `[coeff] billion`, `[coeff] million`,
/// then a sub-million remainder — for a total below 10¹² (a
/// coefficient that would reach 10¹², `one thousand billion`, is a
/// trillion spelled the long way and stays literal). Also reports
/// whether the composition is a LONE coefficient-one big-scale phrase
/// ("a million" with nothing after it in the composition).
fn parse_en(words: &[String], i: usize) -> Option<(u64, usize, bool)> {
    let mut total: u64 = 0;
    let mut pos = i;
    let mut groups = 0usize;
    let mut lone = false;
    if let Some((v, e, coeff)) = parse_en_scale(words, pos, "billion", 1_000_000_000) {
        total += v;
        pos = e;
        groups += 1;
        lone = coeff == 1;
    }
    if let Some((v, e, coeff)) = parse_en_scale(words, pos, "million", 1_000_000) {
        total += v;
        pos = e;
        groups += 1;
        lone = groups == 1 && coeff == 1;
    }
    if let Some((v, e)) = parse_en_thousands(words, pos) {
        total += v as u64;
        pos = e;
        lone = false;
    }
    if pos == i || total >= 1_000_000_000_000 {
        return None;
    }
    Some((total, pos, lone))
}

/// Any cardinal word of either language (including the non-composing
/// zero and the bare scales): used by the guards, where a neighbouring
/// cardinal means the candidate phrase is a fragment of a larger or
/// malformed composition and must stay literal. `billón` / "billon" /
/// "trillion" are listed so neighbouring fragments stay guarded, but
/// they never compose: ES `billón` is the long-scale 10¹² and EN
/// "trillion" is out of range — named numbers, not grammar (and
/// `billón` is a false friend of the EN short-scale "billion", 10⁹,
/// which does compose).
fn is_cardinal_word(w: &str) -> bool {
    es_small(w).is_some()
        || es_tens(w).is_some()
        || es_hundred(w).is_some()
        || w == "mil"
        || w == "millón"
        || w == "millones"
        || w == "billón"
        || w == "billon"
        || w == "cero"
        || en_small(w).is_some()
        || en_tens(w).is_some()
        || w == "hundred"
        || w == "thousand"
        || w == "million"
        || w == "billion"
        || w == "trillion"
        || w == "zero"
}

fn is_connector(w: &str) -> bool {
    w == "y" || w == "and"
}

/// The separator run between two phrase words must be plain whitespace
/// or a single hyphen ("twenty-three"); punctuation or a line break
/// ends the quantity reading.
fn joiner_ok(tokens: &[Token], from: usize, to: usize) -> bool {
    let mut joined = String::new();
    for t in &tokens[from + 1..to] {
        match t {
            Token::Sep(s) => joined.push_str(s),
            Token::Word(_) => return false,
        }
    }
    !joined.is_empty() && (joined.chars().all(|c| c == ' ' || c == '\t') || joined == "-")
}

/// Decides whether the parsed phrase spanning word indices
/// `start..end` may be rewritten as digits. Every guard is a way the
/// phrase could be literal, partial or ambiguous; any doubt keeps the
/// words.
fn number_span_ok(
    tokens: &[Token],
    word_pos: &[usize],
    words: &[String],
    start: usize,
    end: usize,
) -> bool {
    // Only compositions convert: a lone number word stays a word.
    if end - start < 2 {
        return false;
    }
    for k in start..end - 1 {
        if !joiner_ok(tokens, word_pos[k], word_pos[k + 1]) {
            return false;
        }
    }
    if start > 0 {
        let prev = words[start - 1].as_str();
        // The scan starts phrases at their first word, so a cardinal (or
        // a connector hanging off one) right before means this candidate
        // is the tail of a composition that did not parse as a whole.
        if is_cardinal_word(prev) {
            return false;
        }
        if is_connector(prev) && start > 1 && is_cardinal_word(&words[start - 2]) {
            return false;
        }
    }
    if end < words.len() {
        let next = words[end].as_str();
        if NUMBER_BLOCK_NEXT.contains(&next) || is_cardinal_word(next) {
            return false;
        }
        if is_connector(next) && end + 1 < words.len() && is_cardinal_word(&words[end + 1]) {
            return false;
        }
        // A big-scale phrase starting right after the candidate means
        // the candidate is a fragment of a larger composition that did
        // not parse as a whole (`trescientos cinco un millón`).
        if (next == "un" && words.get(end + 1).map(String::as_str) == Some("millón"))
            || (next == "a"
                && matches!(
                    words.get(end + 1).map(String::as_str),
                    Some("million") | Some("billion")
                ))
        {
            return false;
        }
        // An idiom head behind the Spanish `de` continuation blocks the
        // phrase just as it does directly after it
        // (`un millón de gracias`, `dos millones de veces`).
        if next == "de"
            && let Some(after_de) = words.get(end + 1).map(String::as_str)
            && (NUMBER_BLOCK_NEXT.contains(&after_de) || after_de == "veces")
        {
            return false;
        }
        // Hyperbole with a spelled-out round scale: "dos mil veces",
        // "a thousand times", "dos millones de veces" — the count is
        // rhetoric, not a quantity.
        let last = words[end - 1].as_str();
        if (matches!(last, "mil" | "millón" | "millones") && next == "veces")
            || (matches!(last, "thousand" | "million" | "billion") && next == "times")
        {
            return false;
        }
    }
    true
}

/// A LONE coefficient-one big-scale phrase (`un millón`, "a million")
/// only converts when the Spanish `de` continuation completes its noun
/// phrase (`un millón de euros`): the word after `de` must be an
/// ordinary noun — an idiom head, a hyperbole marker or another
/// cardinal leaves the whole phrase literal.
fn lone_scale_ok(words: &[String], end: usize) -> bool {
    if words.get(end).map(String::as_str) != Some("de") {
        return false;
    }
    match words.get(end + 1).map(String::as_str) {
        Some(w) => !NUMBER_BLOCK_NEXT.contains(&w) && !is_cardinal_word(w) && w != "veces",
        None => false,
    }
}

/// Rewrites unambiguous ES/EN cardinal compositions as digits (see the
/// module docs). Runs after [`resolve_commands`], so spoken-command
/// phrases (`dos puntos`, `punto y coma`) have already claimed their
/// words and only the surviving literal text is considered.
fn convert_numbers(tokens: &[Token]) -> Vec<Token> {
    let mut word_pos: Vec<usize> = Vec::new();
    let mut words: Vec<String> = Vec::new();
    for (idx, t) in tokens.iter().enumerate() {
        if let Token::Word(w) = t {
            word_pos.push(idx);
            words.push(w.to_lowercase());
        }
    }
    if words.is_empty() {
        return tokens.to_vec();
    }
    // (first word index, end word index exclusive, value)
    let mut spans: Vec<(usize, usize, u64)> = Vec::new();
    let mut p = 0;
    while p < words.len() {
        let parsed = parse_es(&words, p).or_else(|| parse_en(&words, p));
        match parsed {
            Some((value, end, lone))
                if number_span_ok(tokens, &word_pos, &words, p, end)
                    && (!lone || lone_scale_ok(&words, end)) =>
            {
                spans.push((p, end, value));
                p = end;
            }
            _ => p += 1,
        }
    }
    if spans.is_empty() {
        return tokens.to_vec();
    }
    let mut out: Vec<Token> = Vec::with_capacity(tokens.len());
    let mut ti = 0;
    let mut sp = 0;
    while ti < tokens.len() {
        if sp < spans.len() && word_pos[spans[sp].0] == ti {
            let (_, e, v) = spans[sp];
            out.push(Token::Word(v.to_string()));
            ti = word_pos[e - 1] + 1;
            sp += 1;
        } else {
            out.push(tokens[ti].clone());
            ti += 1;
        }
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

/// Whether `text` is, in its entirety, the scratch command (`borra eso`
/// / "scratch that") and nothing else.
///
/// The cleanup itself never acts on this shape: a lone sentence is never
/// scratched (see [`CommandKind::Scratch`]), because this layer only
/// sees the text being cleaned — erasing it would break the never-erase
/// invariant of [`clean_dictation`]. A dictation that IS the command is
/// instead a signal for the delivering surface, which owns the text a
/// previous dictation already inserted and is the only layer that can
/// take it back. This detector is that signal's source: it runs the
/// same front of the pipeline (tokenize, filler removal) and matches
/// against the same command table, so the phrase set can never drift
/// from the intra-text command's.
///
/// Separators anywhere around or between the phrase's words are ignored
/// — the ASR's own punctuation for the utterance (a trailing period, a
/// leading "¿") does not make the command literal. Any other word in
/// the text does: "no sé qué decir borra eso" is prose, not a command.
pub fn is_scratch_command(text: &str) -> bool {
    if text.trim().is_empty() {
        return false;
    }
    // Detection only: the universal tier plus the short gated tokens,
    // so a filler before the command never hides it. A false positive
    // is bounded by the exact-phrase match below.
    let mut fillers = filler_set(None, None);
    fillers.extend(["um", "ah", "eh"].iter().map(|s| s.to_string()));
    let tokens = remove_fillers(&tokenize(text), &fillers);
    let words: Vec<String> = tokens
        .iter()
        .filter_map(|t| match t {
            Token::Word(w) => Some(w.to_lowercase()),
            Token::Sep(_) => None,
        })
        .collect();
    COMMANDS.iter().any(|cmd| {
        cmd.kind == CommandKind::Scratch
            && cmd.phrases.iter().any(|phrase| {
                phrase.len() == words.len()
                    && phrase
                        .iter()
                        .zip(&words)
                        .all(|(want, got)| *want == got.as_str())
            })
    })
}

/// Cleans one final dictation text. See the module docs for the exact,
/// deliberately conservative contract. `language` is the caller's
/// evidence for the output language (the engine's effective language:
/// a pinned model language or the device-language fallback); `None`
/// fails the gated filler tier closed.
pub fn clean_dictation(text: &str, language: Option<&str>) -> String {
    clean_dictation_with(text, language, None)
}

/// [`clean_dictation`] with a custom filler list: when `custom` is
/// `Some`, it replaces both built-in tiers outright (Handy's rule);
/// an empty list removes no fillers. No surface supplies one today —
/// the seam is the ported contract, wired when a setting exists.
pub fn clean_dictation_with(
    text: &str,
    language: Option<&str>,
    custom: Option<&[String]>,
) -> String {
    if !text.chars().any(|c| c.is_alphanumeric()) {
        // Silence or noise: nothing to deliver, not even punctuation.
        return String::new();
    }
    let tokens = remove_fillers(&tokenize(text), &filler_set(language, custom));
    let tokens = collapse_stutters(&tokens);
    let tokens = collapse_repetitions(&tokens);
    let tokens = resolve_commands(&tokens);
    let tokens = convert_numbers(&tokens);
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
    use super::{clean_dictation, clean_dictation_with, is_scratch_command};

    fn check(input: &str, expected: &str) {
        assert_eq!(
            clean_dictation(input, Some("en")),
            expected,
            "input: {input:?}"
        );
    }

    fn check_lang(input: &str, expected: &str, language: Option<&str>) {
        assert_eq!(
            clean_dictation(input, language),
            expected,
            "input: {input:?}"
        );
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
        check_lang(
            "eh, quiero mmm el el informe",
            "Quiero el informe",
            Some("es"),
        );
    }

    // ---- M9: Handy's two tiers, evidence and stutters ----------------

    #[test]
    fn universal_tier_needs_no_evidence() {
        check_lang("uh, creo que uhm vale", "Creo que vale", None);
        check_lang("hmm, let me think", "Let me think", None);
    }

    #[test]
    fn gated_tier_fails_closed_without_evidence() {
        // `um` and `eh` are gated: with no language evidence they are
        // real words somewhere and survive untouched.
        check_lang("um, I think so", "Um, I think so", None);
        check_lang("eh, no sé", "Eh, no sé", None);
    }

    #[test]
    fn gated_tiers_follow_the_language() {
        check_lang("äh, ich glaube ähm ja", "Ich glaube ja", Some("de"));
        check_lang("euh, je pense", "Je pense", Some("fr-FR"));
        // Spanish `ha` is a verb form, never a filler (Handy's rule).
        check_lang("ha venido eh hoy", "Ha venido hoy", Some("es"));
    }

    #[test]
    fn removed_sentence_filler_hands_its_capital_on() {
        // Handy's case: "Um, so I think" -> "So I think".
        check("um, so I think", "So I think");
    }

    #[test]
    fn stutters_collapse_at_three_repetitions() {
        check_lang("estoy muy muy muy cansado", "Estoy muy cansado", Some("es"));
        check("the the the plan", "The plan");
        check("one one one", "One");
        // Handy's rule has no laughter exception: a protected double
        // at three collapses like any other stutter.
        check("ha ha ha", "Ha");
        // Two repetitions stay respected.
        check_lang("muy muy cansado", "Muy muy cansado", Some("es"));
    }

    #[test]
    fn text_without_alphanumerics_is_discarded() {
        check_lang("...", "", Some("es"));
        check_lang("—", "", None);
        check_lang("   ", "", None);
    }

    #[test]
    fn custom_filler_list_replaces_both_tiers() {
        let custom = vec!["xyz".to_string()];
        assert_eq!(
            clean_dictation_with("xyz uh vale", Some("es"), Some(&custom)),
            "Uh vale"
        );
        let none: Vec<String> = Vec::new();
        assert_eq!(
            clean_dictation_with("uh vale", Some("es"), Some(&none)),
            "Uh vale"
        );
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
        // Whitespace-only has no alphanumeric character: discarded
        // like any other no-content input (M9).
        check("   ", "");
    }

    #[test]
    fn clean_text_is_unchanged_and_idempotent() {
        check("The plan is ready.", "The plan is ready.");
        check("¿Cómo estás? Muy bien.", "¿Cómo estás? Muy bien.");
        let once = clean_dictation("um, the the plan , is ready . eh, vale", Some("en"));
        assert_eq!(clean_dictation(&once, Some("es")), once);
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
    fn scratch_command_detector_accepts_the_lone_command() {
        assert!(is_scratch_command("borra eso"));
        assert!(is_scratch_command("scratch that"));
        // The ASR's own casing and punctuation for the utterance do not
        // make the command literal.
        assert!(is_scratch_command("Borra eso."));
        assert!(is_scratch_command("¿borra eso?"));
        assert!(is_scratch_command("Scratch that!"));
        // A standalone filler in front is stripped by the same stage
        // that strips it before commands resolve.
        assert!(is_scratch_command("eh, borra eso"));
        assert!(is_scratch_command("um scratch that"));
    }

    #[test]
    fn scratch_command_detector_rejects_everything_else() {
        assert!(!is_scratch_command(""));
        assert!(!is_scratch_command("   "));
        assert!(!is_scratch_command("borra"));
        assert!(!is_scratch_command("eso"));
        // Any real content around the phrase makes it prose.
        assert!(!is_scratch_command("no sé qué decir borra eso"));
        assert!(!is_scratch_command("primera frase. borra eso"));
        assert!(!is_scratch_command("borra eso y luego seguimos"));
        assert!(!is_scratch_command("quiero que borra eso quede escrito"));
        // Near-misses are not the command.
        assert!(!is_scratch_command("borra esa"));
        assert!(!is_scratch_command("borra eso eso"));
        assert!(!is_scratch_command("scratch this"));
    }

    #[test]
    fn spoken_commands_are_idempotent() {
        let once = clean_dictation(
            "hola coma qué tal punto y aparte nuevo tema punto",
            Some("es"),
        );
        assert_eq!(clean_dictation(&once, Some("es")), once);
    }

    // ---- Number words → digits ------------------------------------------

    #[test]
    fn number_compositions_convert_es() {
        check(
            "ciento veinticinco personas vinieron",
            "125 personas vinieron",
        );
        check(
            "estamos en el año mil novecientos ochenta y dos",
            "Estamos en el año 1982",
        );
        // The maintainer's original case, verbatim.
        check("mil novecientos ochenta y cuatro", "1984");
        check("cuesta dos mil quinientos euros", "Cuesta 2500 euros");
        check("vinieron treinta y cinco personas", "Vinieron 35 personas");
        check("había doscientos cinco asistentes", "Había 205 asistentes");
        check(
            "una ciudad de cien mil habitantes",
            "Una ciudad de 100000 habitantes",
        );
        check("página novecientos noventa y nueve", "Página 999");
        check("estamos en dos mil veinticuatro", "Estamos en 2024");
        check("el año dos mil", "El año 2000");
        check("cuesta mil doscientos euros", "Cuesta 1200 euros");
        check("hay veinte mil personas aquí", "Hay 20000 personas aquí");
        check("había ciento una personas", "Había 101 personas");
        // Unaccented ASR spelling of the teen.
        check("el año mil dieciseis", "El año 1016");
    }

    #[test]
    fn number_compositions_convert_en() {
        check("twenty-three people came", "23 people came");
        check(
            "it costs one thousand two hundred dollars",
            "It costs 1200 dollars",
        );
        check("one hundred and five pages", "105 pages");
        check("one hundred five pages", "105 pages");
        check("in two thousand twenty-four we trust", "In 2024 we trust");
        check("three hundred sixty-five days", "365 days");
        check("a hundred and fifty people came", "150 people came");
        check("two hundred thousand people", "200000 people");
    }

    #[test]
    fn number_millions_convert_es() {
        // The maintainer's pinned example, verbatim: a full descending
        // composition across every scale.
        check(
            "un millón trescientos cincuenta y siete mil doscientos cincuenta y uno",
            "1357251",
        );
        check(
            "el premio es un millón trescientos cincuenta y siete mil doscientos cincuenta y uno",
            "El premio es 1357251",
        );
        // Each scale with a tail.
        check(
            "hay tres millones quinientas mil personas",
            "Hay 3500000 personas",
        );
        check("dos millones quinientos mil euros", "2500000 euros");
        check("un millón mil habitantes", "1001000 habitantes");
        check("dos mil millones quinientos mil euros", "2000500000 euros");
        // `mil millones` is the millions segment with coefficient 1000,
        // and a coefficient that itself ends in `mil` reaches < 10⁶.
        check("mil millones de personas", "1000000000 de personas");
        check("trescientos mil millones de euros", "300000000000 de euros");
        // The top of the range: coefficient 999 999 at the millions
        // scale, with and without a remainder.
        check(
            "novecientos noventa y nueve mil novecientos noventa y nueve millones",
            "999999000000",
        );
        check(
            "novecientos noventa y nueve mil novecientos noventa y nueve millones novecientos noventa y nueve",
            "999999000999",
        );
        // The `de` continuation completes the noun phrase: the quantity
        // converts and the noun stays (`de` is outside the span).
        check("cuesta dos millones de euros", "Cuesta 2000000 de euros");
        check("cuesta un millón de euros", "Cuesta 1000000 de euros");
    }

    #[test]
    fn number_millions_convert_en() {
        // The EN mirror of the maintainer's pinned example.
        check(
            "one million three hundred fifty-seven thousand two hundred fifty-one",
            "1357251",
        );
        check(
            "two billion three hundred million people",
            "2300000000 people",
        );
        check(
            "five million two hundred thousand dollars",
            "5200000 dollars",
        );
        check("it costs two million dollars", "It costs 2000000 dollars");
        check("one hundred and five million people", "105000000 people");
        check("a million two hundred thousand people", "1200000 people");
    }

    #[test]
    fn number_big_scales_stay_words_when_lone_or_idiomatic() {
        // A lone coefficient-one big-scale phrase follows the
        // lone-number-word rule, exactly like `mil` alone.
        check("tengo un millón", "Tengo un millón");
        check("cuesta un millón", "Cuesta un millón");
        check("I have a million", "I have a million");
        check("it is one in a million", "It is one in a million");
        // Thanks idioms at the new scales, with and without `de`.
        check(
            "un millón de gracias por todo",
            "Un millón de gracias por todo",
        );
        check(
            "millones de gracias por todo",
            "Millones de gracias por todo",
        );
        check("un millón de perdones", "Un millón de perdones");
        check(
            "a million thanks for everything",
            "A million thanks for everything",
        );
        // Hyperbole at the new scales.
        check(
            "te lo dije dos millones de veces",
            "Te lo dije dos millones de veces",
        );
        check("a million times I told you", "A million times I told you");
        // Named numbers outside the grammar: ES `billón` is the
        // long-scale 10¹² (a false friend of "billion"), and
        // "trillion" is out of range.
        check("cuesta un billón de euros", "Cuesta un billón de euros");
        check(
            "it costs one trillion dollars",
            "It costs one trillion dollars",
        );
        // At or past the ceiling: a trillion spelled the long way.
        check(
            "three hundred thousand billion dollars",
            "Three hundred thousand billion dollars",
        );
    }

    #[test]
    fn number_big_scale_partials_stay_words() {
        // Scales must descend: a repeated or ascending scale leaves
        // the whole phrase literal.
        check(
            "dos millones tres mil millones",
            "Dos millones tres mil millones",
        );
        check("three million two billion", "Three million two billion");
        check(
            "dos mil millones tres millones",
            "Dos mil millones tres millones",
        );
        // A composition that breaks off mid-scale is partial.
        check(
            "un millón trescientos mil millones",
            "Un millón trescientos mil millones",
        );
        check("trescientos cinco un millón", "Trescientos cinco un millón");
    }

    #[test]
    fn number_conversion_leaves_digits_and_surroundings_untouched() {
        check(
            "tengo 25 años y treinta y cinco días",
            "Tengo 25 años y 35 días",
        );
        let once = clean_dictation("mil novecientos ochenta y dos", Some("es"));
        assert_eq!(clean_dictation(&once, Some("es")), once);
    }

    #[test]
    fn lone_number_words_stay_words() {
        // One-word quantities follow written style and stay words; this
        // is also what keeps the idioms below safe without a blocklist.
        check("tengo dos coches", "Tengo dos coches");
        check("hay cien personas", "Hay cien personas");
        check("había doscientos asistentes", "Había doscientos asistentes");
        check("el capítulo uno termina", "El capítulo uno termina");
        check("mil gracias por todo", "Mil gracias por todo");
        check("te doy mil gracias", "Te doy mil gracias");
        check("una vez más", "Una vez más");
        check("cien por cien natural", "Cien por cien natural");
        check("las mil y una noches", "Las mil y una noches");
    }

    #[test]
    fn number_idioms_and_partials_stay_words() {
        // Thanks idioms with a composed round thousand stay rhetoric.
        check(
            "dos mil gracias por el aviso",
            "Dos mil gracias por el aviso",
        );
        check(
            "a thousand thanks for everything",
            "A thousand thanks for everything",
        );
        check("one thousand thanks", "One thousand thanks");
        check("dos mil veces te lo dije", "Dos mil veces te lo dije");
        check("a thousand times I told you", "A thousand times I told you");
        // Dangling or doubled compositions are partial: nothing converts.
        check("veinte treinta personas", "Veinte treinta personas");
        check("dos mil mil", "Dos mil mil");
        check("mil doscientos trescientos", "Mil doscientos trescientos");
        check(
            "treinta y cinco y seis personas",
            "Treinta y cinco y seis personas",
        );
        // A dictated sequence keeps its words (and its repetition).
        check("dos dos cuatro", "Dos dos cuatro");
    }

    #[test]
    fn number_decimal_heads_stay_words() {
        // The comma command already fired, leaving ", cinco" behind; the
        // cardinal that follows blocks the head's conversion, so the
        // spelled-out decimal is not corrupted into "1200, cinco".
        check("mil doscientos coma cinco", "Mil doscientos, cinco");
        check("one thousand point five", "One thousand point five");
    }

    #[test]
    fn ordinals_never_convert() {
        check("en primer lugar quedó", "En primer lugar quedó");
        check("llegó en tercer lugar", "Llegó en tercer lugar");
        check("the first time we met", "The first time we met");
    }

    #[test]
    fn number_conversion_respects_the_dos_puntos_boundary() {
        // The colon command claimed "dos puntos" nowhere here (it was
        // blocked as a literal), and a lone "dos" stays a word — the
        // existing literal battery is untouched. A composed quantity in
        // the same spot IS a quantity and converts, without ever
        // becoming a colon.
        check(
            "le dieron dos puntos de sutura",
            "Le dieron dos puntos de sutura",
        );
        check(
            "le dieron treinta y cinco puntos de sutura",
            "Le dieron 35 puntos de sutura",
        );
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
