//! SPIKE (1.3.0 plan, P7/D4): a learned VAD as an alternative
//! speech/silence oracle for the subtitle segmentation state machine.
//!
//! Today `subtitle::SubtitleVad` (a rolling noise floor over per-block
//! RMS) is the only oracle `LiveSubtitleService.pushAudio` consults, and
//! dictation endpointing uses the energy-based `audio::EndpointVad`.
//! This module prototypes the Silero VAD that already ships inside the
//! pinned `transcribe-cpp` dependency (Silero 6.2.3 segmentation logic,
//! MIT) behind a default-off seam:
//!
//! - Nothing in production constructs a [`SileroVad`]: the only factory
//!   is [`silero_from_env`], which returns `None` unless the
//!   `AURA_VAD_MODEL` environment variable names a loadable VAD model
//!   file. With the variable unset the behaviour of every pipeline is
//!   exactly what it was before this module existed.
//! - [`ProbSegmenter`] turns Silero's per-frame probabilities into the
//!   same per-block `is_sound` answer the energy oracle gives, so the
//!   production segmentation rules (`subtitle::should_finalize_segment`,
//!   preroll, lag budgets) stay the single boundary authority in both
//!   arms of the comparison. The learned model replaces the *oracle*,
//!   not the state machine.
//!
//! The `#[ignore]`d harness at the bottom A/Bs the two oracles over a
//! synthetic broadcast fixture through a faithful copy of the batch
//! subtitle push loop. Run it with:
//!
//! ```sh
//! AURA_VAD_MODEL=<silero .bin> AURA_ASR_MODEL=<parakeet .gguf> \
//! AURA_FIXTURE_WAV=<16 kHz mono speech .wav> \
//! cargo test --release silero_vs_energy_subtitle_ab -- --ignored --nocapture
//! ```

use std::path::Path;

/// Samples per Silero probability frame (32 ms at 16 kHz), as reported
/// by `transcribe_cpp::Model::vad_info` for the bundled model.
pub const FRAME_SAMPLES: usize = 512;

/// Probability at or above which a frame opens speech (Silero default).
pub const SPEECH_THRESHOLD: f32 = 0.5;

/// Probability below which ongoing speech is treated as silence. This
/// is Silero's own derived negative threshold for the default onset:
/// `max(0.5 - 0.15, 0.01)`.
pub const SILENCE_THRESHOLD: f32 = 0.35;

/// Environment variable naming the Silero model file for the spike
/// seam. Unset (or unloadable) means the learned VAD does not exist.
pub const ENV_MODEL: &str = "AURA_VAD_MODEL";

/// Hysteresis over Silero frame probabilities: speech opens at
/// [`SPEECH_THRESHOLD`] and closes below [`SILENCE_THRESHOLD`], exactly
/// the two-threshold rule Silero's own segmenter applies. One instance
/// consumes a whole stream in order; [`ProbSegmenter::observe_block`]
/// folds the frames of one pushed audio block into the block-level
/// `is_sound` answer the subtitle state machine consumes.
#[derive(Debug, Clone)]
pub struct ProbSegmenter {
    in_speech: bool,
    speech_threshold: f32,
    silence_threshold: f32,
}

impl Default for ProbSegmenter {
    fn default() -> Self {
        Self::new()
    }
}

impl ProbSegmenter {
    pub fn new() -> Self {
        Self {
            in_speech: false,
            speech_threshold: SPEECH_THRESHOLD,
            silence_threshold: SILENCE_THRESHOLD,
        }
    }

    pub fn in_speech(&self) -> bool {
        self.in_speech
    }

    /// Feed one frame probability; returns the speech state after it.
    /// Non-finite probabilities count as silence, mirroring the energy
    /// oracle's guard in `SubtitleVad::observe`.
    pub fn push_frame(&mut self, prob: f32) -> bool {
        let p = if prob.is_finite() {
            prob.clamp(0.0, 1.0)
        } else {
            0.0
        };
        if self.in_speech {
            if p < self.silence_threshold {
                self.in_speech = false;
            }
        } else if p >= self.speech_threshold {
            self.in_speech = true;
        }
        self.in_speech
    }

    /// Feed every frame of one pushed block; the block is sound when
    /// speech is active after any of its frames (an onset or a speech
    /// tail inside the block both make the block sound, as a block RMS
    /// over the same span would).
    pub fn observe_block(&mut self, probs: &[f32]) -> bool {
        probs.iter().any(|&p| self.push_frame(p))
    }
}

/// The bundled Silero VAD model, loaded through `transcribe-cpp`'s VAD
/// role. The model file is a separate, tiny (~0.9 MB) download — the
/// ASR models do not serve the VAD role — in the same ggml `.bin`
/// layout whisper.cpp's `ggml-silero-v*.bin` files use.
pub struct SileroVad {
    session: transcribe_cpp::VadSession,
    frame_samples: usize,
}

impl SileroVad {
    /// Load the VAD model at `path` and open a streaming session on it.
    /// Errors when the file is missing, is not a VAD model, or does not
    /// speak 16 kHz — the caller treats every error as "no learned
    /// VAD", never as a session failure.
    pub fn load(path: &Path) -> Result<SileroVad, String> {
        Self::load_with_threads(path, 0)
    }

    pub fn load_with_threads(path: &Path, n_threads: i32) -> Result<SileroVad, String> {
        let model = transcribe_cpp::Model::load(path).map_err(|e| e.to_string())?;
        let info = model.vad_info().map_err(|e| e.to_string())?;
        if info.sample_rate != 16_000 {
            return Err(format!(
                "VAD model wants {} Hz audio, the pipelines are 16 kHz",
                info.sample_rate
            ));
        }
        let options = transcribe_cpp::VadSessionOptions { n_threads };
        let session = model
            .vad_session_with(&options)
            .map_err(|e| e.to_string())?;
        Ok(Self {
            session,
            frame_samples: info.frame_samples.max(1) as usize,
        })
    }

    pub fn frame_samples(&self) -> usize {
        self.frame_samples
    }

    /// Score a whole clip from a fresh state; returns one probability
    /// per frame, in order. On CPU these are the same probabilities the
    /// streaming calls produce over the same audio.
    pub fn run_probs(&mut self, pcm: &[f32]) -> Result<Vec<f32>, String> {
        let result = self
            .session
            .run(pcm, &transcribe_cpp::VadOptions::default())
            .map_err(|e| e.to_string())?;
        Ok(result.probs)
    }

    /// Score a whole clip and return Silero's own speech segments as
    /// `[start, end)` sample ranges, under the given options.
    pub fn run_segments(
        &mut self,
        pcm: &[f32],
        options: &transcribe_cpp::VadOptions,
    ) -> Result<Vec<(usize, usize)>, String> {
        let result = self.session.run(pcm, options).map_err(|e| e.to_string())?;
        Ok(result
            .segments
            .iter()
            .map(|s| (s.start_sample.max(0) as usize, s.end_sample.max(0) as usize))
            .collect())
    }

    /// Append audio to the stream; returns the frames this call
    /// completed (positioned by the result's `first_frame`).
    pub fn stream_feed(&mut self, pcm: &[f32]) -> Result<transcribe_cpp::VadResult, String> {
        self.session.stream_feed(pcm).map_err(|e| e.to_string())
    }

    /// End the stream, scoring any buffered partial frame.
    pub fn stream_flush(&mut self) -> Result<transcribe_cpp::VadResult, String> {
        self.session.stream_flush().map_err(|e| e.to_string())
    }

    /// Native stage timings of the last call (front end / encoder /
    /// recurrent decoder split), for the latency budget.
    pub fn timings(&self) -> transcribe_cpp::Timings {
        self.session.timings()
    }
}

/// The spike seam: a learned VAD exists only when `AURA_VAD_MODEL`
/// names a loadable model file. Default off — unset variable, missing
/// file and wrong model all yield `None`, and no production path calls
/// this yet.
pub fn silero_from_env() -> Option<SileroVad> {
    let path = std::env::var_os(ENV_MODEL)?;
    SileroVad::load(Path::new(&path)).ok()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn segmenter_silence_never_opens() {
        let mut seg = ProbSegmenter::new();
        for _ in 0..64 {
            assert!(!seg.push_frame(0.0));
        }
        assert!(!seg.in_speech());
        assert!(!seg.observe_block(&[0.1, 0.2, 0.49]));
    }

    #[test]
    fn segmenter_opens_at_threshold_and_holds_through_dips() {
        let mut seg = ProbSegmenter::new();
        assert!(seg.push_frame(SPEECH_THRESHOLD));
        assert!(seg.push_frame(0.4), "a dip above the floor holds speech");
        assert!(seg.push_frame(SILENCE_THRESHOLD), "the floor itself holds");
        assert!(!seg.push_frame(0.34), "below the floor closes speech");
        assert!(!seg.in_speech());
    }

    #[test]
    fn segmenter_block_is_sound_when_any_frame_is() {
        let mut seg = ProbSegmenter::new();
        assert!(seg.observe_block(&[0.0, 0.9]), "onset mid-block");
        assert!(seg.observe_block(&[0.9, 0.0]), "speech tail mid-block");
        assert!(!seg.observe_block(&[0.0, 0.0]), "closed and quiet");
    }

    #[test]
    fn segmenter_treats_non_finite_as_silence() {
        let mut seg = ProbSegmenter::new();
        assert!(!seg.push_frame(f32::NAN));
        assert!(!seg.push_frame(f32::INFINITY));
        assert!(seg.push_frame(0.8));
        assert!(!seg.push_frame(f32::NAN), "a NaN frame closes, not holds");
    }

    #[test]
    fn env_seam_is_off_without_the_variable() {
        // SAFETY: the harness runs tests on several threads, but no
        // other test in this crate reads or writes this variable, and
        // removing it only ever restores the default (off) state.
        unsafe { std::env::remove_var(ENV_MODEL) };
        assert!(silero_from_env().is_none());
    }

    // ----------------------------------------------------------------
    // Spike harness: energy oracle vs Silero oracle through a faithful
    // copy of the batch subtitle push loop. Ignored by default — it
    // needs three files on disk (see the module docs). It prints the
    // full comparison; the assertions are sanity checks on the arms,
    // the numbers are the deliverable.
    // ----------------------------------------------------------------

    use crate::audio::fast_rms;
    use crate::subtitle::{
        BoundaryAction, SubtitlePipeline, SubtitleVad, boundary_action, should_finalize_segment,
        split_forced_cut,
    };
    use std::time::Instant;

    // Mirrored from subtitle.rs (private there). If those move, this
    // harness stops being a faithful copy — the spike report says so.
    const BLOCK: usize = 1024; // LiveSubtitleService pushes 1024-sample reads
    const TICK_SAMPLES: usize = 11_200;
    const PREROLL_SAMPLES: usize = 6_400;
    const FINAL_TAIL_SAMPLES: usize = 3_200;
    const CLAUSE_SPLIT_SILENCE_SAMPLES: usize = 3_520;
    const SR: usize = 16_000;

    struct SimOutcome {
        /// (start_sample, samples) of every segment queued as a final.
        finals: Vec<(usize, Vec<f32>)>,
        dropped_noise: usize,
        partial_ticks: usize,
        partial_audio_samples: usize,
    }

    /// The batch arm of `LiveSubtitleService_pushAudio`, step for step,
    /// with the speech oracle injected. Partial ticks are counted as an
    /// upper bound (worker idleness and the RTF affordability gate are
    /// runtime state the simulation does not fake); `last_partial` is
    /// empty throughout, so the early-sentence and clause early cuts
    /// never fire — identically for both oracles.
    fn simulate(oracle: &mut dyn FnMut(&[f32]) -> bool, audio: &[f32]) -> SimOutcome {
        let mut out = SimOutcome {
            finals: Vec::new(),
            dropped_noise: 0,
            partial_ticks: 0,
            partial_audio_samples: 0,
        };
        let mut segment: Vec<f32> = Vec::new();
        let mut segment_start = 0usize;
        let mut preroll: Vec<f32> = Vec::new();
        let mut has_speech = false;
        let mut silence_run = 0usize;
        let mut since_tick = 0usize;
        let mut pos = 0usize;
        for block in audio.chunks(BLOCK) {
            let block_start = pos;
            pos += block.len();
            let is_sound = oracle(block);
            if !has_speech {
                if is_sound {
                    segment_start = block_start - preroll.len();
                    segment.clear();
                    segment.append(&mut preroll);
                    segment.extend_from_slice(block);
                    has_speech = true;
                    silence_run = 0;
                    since_tick = segment.len();
                } else {
                    preroll.extend_from_slice(block);
                    let excess = preroll.len().saturating_sub(PREROLL_SAMPLES);
                    if excess > 0 {
                        preroll.drain(..excess);
                    }
                    continue;
                }
            } else {
                segment.extend_from_slice(block);
                since_tick += block.len();
                if is_sound {
                    silence_run = 0;
                } else {
                    silence_run += block.len();
                }
            }
            if should_finalize_segment(segment.len(), silence_run, "") {
                let mut samples = std::mem::take(&mut segment);
                if silence_run >= CLAUSE_SPLIT_SILENCE_SAMPLES {
                    let keep = samples.len() - silence_run + FINAL_TAIL_SAMPLES;
                    samples.truncate(keep.min(samples.len()));
                    has_speech = false;
                    preroll.clear();
                } else {
                    segment = split_forced_cut(SubtitlePipeline::Batch, &mut samples);
                    if segment.is_empty() {
                        has_speech = false;
                    }
                }
                silence_run = 0;
                since_tick = segment.len();
                let start = segment_start;
                segment_start += samples.len();
                match boundary_action(SubtitlePipeline::Batch, samples.len()) {
                    BoundaryAction::QueueFinal => {
                        out.finals.push((start, samples));
                    }
                    BoundaryAction::DropNoise => out.dropped_noise += 1,
                    _ => {}
                }
            } else if since_tick >= TICK_SAMPLES {
                out.partial_ticks += 1;
                out.partial_audio_samples += segment.len();
                since_tick = 0;
            }
        }
        out
    }

    /// Deterministic white noise (xorshift64*), no extra dependency.
    struct Rng(u64);
    impl Rng {
        fn next_f32(&mut self) -> f32 {
            let mut x = self.0;
            x ^= x >> 12;
            x ^= x << 25;
            x ^= x >> 27;
            self.0 = x;
            let v = x.wrapping_mul(0x2545_F491_4F6C_DD1D);
            ((v >> 40) as f32 / (1u64 << 24) as f32) * 2.0 - 1.0
        }
    }

    struct Fixture {
        audio: Vec<f32>,
        /// Ground-truth speech spans (the loud placements).
        speech: Vec<(usize, usize)>,
        quiet_speech: (usize, usize),
        burst: (usize, usize),
        music: (usize, usize),
    }

    fn silence(audio: &mut Vec<f32>, secs: f32) {
        audio.resize(audio.len() + (secs * SR as f32) as usize, 0.0);
    }

    fn build_fixture(jfk: &[f32]) -> Fixture {
        let mut audio: Vec<f32> = Vec::new();
        let mut speech = Vec::new();
        let place = |audio: &mut Vec<f32>, clip: &[f32], speech: &mut Vec<(usize, usize)>| {
            let start = audio.len();
            audio.extend_from_slice(clip);
            speech.push((start, audio.len()));
        };

        silence(&mut audio, 3.0);
        place(&mut audio, jfk, &mut speech);
        silence(&mut audio, 4.0);
        place(&mut audio, jfk, &mut speech);
        silence(&mut audio, 6.0);
        let quiet_start = audio.len();
        audio.extend(jfk.iter().map(|s| s * 0.22));
        let quiet_speech = (quiet_start, audio.len());
        silence(&mut audio, 3.0);
        // Non-speech transients: 30 ms noise bursts at 0.5 amplitude
        // every 250 ms for 2 s (claps / slams / keyboard clatter).
        let burst_start = audio.len();
        {
            let mut rng = Rng(0x853c_49e6_748f_ea9b);
            for i in 0..(2 * SR) {
                let phase = i % 4_000;
                let s = if phase < 480 {
                    rng.next_f32() * 0.5
                } else {
                    0.0
                };
                audio.push(s);
            }
        }
        let burst = (burst_start, audio.len());
        silence(&mut audio, 4.0);
        // A steady music bed with no voice: a sine chord at RMS 0.06
        // with a slow tremolo — loud enough to sit above the energy
        // oracle's "obvious speech" line the whole time.
        let music_start = audio.len();
        {
            let n = 3 * SR;
            let raw: Vec<f32> = (0..n)
                .map(|i| {
                    let t = i as f32 / SR as f32;
                    let tremolo = 0.85 + 0.15 * (2.0 * std::f32::consts::PI * 0.5 * t).sin();
                    tremolo
                        * ((2.0 * std::f32::consts::PI * 196.0 * t).sin()
                            + (2.0 * std::f32::consts::PI * 247.0 * t).sin()
                            + (2.0 * std::f32::consts::PI * 294.0 * t).sin()
                            + (2.0 * std::f32::consts::PI * 392.0 * t).sin())
                })
                .collect();
            let rms = fast_rms(&raw);
            audio.extend(raw.iter().map(|s| s * (0.06 / rms)));
        }
        let music = (music_start, audio.len());
        silence(&mut audio, 3.0);
        place(&mut audio, jfk, &mut speech);
        silence(&mut audio, 2.0);
        Fixture {
            audio,
            speech,
            quiet_speech,
            burst,
            music,
        }
    }

    fn read_wav_16k_mono(path: &Path) -> Vec<f32> {
        let bytes = std::fs::read(path).expect("fixture wav readable");
        assert_eq!(&bytes[0..4], b"RIFF");
        assert_eq!(&bytes[8..12], b"WAVE");
        let mut pos = 12;
        let mut data: Option<&[u8]> = None;
        let mut channels = 0u16;
        let mut rate = 0u32;
        let mut bits = 0u16;
        while pos + 8 <= bytes.len() {
            let id = &bytes[pos..pos + 4];
            let size = u32::from_le_bytes(bytes[pos + 4..pos + 8].try_into().unwrap()) as usize;
            let body = &bytes[pos + 8..(pos + 8 + size).min(bytes.len())];
            match id {
                b"fmt " => {
                    channels = u16::from_le_bytes(body[2..4].try_into().unwrap());
                    rate = u32::from_le_bytes(body[4..8].try_into().unwrap());
                    bits = u16::from_le_bytes(body[14..16].try_into().unwrap());
                }
                b"data" => data = Some(body),
                _ => {}
            }
            pos += 8 + size + (size & 1);
        }
        assert_eq!((channels, rate, bits), (1, 16_000, 16), "16 kHz mono PCM16");
        data.expect("wav has a data chunk")
            .as_chunks::<2>()
            .0
            .iter()
            .map(|c| i16::from_le_bytes(*c) as f32 / 32_768.0)
            .collect()
    }

    fn overlap(a: (usize, usize), b: (usize, usize)) -> usize {
        a.1.min(b.1).saturating_sub(a.0.max(b.0))
    }

    fn secs(samples: usize) -> f64 {
        samples as f64 / SR as f64
    }

    #[test]
    #[ignore = "spike harness: needs AURA_VAD_MODEL, AURA_ASR_MODEL, AURA_FIXTURE_WAV"]
    #[allow(clippy::too_many_lines)]
    fn silero_vs_energy_subtitle_ab() {
        let vad_path = std::env::var(ENV_MODEL).expect("AURA_VAD_MODEL set");
        let asr_path = std::env::var("AURA_ASR_MODEL").expect("AURA_ASR_MODEL set");
        let wav_path = std::env::var("AURA_FIXTURE_WAV").expect("AURA_FIXTURE_WAV set");

        let jfk = read_wav_16k_mono(Path::new(&wav_path));
        let fixture = build_fixture(&jfk);
        let audio = &fixture.audio;
        eprintln!(
            "fixture: {:.1}s total, jfk rms {:.4}; truth speech {:?}",
            secs(audio.len()),
            fast_rms(&jfk),
            fixture
                .speech
                .iter()
                .map(|&(s, e)| (secs(s), secs(e)))
                .collect::<Vec<_>>()
        );

        // --- Silero probabilities for the whole fixture (one run) ---
        let mut silero = SileroVad::load(Path::new(&vad_path)).expect("VAD model loads");
        assert_eq!(silero.frame_samples(), FRAME_SAMPLES);
        let started = Instant::now();
        let probs = silero.run_probs(audio).expect("vad run");
        let run_wall = started.elapsed();
        let silero_segments = silero
            .run_segments(audio, &transcribe_cpp::VadOptions::default())
            .expect("vad segments");
        eprintln!(
            "silero run(): {} frames in {:?} ({:.3}x real time); own segments: {:?}",
            probs.len(),
            run_wall,
            secs(audio.len()) / run_wall.as_secs_f64(),
            silero_segments
                .iter()
                .map(|&(s, e)| (secs(s), secs(e)))
                .collect::<Vec<_>>()
        );

        // --- Streaming cost: feed the fixture block by block ---
        let mut stream_vad = SileroVad::load(Path::new(&vad_path)).expect("VAD model reloads");
        let started = Instant::now();
        let mut fed_probs = 0usize;
        for block in audio.chunks(BLOCK) {
            fed_probs += stream_vad
                .stream_feed(block)
                .expect("stream feed")
                .probs
                .len();
        }
        fed_probs += stream_vad.stream_flush().expect("stream flush").probs.len();
        let stream_wall = started.elapsed();
        let blocks = audio.len().div_ceil(BLOCK);
        eprintln!(
            "silero stream_feed: {} blocks, {} probs, {:?} total = {:.1} us/block, \
             {:.2} ms per audio second ({:.4}x real time); timings {:?}",
            blocks,
            fed_probs,
            stream_wall,
            stream_wall.as_micros() as f64 / blocks as f64,
            stream_wall.as_secs_f64() * 1000.0 / secs(audio.len()),
            stream_wall.as_secs_f64() / secs(audio.len()),
            stream_vad.timings()
        );

        // --- The two oracles through the same state machine ---
        let mut energy_vad = SubtitleVad::new();
        let energy = simulate(&mut |block| energy_vad.observe(fast_rms(block)), audio);

        let mut segmenter = ProbSegmenter::new();
        let mut block_idx = 0usize;
        let silero_arm = simulate(
            &mut |_block| {
                let first_frame = block_idx * (BLOCK / FRAME_SAMPLES);
                block_idx += 1;
                let frames: Vec<f32> = (0..BLOCK / FRAME_SAMPLES)
                    .map(|k| probs.get(first_frame + k).copied().unwrap_or(0.0))
                    .collect();
                segmenter.observe_block(&frames)
            },
            audio,
        );

        let describe = |name: &str, out: &SimOutcome| {
            let asr_audio: usize = out.finals.iter().map(|(_, s)| s.len()).sum();
            eprintln!(
                "{name}: {} finals ({:.1}s of ASR audio), {} dropped as noise, \
                 {} partial ticks ({:.1}s re-decoded)",
                out.finals.len(),
                secs(asr_audio),
                out.dropped_noise,
                out.partial_ticks,
                secs(out.partial_audio_samples)
            );
            for (i, (start, samples)) in out.finals.iter().enumerate() {
                let span = (*start, start + samples.len());
                let tags = [
                    (
                        "speech",
                        fixture.speech.iter().any(|&r| overlap(span, r) > 0),
                    ),
                    ("quiet", overlap(span, fixture.quiet_speech) > 0),
                    ("burst", overlap(span, fixture.burst) > 0),
                    ("music", overlap(span, fixture.music) > 0),
                ];
                let hits: Vec<&str> = tags.iter().filter(|(_, on)| *on).map(|(n, _)| *n).collect();
                eprintln!(
                    "  final {i}: {:.2}s..{:.2}s ({:.2}s) [{}]",
                    secs(span.0),
                    secs(span.1),
                    secs(samples.len()),
                    hits.join(",")
                );
            }
        };
        describe("energy", &energy);
        describe("silero", &silero_arm);

        // --- ASR over both arms' finals (Parakeet, batch) ---
        let model = transcribe_cpp::Model::load(Path::new(&asr_path)).expect("ASR model loads");
        let mut session = model.session().expect("ASR session");
        let options = transcribe_cpp::RunOptions::default();
        let run_arm = |name: &str, out: &SimOutcome, session: &mut transcribe_cpp::Session| {
            let started = Instant::now();
            let mut joined = String::new();
            for (i, (_, samples)) in out.finals.iter().enumerate() {
                let text = session
                    .run(samples, &options)
                    .map(|t| t.text)
                    .unwrap_or_else(|e| format!("<error: {e}>"));
                eprintln!("  {name} final {i}: {text:?}");
                joined.push_str(&text.to_lowercase());
                joined.push(' ');
            }
            eprintln!("{name}: ASR wall time over finals: {:?}", started.elapsed());
            joined
        };
        let energy_text = run_arm("energy", &energy, &mut session);
        let silero_text = run_arm("silero", &silero_arm, &mut session);

        // Reference transcripts for the contested regions, fed whole:
        for (name, region) in [
            ("quiet", fixture.quiet_speech),
            ("burst", fixture.burst),
            ("music", fixture.music),
        ] {
            let clip = &audio[region.0..region.1];
            let text = session
                .run(clip, &options)
                .map(|t| t.text)
                .unwrap_or_else(|e| format!("<error: {e}>"));
            eprintln!("reference {name} region ASR: {text:?}");
        }

        // Sanity: both oracles must deliver the loud speech, first
        // phoneme included ("and so my fellow americans ...").
        for (name, text) in [("energy", &energy_text), ("silero", &silero_text)] {
            assert!(
                text.contains("fellow americans"),
                "{name} arm lost the JFK onset: {text}"
            );
        }
        // The music bed is unambiguously non-speech: the learned
        // oracle must not send any of it to ASR as its own segment.
        assert!(
            silero_arm.finals.iter().all(|(start, samples)| {
                let span = (*start, start + samples.len());
                overlap(span, fixture.music) < samples.len() / 2
            }),
            "silero arm sent the music bed to ASR"
        );
    }
}
