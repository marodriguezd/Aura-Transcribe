pub fn phonetic_key(input: &str) -> String {
    let s: Vec<char> = input
        .to_lowercase()
        .chars()
        .map(|c| match c {
            'á' => 'a',
            'é' => 'e',
            'í' => 'i',
            'ó' => 'o',
            'ú' => 'u',
            other => other,
        })
        .collect();
    let mut out = String::with_capacity(s.len());
    let mut i = 0;
    while i < s.len() {
        let c = s[i];
        let n1 = s.get(i + 1).copied().unwrap_or('\0');
        let n2 = s.get(i + 2).copied().unwrap_or('\0');
        let (emit, step) = match (c, n1, n2) {
            ('c', 'h', _) => ("x", 2),
            ('l', 'l', _) => ("y", 2),
            ('q', 'u', _) => ("k", 2),
            ('g', 'u', 'e') => ("ge", 3),
            ('g', 'u', 'i') => ("gi", 3),
            ('g', 'ü', _) => ("gw", 2),
            ('p', 'h', _) | ('g', 'h', _) => ("f", 2),
            ('k', 'n', _) => ("n", 2),
            ('w', 'r', _) => ("r", 2),
            ('s', 'h', _) => ("s", 2),
            ('t', 'h', _) => ("d", 2),
            ('w', 'h', _) => ("w", 2),
            ('c', 'e', _) => ("se", 2),
            ('c', 'i', _) => ("si", 2),
            ('c', 'y', _) => ("sy", 2),
            ('c', 'a', _) => ("ka", 2),
            ('c', 'o', _) => ("ko", 2),
            ('c', 'u', _) => ("ku", 2),
            ('g', 'e', _) | ('j', 'e', _) => ("he", 2),
            ('g', 'i', _) | ('j', 'i', _) => ("hi", 2),
            ('x', _, _) => ("ks", 1),
            ('v', _, _) => ("b", 1),
            ('z', _, _) => ("s", 1),
            ('ñ', _, _) => ("ny", 1),
            ('h', _, _) => ("", 1),
            _ => {
                out.push(c);
                i += 1;
                continue;
            }
        };
        out.push_str(emit);
        i += step;
    }
    collapse_duplicates(&out)
}

pub fn collapse_duplicates(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut prev: Option<char> = None;
    for c in s.chars() {
        if prev != Some(c) {
            out.push(c);
            prev = Some(c);
        }
    }
    out
}

#[inline]
pub fn levenshtein_distance(a: &str, b: &str) -> usize {
    strsim::levenshtein(a, b)
}

#[inline]
pub fn phonetic_distance(a: &str, b: &str) -> usize {
    let key_a = phonetic_key(a);
    let key_b = phonetic_key(b);
    levenshtein_distance(&key_a, &key_b)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_case_folding_and_determinism() {
        assert_eq!(phonetic_key("Madrid"), phonetic_key("madrid"));
        assert_eq!(phonetic_key("BARCELONA"), phonetic_key("Barcelona"));
        assert_eq!(phonetic_key("Whisper"), phonetic_key("whisper"));
    }

    #[test]
    fn test_spanish_phonetic_equivalences() {
        assert_eq!(phonetic_key("zapato"), phonetic_key("sapato"));
        assert_eq!(phonetic_key("cena"), phonetic_key("sena"));
        assert_eq!(phonetic_key("cielo"), phonetic_key("sielo"));

        assert_eq!(phonetic_key("calle"), phonetic_key("caye"));
        assert_eq!(phonetic_key("lluvia"), phonetic_key("yubia"));

        assert_eq!(phonetic_key("vaca"), phonetic_key("baca"));
        assert_eq!(phonetic_key("vino"), phonetic_key("bino"));

        assert_eq!(phonetic_key("hola"), phonetic_key("ola"));
        assert_eq!(phonetic_key("huevo"), "uebo");

        assert_eq!(phonetic_key("caña"), "kanya");

        assert_eq!(phonetic_key("queso"), "keso");
    }

    #[test]
    fn test_english_phonetic_digraphs() {
        assert_eq!(phonetic_key("phone"), "fone");
        assert_eq!(phonetic_key("ghost"), "fost");
        assert_eq!(phonetic_key("knife"), "nife");
        assert_eq!(phonetic_key("write"), "rite");
        assert_eq!(phonetic_key("this"), "dis");
        assert_eq!(phonetic_key("what"), "wat");
        assert_eq!(phonetic_key("ship"), "sip");
        assert_eq!(phonetic_key("box"), "boks");
    }

    #[test]
    fn test_collapse_duplicates() {
        assert_eq!(collapse_duplicates("perro"), "pero");
        assert_eq!(collapse_duplicates("cooperative"), "coperative");
        assert_eq!(collapse_duplicates("aaaa"), "a");
        assert_eq!(collapse_duplicates(""), "");
    }

    #[test]
    fn test_phonetic_distance() {
        assert_eq!(phonetic_distance("Madrid", "madriz"), 1);
        assert_eq!(phonetic_distance("Barcelona", "barselona"), 0);
        assert_eq!(
            phonetic_distance("hello", "world"),
            levenshtein_distance(&phonetic_key("hello"), &phonetic_key("world"))
        );
    }

    #[test]
    fn test_diaeresis_and_accented_vowels() {
        assert_eq!(phonetic_key("gü"), "gw");
        assert_eq!(phonetic_key("güz"), "gws");
        assert_eq!(phonetic_key("pingüino"), "pingwino");
        assert_eq!(phonetic_key("cigüeña"), "sigwenya");

        assert_eq!(phonetic_key("césar"), "sesar");
        assert_eq!(phonetic_key("garcía"), "garsia");
        assert_eq!(phonetic_key("córdoba"), "kordoba");
        assert_eq!(phonetic_key("guía"), "gia");
        assert_eq!(phonetic_key("César"), phonetic_key("sesar"));
    }
}
