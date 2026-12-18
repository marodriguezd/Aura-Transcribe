//! Host probe for the P7 vocabulary-biasing spike. Not shipped in the
//! app; a measurement tool for the spike report.
//!
//! Runs one 16 kHz mono s16le WAV through a GGUF model twice — plain
//! and with `RunOptions::vocabulary` set — using the run configuration
//! Aura's engine builds (the Whisper run extension with
//! `temperature_inc = 0.0` when the model accepts it, language hint,
//! transcribe task), and prints both transcripts with wall timings.
//! With `--stream` it also feeds the file through the streaming entry
//! point, plain and biased, to show what the streaming path does with
//! the vocabulary field in this library version.
//!
//! usage: vocab_probe <model.gguf> <wav> <lang|-> <terms-csv|-> [--stream]

use std::time::Instant;

fn read_wav_f32(path: &str) -> Vec<f32> {
    let bytes = std::fs::read(path).unwrap_or_else(|e| panic!("read {path}: {e}"));
    assert!(
        &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE",
        "not a WAV"
    );
    let mut pos = 12;
    let mut data: &[u8] = &[];
    let mut sample_rate = 0u32;
    while pos + 8 <= bytes.len() {
        let id = &bytes[pos..pos + 4];
        let size = u32::from_le_bytes(bytes[pos + 4..pos + 8].try_into().unwrap()) as usize;
        let body = &bytes[pos + 8..(pos + 8 + size).min(bytes.len())];
        match id {
            b"fmt " => {
                let format = u16::from_le_bytes(body[0..2].try_into().unwrap());
                let channels = u16::from_le_bytes(body[2..4].try_into().unwrap());
                sample_rate = u32::from_le_bytes(body[4..8].try_into().unwrap());
                let bits = u16::from_le_bytes(body[14..16].try_into().unwrap());
                assert!(
                    format == 1 && channels == 1 && bits == 16,
                    "need mono s16le PCM, got format={format} ch={channels} bits={bits}"
                );
            }
            b"data" => data = body,
            _ => {}
        }
        pos += 8 + size + (size % 2);
    }
    assert_eq!(sample_rate, 16_000, "need 16 kHz, got {sample_rate}");
    data.as_chunks::<2>()
        .0
        .iter()
        .map(|c| i16::from_le_bytes(*c) as f32 / 32_768.0)
        .collect()
}

fn run_once(
    session: &mut transcribe_cpp::Session,
    samples: &[f32],
    language: &Option<String>,
    family: &Option<transcribe_cpp::RunExtension>,
    vocabulary: Vec<String>,
    label: &str,
) {
    let opts = transcribe_cpp::RunOptions {
        language: language.clone(),
        task: transcribe_cpp::Task::Transcribe,
        family: family.clone(),
        vocabulary,
        ..Default::default()
    };
    let started = Instant::now();
    match session.run(samples, &opts) {
        Ok(t) => println!(
            "{label} [{:.2}s] {}",
            started.elapsed().as_secs_f64(),
            t.text.trim()
        ),
        Err(e) => println!("{label} ERROR {e}"),
    }
}

fn stream_once(
    session: &mut transcribe_cpp::Session,
    samples: &[f32],
    language: &Option<String>,
    family: &Option<transcribe_cpp::RunExtension>,
    vocabulary: Vec<String>,
    label: &str,
) {
    let run_opts = transcribe_cpp::RunOptions {
        language: language.clone(),
        task: transcribe_cpp::Task::Transcribe,
        family: family.clone(),
        vocabulary,
        ..Default::default()
    };
    let stream_opts = transcribe_cpp::StreamOptions::default();
    let started = Instant::now();
    let mut stream = match session.stream(&run_opts, &stream_opts) {
        Ok(s) => s,
        Err(e) => {
            println!("{label} STREAM BEGIN ERROR {e}");
            return;
        }
    };
    for chunk in samples.chunks(8_000) {
        if let Err(e) = stream.feed(chunk) {
            println!("{label} STREAM FEED ERROR {e}");
            return;
        }
    }
    if let Err(e) = stream.finalize() {
        println!("{label} STREAM FINALIZE ERROR {e}");
        return;
    }
    let text = stream.text();
    println!(
        "{label} [{:.2}s] {}",
        started.elapsed().as_secs_f64(),
        text.display().trim()
    );
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let (model_path, wav_path, lang_arg, terms_arg) = (&args[1], &args[2], &args[3], &args[4]);
    let do_stream = args.iter().any(|a| a == "--stream");
    let language = if lang_arg == "-" {
        None
    } else {
        Some(lang_arg.clone())
    };
    let terms: Vec<String> = if terms_arg == "-" {
        Vec::new()
    } else {
        terms_arg
            .split(',')
            .map(|t| t.trim().to_string())
            .filter(|t| !t.is_empty())
            .collect()
    };

    let model = transcribe_cpp::Model::load(model_path).expect("model load");
    let caps = model.capabilities().expect("capabilities");
    println!(
        "model variant={} streaming={} vocab={} context_prompt={} initial_prompt={}",
        model.variant(),
        caps.supports_streaming,
        model.supports(transcribe_cpp::Feature::Vocabulary),
        model.supports(transcribe_cpp::Feature::ContextPrompt),
        model.supports(transcribe_cpp::Feature::InitialPrompt),
    );
    // Mirror Engine::load: the Whisper run extension with the
    // temperature increment pinned off, when the model accepts it.
    let run_ext = if model.accepts_ext(
        transcribe_cpp::ExtSlot::Run,
        transcribe_cpp::sys::TRANSCRIBE_EXT_KIND_WHISPER_RUN,
    ) {
        Some(transcribe_cpp::RunExtension::Whisper(
            transcribe_cpp::WhisperRunOptions {
                temperature_inc: Some(0.0),
                ..Default::default()
            },
        ))
    } else {
        None
    };
    let options = transcribe_cpp::SessionOptions {
        n_threads: 4,
        ..Default::default()
    };
    let mut session = model.session_with(&options).expect("session");
    let samples = read_wav_f32(wav_path);
    println!(
        "fixture {} ({:.1}s, {} terms)",
        wav_path,
        samples.len() as f64 / 16_000.0,
        terms.len()
    );
    run_once(
        &mut session,
        &samples,
        &language,
        &run_ext,
        Vec::new(),
        "PLAIN ",
    );
    run_once(
        &mut session,
        &samples,
        &language,
        &run_ext,
        terms.clone(),
        "BIASED",
    );
    if do_stream {
        stream_once(
            &mut session,
            &samples,
            &language,
            &run_ext,
            Vec::new(),
            "STREAM-PLAIN ",
        );
        stream_once(
            &mut session,
            &samples,
            &language,
            &run_ext,
            terms,
            "STREAM-BIASED",
        );
    }
}
