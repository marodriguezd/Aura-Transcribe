use aura_core::context::{DEFAULT_MAX_EPHEMERAL_TERMS, extract_ephemeral_terms};
use aura_core::corrector::{Dictionary, correct, correct_with_ephemeral, parse_dict};

#[test]
fn test_negative_sentences_zero_spurious_substitutions() {
    let dict_content = r#"
# Names and technical terms
Kubernetes
PostgreSQL
WebRTC
Aura Transcribe
Termux
"#;
    let dict = parse_dict(dict_content);

    let negative_inputs = [
        "hola como estas hoy por la manana",
        "el gato camina por el tejado de la casa",
        "estamos preparando el cafe caliente para desayunar",
        "the quick brown fox jumps over the lazy dog",
        "we are planning to go to the supermarket tomorrow afternoon",
        "please make sure to turn off the lights before leaving",
        "hace un dia soleado y agradable para pasear",
        "los ninos juegan en el parque con la pelota",
        "gracias por tu ayuda y colaboracion en este proyecto",
        "it is very important to write reliable and clean unit tests",
    ];

    for input in &negative_inputs {
        let result = correct(input, &dict);
        assert_eq!(
            result, *input,
            "Negative test failed: spurious replacement detected in '{}' -> '{}'",
            input, result
        );
    }
}

#[test]
fn test_exact_and_phonetic_matches_apply_correctly() {
    let dict_content = r#"
Kubernetes
Aura
"#;
    let dict = parse_dict(dict_content);

    let test_cases = [
        (
            "tengo un cluster con kubernetes",
            "tengo un cluster con Kubernetes",
        ),
        (
            "aplicacion aura de transcripcion",
            "aplicacion Aura de transcripcion",
        ),
    ];

    for (input, expected) in &test_cases {
        let result = correct(input, &dict);
        assert_eq!(result, *expected);
    }
}

#[test]
fn test_proximity_stage_absorbs_de_before_a_long_entry() {
    // Handy's literal mechanism (M6), verified against its own code
    // run verbatim: at «de», the squashed candidate "dekubernetes"
    // is two edits from the key "kubernetes" (2/12 ≈ 0.167 < 0.18),
    // so the preposition is absorbed into the match. The old
    // phonetic stage produced "tengo un cluster de Kubernetes" here;
    // the port produces this, and the M6 calibration reports the
    // absorption of short function words («de», «y», «a», «e», «o»)
    // before long entries as the literal mechanism's sharpest
    // measured cost for Spanish.
    let dict = parse_dict("Kubernetes\nAura");
    assert_eq!(
        correct("tengo un cluster de kubernetes", &dict),
        "tengo un cluster Kubernetes"
    );
}

#[test]
fn test_ephemeral_context_never_corrupts_conversational_es_en_sentences() {
    let screen_context = "Hola equipo. Revisamos SQL, API, GIT, CDN, JNI, GGUF, NDK, \
                          Q5_K_M, camelCase, snake_case, kebab-case, Nemotron, Málaga, \
                          Álvaro y Peña antes del release v1.0.3.";
    let ephemeral = extract_ephemeral_terms(screen_context, DEFAULT_MAX_EPHEMERAL_TERMS);
    assert!(!ephemeral.is_empty());

    let empty_dict = Dictionary::default();
    let conversational_inputs = [
        "hola como estas hoy hace mucho sol por la manana",
        "asi es como lo hacemos aqui en la oficina",
        "el gato camina por el tejado de la casa",
        "we can get all the groceries before dinner",
        "please make sure to turn off the lights before leaving",
        "gracias por tu ayuda y colaboracion en este proyecto",
        "it is very important to write reliable and clean unit tests",
    ];

    for input in &conversational_inputs {
        let result = correct_with_ephemeral(input, &empty_dict, &ephemeral);
        assert_eq!(
            result, *input,
            "Ephemeral negative test failed: spurious replacement in '{}' -> '{}'",
            input, result
        );
    }
}
