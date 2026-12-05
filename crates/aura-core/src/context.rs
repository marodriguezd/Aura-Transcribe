use std::collections::HashMap;

pub const DEFAULT_MAX_EPHEMERAL_TERMS: usize = 32;

const MAX_URL_LEN: usize = 48;

const SURROUNDING_PUNCT: &[char] = &[
    '.', ',', ';', ':', '!', '?', '¡', '¿', '(', ')', '[', ']', '{', '}', '"', '\'', '«', '»', '…',
];

#[derive(Clone, Debug)]
struct Candidate {
    term: String,
    is_technical: bool,
    pos: usize,
}

pub fn extract_ephemeral_terms(context: &str, max_terms: usize) -> Vec<String> {
    if max_terms == 0 || context.trim().is_empty() {
        return Vec::new();
    }

    let mut dedup: HashMap<String, Candidate> = HashMap::new();
    let mut at_sentence_start = true;
    let mut token_pos: usize = 0;

    let mut chars = context.char_indices().peekable();
    while let Some(&(start_byte, ch)) = chars.peek() {
        if ch.is_whitespace() {
            if ch == '\n' || ch == '\r' {
                at_sentence_start = true;
            }
            chars.next();
            continue;
        }

        let mut end_byte = start_byte + ch.len_utf8();
        chars.next();
        while let Some(&(idx, c)) = chars.peek() {
            if c.is_whitespace() {
                break;
            }
            end_byte = idx + c.len_utf8();
            chars.next();
        }

        let raw_token = &context[start_byte..end_byte];
        let starts_with_inverted_punct = raw_token.starts_with('¡') || raw_token.starts_with('¿');
        let token_sentence_start = at_sentence_start || starts_with_inverted_punct;
        let ends_sentence = token_ends_sentence(raw_token);

        let cleaned = strip_surrounding_punct(raw_token);
        if !cleaned.is_empty() && !is_ignored_noise(cleaned) {
            if let Some(is_technical) = classify_token(cleaned, token_sentence_start) {
                let key = cleaned.to_lowercase();
                let new_cand = Candidate {
                    term: cleaned.to_string(),
                    is_technical,
                    pos: token_pos,
                };
                match dedup.get_mut(&key) {
                    Some(existing) => {
                        if (new_cand.is_technical && !existing.is_technical)
                            || (new_cand.is_technical == existing.is_technical)
                        {
                            *existing = new_cand;
                        } else {
                            existing.pos = token_pos;
                        }
                    }
                    None => {
                        dedup.insert(key, new_cand);
                    }
                }
            }
        }

        at_sentence_start = ends_sentence;
        token_pos += 1;
    }

    let mut candidates: Vec<Candidate> = dedup.into_values().collect();
    if candidates.len() > max_terms {
        candidates.sort_by(|a, b| b.pos.cmp(&a.pos));
        candidates.truncate(max_terms);
    }
    candidates.sort_by_key(|c| c.pos);
    candidates.into_iter().map(|c| c.term).collect()
}

fn strip_surrounding_punct(raw: &str) -> &str {
    raw.trim_matches(SURROUNDING_PUNCT)
}

fn token_ends_sentence(raw: &str) -> bool {
    let trimmed = raw.trim_end_matches(&[')', ']', '}', '"', '\'', '»'][..]);
    trimmed.ends_with('.')
        || trimmed.ends_with('!')
        || trimmed.ends_with('?')
        || trimmed.ends_with('…')
}

fn is_ignored_noise(token: &str) -> bool {
    if !token.chars().any(|c| c.is_alphabetic()) {
        return true;
    }
    if token.chars().count() > MAX_URL_LEN && is_url(token) {
        return true;
    }
    false
}

fn is_url(token: &str) -> bool {
    let lower = token.to_ascii_lowercase();
    lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("ftp://")
        || lower.starts_with("www.")
        || token.contains("://")
}

fn classify_token(token: &str, at_sentence_start: bool) -> Option<bool> {
    let chars: Vec<char> = token.chars().collect();
    let len = chars.len();

    if len >= 3 {
        let has_lower = chars.iter().any(|c| c.is_lowercase());
        let has_internal_upper = chars.iter().skip(1).any(|c| c.is_uppercase());
        if has_lower && has_internal_upper {
            return Some(true);
        }

        let has_tech_marker = chars
            .iter()
            .any(|&c| c.is_ascii_digit() || matches!(c, '_' | '-' | '.' | '/' | '+'));
        if has_tech_marker {
            return Some(true);
        }
    }

    if (3..=12).contains(&len) && chars.iter().all(|c| c.is_uppercase() || c.is_ascii_digit()) {
        return Some(true);
    }

    if !at_sentence_start
        && len >= 4
        && chars[0].is_uppercase()
        && chars[1..].iter().all(|c| c.is_lowercase())
    {
        return Some(false);
    }

    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_technical_acronyms_and_mid_sentence_proper_nouns() {
        let ctx = "Hola mundo. Visitamos Málaga con Álvaro y Peña para probar camelCase, \
                   PascalCase, snake_case, kebab-case, --verbose, Q5_K_M, v1.0.3, Nemotron3, \
                   arm64-v8a, GGUF y JNI.";
        let terms = extract_ephemeral_terms(ctx, DEFAULT_MAX_EPHEMERAL_TERMS);

        for expected in [
            "Málaga",
            "Álvaro",
            "Peña",
            "camelCase",
            "PascalCase",
            "snake_case",
            "kebab-case",
            "--verbose",
            "Q5_K_M",
            "v1.0.3",
            "Nemotron3",
            "arm64-v8a",
            "GGUF",
            "JNI",
        ] {
            assert!(
                terms.iter().any(|t| t == expected),
                "expected '{}' in {:?}",
                expected,
                terms
            );
        }

        for rejected in ["Hola", "mundo", "Visitamos", "con", "para", "probar"] {
            assert!(
                !terms.iter().any(|t| t.eq_ignore_ascii_case(rejected)),
                "ordinary/sentence-initial word '{}' must not be extracted: {:?}",
                rejected,
                terms
            );
        }
    }

    #[test]
    fn ignores_sentence_initial_words_and_ordinary_lowercase() {
        let ctx = "Hola como estas. Buenos dias!\nThe quick brown fox jumps? ¡Buenas tardes!";
        let terms = extract_ephemeral_terms(ctx, DEFAULT_MAX_EPHEMERAL_TERMS);
        assert!(terms.is_empty(), "expected no terms, got {:?}", terms);
    }

    #[test]
    fn ignores_pure_numbers_and_long_urls() {
        let ctx = "Order 12345 and 2026-12-02 at https://example.com/very/long/path/that/exceeds/forty-eight/characters/total";
        let terms = extract_ephemeral_terms(ctx, DEFAULT_MAX_EPHEMERAL_TERMS);
        assert!(terms.is_empty(), "expected no terms, got {:?}", terms);
    }

    #[test]
    fn deduplicates_case_insensitively_and_respects_max_terms() {
        let ctx = "we talked about nemotron3 and then Nemotron3, plus Álvaro and ÁLVARO, \
                   and Alpha1 Beta2 Gamma3 Delta4";
        let terms = extract_ephemeral_terms(ctx, 3);
        assert_eq!(terms.len(), 3);

        assert_eq!(terms, vec!["Beta2", "Gamma3", "Delta4"]);

        let all = extract_ephemeral_terms("we saw Nemotron3 and nemotron3 and PostProcessor", 32);
        assert_eq!(all.len(), 2);
        assert!(all.contains(&"PostProcessor".to_string()));
    }

    #[test]
    fn includes_word_if_capitalized_mid_sentence_at_least_once() {
        let ctx = "Álvaro dijo hola. Luego saludamos a Álvaro en casa.";
        let terms = extract_ephemeral_terms(ctx, DEFAULT_MAX_EPHEMERAL_TERMS);
        assert_eq!(terms, vec!["Álvaro"]);
    }
}
