pub mod bigram;
pub mod cleanup;
pub mod context;
pub mod corrector;
pub mod phonetic;
pub mod proximity;

pub use bigram::{bigram_cosine, compute_bigrams, cosine_similarity_precomputed};
pub use cleanup::{clean_dictation, clean_dictation_with};
pub use context::{DEFAULT_MAX_EPHEMERAL_TERMS, extract_ephemeral_terms};
pub use corrector::{
    Dictionary, MAX_PHONETIC_DISTANCE, Segment, Term, apply_case, best_term, best_term_ephemeral,
    build_ephemeral_terms, build_term, correct, correct_with_ephemeral,
    correct_with_ephemeral_terms, is_word_char, last_substitutions, parse_dict, tokenize,
};
pub use phonetic::{collapse_duplicates, levenshtein_distance, phonetic_distance, phonetic_key};
pub use proximity::{
    PROXIMITY_THRESHOLD, ProximityEntry, Substitution, apply_custom_words, apply_entry_groups,
    apply_entry_groups_with_substitutions, echoes_vocabulary, soundex,
};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_end_to_end_aura_core_pipeline() {
        let raw_dict = "
            # Custom technical & geographical terms
            Madrid
            Barcelona
            Whisper
            SuperWhisper
            New York
        ";
        let dict = parse_dict(raw_dict);
        assert_eq!(dict.len(), 5);

        let input = "ayer viaje a madriz y luego a barselona con wisper en new york";
        let corrected = correct(input, &dict);
        assert_eq!(
            corrected,
            "ayer viaje a Madrid y luego a Barcelona con Whisper en New York"
        );
    }
}
