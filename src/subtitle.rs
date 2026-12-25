use crossbeam_channel;
use jni::JNIEnv;
use jni::objects::{JClass, JObject};
use once_cell::sync::Lazy;
use std::collections::VecDeque;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};

use crate::engine;
use crate::jni_util::{JvmGlobalRef, attach_thread};

static GENERATION: AtomicU32 = AtomicU32::new(0);

const SAMPLE_RATE: usize = 16_000;

/// Upper bound of queued streaming-audio blocks (Rust B2).
const STREAM_INPUT_CAPACITY: usize = 512;

const TICK_SAMPLES: usize = 11_200;

const FINALIZE_SILENCE_SAMPLES: usize = 11_200;

const MAX_SEGMENT_SAMPLES: usize = 6 * SAMPLE_RATE;

const MAX_FINAL_LAG_SAMPLES: u64 = (8 * SAMPLE_RATE) as u64;

const MAX_MERGED_SAMPLES: usize = 25 * SAMPLE_RATE;

const MAX_PARTIAL_LAG_SAMPLES: u64 = (3 * SAMPLE_RATE) as u64;

const MAX_PARTIAL_COST_SECS: f32 = 2.0;

const PREROLL_SAMPLES: usize = 6_400;

const FINAL_TAIL_SAMPLES: usize = 3_200;

const MIN_ABSOLUTE_SPEECH_RMS: f32 = 0.004;

const NOISE_FLOOR_MARGIN_RMS: f32 = 0.006;

const MAX_NOISE_FLOOR_RMS: f32 = 0.035;

const VAD_WINDOW_BLOCKS: usize = 32;

const VAD_FLOOR_EMA_OLD: f32 = 0.7;
const VAD_FLOOR_EMA_NEW: f32 = 0.3;

const MIN_SEGMENT_SAMPLES: usize = 4_000;

const EARLY_SENTENCE_SILENCE_SAMPLES: usize = 4_480;

const CLAUSE_SPLIT_MIN_SEGMENT_SAMPLES: usize = 56_000;

const CLAUSE_SPLIT_SILENCE_SAMPLES: usize = 3_520;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubtitlePipeline {
    Streaming,

    Batch,
}

enum StreamInput {
    Audio {
        samples: Vec<f32>,
        utterance_id: u64,
    },

    Stop,

    Reset,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BoundaryAction {
    FinalizeStream,

    CancelStream,

    QueueFinal,

    DropNoise,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SubtitlePipelineState {
    pipeline: SubtitlePipeline,
}

impl SubtitlePipelineState {
    pub fn new(engine_loaded: bool, model_supports_streaming: bool) -> Self {
        let pipeline = if engine_loaded && model_supports_streaming {
            SubtitlePipeline::Streaming
        } else {
            SubtitlePipeline::Batch
        };
        Self { pipeline }
    }

    pub fn pipeline(&self) -> SubtitlePipeline {
        self.pipeline
    }

    pub fn is_streaming(&self) -> bool {
        self.pipeline == SubtitlePipeline::Streaming
    }

    pub fn on_stream_failure(&mut self) -> bool {
        let changed = self.pipeline != SubtitlePipeline::Batch;
        self.pipeline = SubtitlePipeline::Batch;
        changed
    }
}

pub fn boundary_action(pipeline: SubtitlePipeline, segment_samples: usize) -> BoundaryAction {
    let long_enough = segment_samples >= MIN_SEGMENT_SAMPLES;
    match (pipeline, long_enough) {
        (SubtitlePipeline::Streaming, true) => BoundaryAction::FinalizeStream,
        (SubtitlePipeline::Streaming, false) => BoundaryAction::CancelStream,
        (SubtitlePipeline::Batch, true) => BoundaryAction::QueueFinal,
        (SubtitlePipeline::Batch, false) => BoundaryAction::DropNoise,
    }
}

pub fn generation_is_current(job_generation: u32, current_generation: u32) -> bool {
    job_generation == current_generation
}

pub struct SubtitleVad {
    noise_floor_rms: f32,

    window: VecDeque<f32>,
}

impl Default for SubtitleVad {
    fn default() -> Self {
        Self::new()
    }
}

impl SubtitleVad {
    pub fn new() -> Self {
        Self {
            noise_floor_rms: 0.0,
            window: VecDeque::with_capacity(VAD_WINDOW_BLOCKS),
        }
    }

    #[cfg(test)]
    pub fn noise_floor(&self) -> f32 {
        self.noise_floor_rms
    }

    pub fn threshold(&self) -> f32 {
        (self.noise_floor_rms + NOISE_FLOOR_MARGIN_RMS).max(MIN_ABSOLUTE_SPEECH_RMS)
    }

    pub fn observe(&mut self, rms: f32) -> bool {
        let rms = if rms.is_finite() { rms.max(0.0) } else { 0.0 };
        let settled = self.window.len() == VAD_WINDOW_BLOCKS;
        let obvious_speech = rms > MAX_NOISE_FLOOR_RMS + NOISE_FLOOR_MARGIN_RMS;
        if !obvious_speech && (!settled || rms <= self.threshold()) {
            if settled {
                self.window.pop_front();
            }
            self.window.push_back(rms);
            let window_min = self.window.iter().copied().fold(f32::INFINITY, f32::min);
            self.noise_floor_rms = (self.noise_floor_rms * VAD_FLOOR_EMA_OLD
                + window_min * VAD_FLOOR_EMA_NEW)
                .clamp(0.0, MAX_NOISE_FLOOR_RMS);
        }
        rms >= self.threshold()
    }
}

pub fn ends_with_sentence_punct(text: &str) -> bool {
    let mut chars = text.trim_end().chars().rev();
    match chars.next() {
        Some('。' | '？' | '！' | '?' | '!' | '…') => true,
        Some('.') => match (chars.next(), chars.next()) {
            (Some(c), _) if c.is_ascii_digit() => false,

            (Some(c), Some('.')) if c.is_ascii_alphabetic() => false,

            (Some(c), None) if c.is_ascii_uppercase() => false,
            (Some(c), Some(' ')) if c.is_ascii_uppercase() => false,
            _ => true,
        },
        _ => false,
    }
}

pub fn ends_with_clause_punct(text: &str) -> bool {
    let t = text.trim_end();
    matches!(
        t.chars().last(),
        Some('，' | '、' | ',' | ';' | ':' | '：' | '—')
    )
}

pub fn should_finalize_segment(
    segment_samples: usize,
    silence_run: usize,
    last_partial: &str,
) -> bool {
    silence_run >= FINALIZE_SILENCE_SAMPLES
        || segment_samples >= MAX_SEGMENT_SAMPLES
        || (segment_samples >= MIN_SEGMENT_SAMPLES
            && silence_run >= EARLY_SENTENCE_SILENCE_SAMPLES
            && ends_with_sentence_punct(last_partial))
        || (segment_samples >= CLAUSE_SPLIT_MIN_SEGMENT_SAMPLES
            && silence_run >= CLAUSE_SPLIT_SILENCE_SAMPLES
            && ends_with_clause_punct(last_partial))
}

pub fn split_forced_cut(pipeline: SubtitlePipeline, samples: &mut Vec<f32>) -> Vec<f32> {
    match pipeline {
        SubtitlePipeline::Streaming => Vec::new(),
        SubtitlePipeline::Batch => {
            let from = samples.len().saturating_sub(3 * SAMPLE_RATE);
            let split = crate::audio::find_quietest_split(samples, from, samples.len());
            samples.split_off(split)
        }
    }
}

struct Job {
    samples: Vec<f32>,
    is_final: bool,

    end_sample: u64,

    generation: u32,
}

struct LiveSubtitleState {
    segment: Vec<f32>,

    preroll: Vec<f32>,
    has_speech: bool,

    silence_run: usize,
    samples_since_tick: usize,
    worker_tx: crossbeam_channel::Sender<Job>,
    worker_busy: Arc<AtomicBool>,

    total_pushed: Arc<AtomicU64>,

    pending_finals: Arc<AtomicUsize>,

    rtf_milli: Arc<AtomicU32>,

    generation: u32,

    vad: SubtitleVad,

    last_partial_text: Arc<Mutex<String>>,

    segment_epoch: Arc<AtomicU64>,

    pipeline: SubtitlePipelineState,

    utterance_id: u64,
    current_utterance_id: Arc<AtomicU64>,

    stream_tx: Option<crossbeam_channel::Sender<StreamInput>>,
    stream_dropped: std::sync::atomic::AtomicU64,

    _busy: engine::AsrBusyGuard,
}

static LIVE_STATE: Lazy<Mutex<Option<LiveSubtitleState>>> = Lazy::new(|| Mutex::new(None));

fn deliver(env: &mut JNIEnv, service: &JObject, text: &str, is_final: bool) {
    let _ = env.with_local_frame(16, |local_env| {
        crate::jni_util::notify_subtitle(local_env, service, text, is_final);
        Ok::<(), jni::errors::Error>(())
    });
}

fn send_stream_input(state: &LiveSubtitleState, input: StreamInput) {
    if let Some(tx) = &state.stream_tx {
        // try_send: the producer (the capture path) never blocks
        // on a stalled consumer; a full queue drops the block and
        // the drop is counted and logged (Rust B2).
        if tx.try_send(input).is_err() {
            let dropped = state.stream_dropped.fetch_add(1, Ordering::SeqCst) + 1;
            if dropped == 1 || dropped.is_multiple_of(500) {
                log::warn!("streaming audio queue full; dropped block #{dropped}");
            }
        }
    }
}

fn forward_stream_audio(state: &LiveSubtitleState, samples: &[f32]) {
    if state.pipeline.is_streaming() && !samples.is_empty() {
        send_stream_input(
            state,
            StreamInput::Audio {
                samples: samples.to_vec(),
                utterance_id: state.utterance_id,
            },
        );
    }
}

fn clear_partial_text(slot: &Mutex<String>) {
    slot.lock().unwrap_or_else(|p| p.into_inner()).clear();
}

fn store_partial_text(slot: &Mutex<String>, text: &str) {
    let mut slot = slot.lock().unwrap_or_else(|p| p.into_inner());
    slot.clear();
    slot.push_str(text);
}

fn queue_job(state: &mut LiveSubtitleState, samples: Vec<f32>, is_final: bool, end_sample: u64) {
    let _ = state.worker_tx.send(Job {
        samples,
        is_final,
        end_sample,
        generation: state.generation,
    });
}

fn clear_stream_on_failure(
    pipeline: &mut SubtitlePipelineState,
    stream_tx: &mut Option<crossbeam_channel::Sender<StreamInput>>,
) -> bool {
    *stream_tx = None;
    pipeline.on_stream_failure()
}

fn degrade_to_batch(generation: u32) {
    let mut guard = LIVE_STATE.lock().unwrap_or_else(|p| p.into_inner());
    if let Some(state) = guard.as_mut()
        && state.generation == generation
        && clear_stream_on_failure(&mut state.pipeline, &mut state.stream_tx)
    {
        log::warn!("subtitle streaming disabled for this session; using the batch pipeline");
    }
}

fn run_stream_worker(
    vm: Arc<jni::JavaVM>,
    service_ref: JvmGlobalRef,
    generation: u32,
    input_rx: crossbeam_channel::Receiver<StreamInput>,
    partial_text: Arc<Mutex<String>>,
    current_utterance_id: Arc<AtomicU64>,
) {
    let Some(mut env) = attach_thread(&vm, "Subtitle stream worker") else {
        return;
    };
    let service_obj = service_ref.as_obj();
    loop {
        let (first, first_utt_id) = match input_rx.recv() {
            Ok(StreamInput::Audio {
                samples,
                utterance_id,
            }) => (samples, utterance_id),
            Ok(_) => continue,

            Err(_) => break,
        };
        if !generation_is_current(generation, GENERATION.load(Ordering::SeqCst)) {
            break;
        }
        let _job_busy = engine::AsrBusyGuard::acquire();
        let engine_arc = match engine::get_engine() {
            Some(arc) => arc,
            None => {
                degrade_to_batch(generation);
                break;
            }
        };
        if !engine::supports_streaming_shared(&engine_arc) {
            degrade_to_batch(generation);
            break;
        }

        let (ctrl_tx, ctrl_rx) = crossbeam_channel::unbounded::<engine::StreamCmd>();
        let mut pending_first = Some(first);
        let mut fed_samples: usize = 0;

        let mut finished = false;
        let result = {
            let mut drain = |buf: &mut Vec<f32>| {
                if finished {
                    return;
                }
                if let Some(chunk) = pending_first.take() {
                    fed_samples += chunk.len();
                    buf.extend_from_slice(&chunk);
                }
                loop {
                    match input_rx.try_recv() {
                        Ok(StreamInput::Audio { samples: chunk, .. }) => {
                            fed_samples += chunk.len();
                            buf.extend_from_slice(&chunk);
                        }
                        Ok(StreamInput::Stop) => {
                            finished = true;
                            let _ = ctrl_tx.send(engine::StreamCmd::Stop);
                            break;
                        }
                        Ok(StreamInput::Reset) => {
                            finished = true;
                            let _ = ctrl_tx.send(engine::StreamCmd::Cancel);
                            break;
                        }
                        Err(crossbeam_channel::TryRecvError::Empty) => break,

                        Err(crossbeam_channel::TryRecvError::Disconnected) => {
                            finished = true;
                            let _ = ctrl_tx.send(engine::StreamCmd::Cancel);
                            break;
                        }
                    }
                }
            };
            let mut on_partial = |text: &str| {
                if !generation_is_current(generation, GENERATION.load(Ordering::SeqCst)) {
                    return;
                }
                if first_utt_id == current_utterance_id.load(Ordering::SeqCst) {
                    store_partial_text(&partial_text, text);
                }
                deliver(&mut env, service_obj, text, false);
            };
            engine::transcribe_subtitle_stream_shared(
                &engine_arc,
                &ctrl_rx,
                &mut drain,
                &mut on_partial,
            )
        };

        clear_partial_text(&partial_text);
        if !generation_is_current(generation, GENERATION.load(Ordering::SeqCst)) {
            break;
        }
        match result {
            Ok(text) => {
                log::info!(
                    "Subtitle stream: {:.1}s audio finalized",
                    fed_samples as f64 / SAMPLE_RATE as f64
                );
                let text = text.trim();
                if !text.is_empty() {
                    deliver(&mut env, service_obj, text, true);
                }
            }

            Err(e) if e == "Canceled" => {}
            Err(e) => {
                log::warn!(
                    "subtitle stream failed ({}); continuing with the batch pipeline",
                    e
                );
                degrade_to_batch(generation);
                break;
            }
        }
    }
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LiveSubtitleService_initNative(
    env: JNIEnv,
    _class: JClass,
    service: JObject,
) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );
    let vm = match env.get_java_vm() {
        Ok(vm) => Arc::new(vm),
        Err(_) => return,
    };
    let service_ref = match JvmGlobalRef::with_jvm(vm.clone(), &env, &service) {
        Ok(r) => r,
        Err(_) => return,
    };

    if !engine::is_engine_loaded() {
        engine::preload_in_background(&service_ref);
    }

    let generation = GENERATION.fetch_add(1, Ordering::SeqCst) + 1;

    let (tx, rx) = crossbeam_channel::unbounded::<Job>();
    // Bounded (Rust B2): if the streaming worker stalls on the
    // engine mutex behind a long batch job, pushed audio used to
    // accumulate at real-time rate with no cap. The bound is
    // generous (hundreds of capture blocks, minutes of audio);
    // past it, send_stream_input drops and counts rather than
    // growing memory.
    let (stream_tx, stream_rx) = crossbeam_channel::bounded::<StreamInput>(STREAM_INPUT_CAPACITY);
    let worker_busy = Arc::new(AtomicBool::new(false));
    let total_pushed = Arc::new(AtomicU64::new(0));
    let pending_finals = Arc::new(AtomicUsize::new(0));
    let rtf_milli = Arc::new(AtomicU32::new(0));
    let last_partial_text = Arc::new(Mutex::new(String::new()));
    let segment_epoch = Arc::new(AtomicU64::new(0));
    let current_utterance_id = Arc::new(AtomicU64::new(0));
    let worker_partial_text = last_partial_text.clone();
    let worker_segment_epoch = segment_epoch.clone();

    let pipeline =
        SubtitlePipelineState::new(engine::is_engine_loaded(), engine::is_streaming_capable());
    log::info!("subtitle pipeline: {:?}", pipeline.pipeline());

    *LIVE_STATE.lock().unwrap_or_else(|p| p.into_inner()) = Some(LiveSubtitleState {
        segment: Vec::new(),
        preroll: Vec::new(),
        has_speech: false,
        silence_run: 0,
        samples_since_tick: 0,
        worker_tx: tx,
        worker_busy: worker_busy.clone(),
        total_pushed: total_pushed.clone(),
        pending_finals: pending_finals.clone(),
        rtf_milli: rtf_milli.clone(),
        generation,
        vad: SubtitleVad::new(),
        last_partial_text: last_partial_text.clone(),
        segment_epoch,
        pipeline,
        utterance_id: 0,
        current_utterance_id: current_utterance_id.clone(),
        stream_tx: if pipeline.is_streaming() {
            Some(stream_tx)
        } else {
            None
        },
        stream_dropped: std::sync::atomic::AtomicU64::new(0),
        _busy: engine::AsrBusyGuard::acquire(),
    });

    if pipeline.is_streaming() {
        let stream_vm = vm.clone();
        let stream_service_ref = service_ref.clone();
        let stream_partial_text = last_partial_text.clone();
        std::thread::spawn(move || {
            run_stream_worker(
                stream_vm,
                stream_service_ref,
                generation,
                stream_rx,
                stream_partial_text,
                current_utterance_id,
            );
        });
    }

    std::thread::spawn(move || {
        let Some(mut env) = attach_thread(&vm, "Subtitle worker") else {
            return;
        };
        let service_obj = service_ref.as_obj();

        let mut gap_pending = false;

        let mut pending_job: Option<Job> = None;
        loop {
            let job = match pending_job.take() {
                Some(j) => j,
                None => match rx.recv() {
                    Ok(j) => j,
                    Err(_) => break,
                },
            };
            let mut job = job;

            if job.generation != GENERATION.load(Ordering::SeqCst) {
                continue;
            }

            if job.is_final {
                let mut merged = 0usize;
                'merge: loop {
                    if job.samples.len() >= MAX_MERGED_SAMPLES {
                        break 'merge;
                    }
                    match rx.try_recv() {
                        Ok(next) if next.is_final => {
                            if next.generation != job.generation {
                                break 'merge;
                            }

                            if merge_fits(job.samples.len(), next.samples.len(), MAX_MERGED_SAMPLES)
                            {
                                job.samples.extend_from_slice(&next.samples);
                                job.end_sample = next.end_sample;
                                pending_finals.fetch_sub(1, Ordering::SeqCst);
                                merged += 1;
                            } else {
                                pending_job = Some(next);
                                break 'merge;
                            }
                        }

                        // A non-final job drained while merging
                        // finals is discarded BY DESIGN (Rust B8):
                        // a stale partial is worth nothing once a
                        // final is being assembled. Anything else
                        // ever queued on this channel disappears
                        // here too — that is the channel's contract.
                        Ok(_) => {}
                        Err(_) => break 'merge,
                    }
                }
                if merged > 0 {
                    log::info!(
                        "Merged {} queued finals into one {:.1}s run",
                        merged + 1,
                        job.samples.len() as f64 / SAMPLE_RATE as f64
                    );
                }
            }

            if job.generation != GENERATION.load(Ordering::SeqCst) {
                continue;
            }

            let lag = total_pushed
                .load(Ordering::SeqCst)
                .saturating_sub(job.end_sample);
            let skip = if job.is_final {
                lag > MAX_FINAL_LAG_SAMPLES
            } else {
                lag > MAX_PARTIAL_LAG_SAMPLES
            };

            if skip {
                if job.is_final {
                    log::warn!(
                        "Dropping final {:.1}s behind real time to catch up",
                        lag as f64 / SAMPLE_RATE as f64
                    );
                    gap_pending = true;
                }
            } else {
                match engine::get_engine() {
                    Some(engine_arc) => {
                        let _job_busy = engine::AsrBusyGuard::acquire();

                        if job.generation != GENERATION.load(Ordering::SeqCst) {
                            continue;
                        }
                        let audio_secs = job.samples.len() as f64 / SAMPLE_RATE as f64;
                        let started = std::time::Instant::now();

                        let res = engine::transcribe_subtitle(&engine_arc, job.samples);
                        let elapsed = started.elapsed().as_secs_f64();
                        log::info!(
                            "Subtitle {} job: {:.1}s audio in {:.2}s (lag {:.1}s)",
                            if job.is_final { "final" } else { "partial" },
                            audio_secs,
                            elapsed,
                            lag as f64 / SAMPLE_RATE as f64,
                        );

                        let sample = (elapsed / audio_secs * 1000.0) as u32;
                        let old = rtf_milli.load(Ordering::SeqCst);
                        let ema = if old == 0 {
                            sample
                        } else {
                            (old * 7 + sample * 3) / 10
                        };
                        rtf_milli.store(ema, Ordering::SeqCst);

                        match res {
                            Ok(r) => {
                                if job.generation != GENERATION.load(Ordering::SeqCst) {
                                    continue;
                                }
                                let text = r.trim();

                                if job.is_final {
                                    clear_partial_text(&worker_partial_text);
                                } else if job.end_sample
                                    >= worker_segment_epoch.load(Ordering::SeqCst)
                                {
                                    store_partial_text(&worker_partial_text, text);
                                }
                                if !text.is_empty() && gap_pending {
                                    deliver(&mut env, service_obj, "…", true);
                                    gap_pending = false;
                                }
                                if !text.is_empty() || job.is_final {
                                    deliver(&mut env, service_obj, text, job.is_final);
                                }
                            }
                            Err(e) => {
                                log::warn!(
                                    "subtitle {} job failed ({}); dropping {:.1}s of audio",
                                    if job.is_final { "final" } else { "partial" },
                                    e,
                                    audio_secs,
                                );
                                if lost_job_marks_gap(job.is_final) {
                                    gap_pending = true;
                                }
                            }
                        }
                    }
                    _ => {
                        log::warn!(
                            "subtitle {} job dropped: engine not loaded yet ({:.1}s of audio)",
                            if job.is_final { "final" } else { "partial" },
                            job.samples.len() as f64 / SAMPLE_RATE as f64,
                        );
                        if lost_job_marks_gap(job.is_final) {
                            gap_pending = true;
                        }
                    }
                }
            }

            if job.is_final {
                pending_finals.fetch_sub(1, Ordering::SeqCst);
            }
            worker_busy.store(false, Ordering::SeqCst);
        }
    });
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LiveSubtitleService_cleanupNative(
    _env: JNIEnv,
    _class: JClass,
) {
    GENERATION.fetch_add(1, Ordering::SeqCst);
    *LIVE_STATE.lock().unwrap_or_else(|p| p.into_inner()) = None;
}

use std::cell::RefCell;

thread_local! {
    static PUSH_BUFFER: RefCell<Vec<f32>> = RefCell::new(Vec::with_capacity(4096));
}

/// # Safety
/// Called from the JVM through JNI: every argument must satisfy the
/// JNI contract of the corresponding Java `native` declaration.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_marodriguezd_auratranscribe_LiveSubtitleService_pushAudio(
    env: JNIEnv,
    _class: JClass,
    data: jni::objects::JFloatArray,
    length: jni::sys::jint,
) {
    let len = usize::try_from(length).unwrap_or(0);
    if len == 0 {
        return;
    }
    // The claimed length is validated against the array's real
    // length before the buffer grows to meet it (Rust B1), and a
    // failed region read is logged, not swallowed (Rust B7).
    let array_len = env
        .get_array_length(&data)
        .ok()
        .and_then(|n| usize::try_from(n).ok())
        .unwrap_or(0);
    if len > array_len {
        log::error!("pushAudio: claimed length {len} exceeds array length {array_len}; dropping");
        return;
    }

    PUSH_BUFFER.with(|cell| {
        let mut input = cell.borrow_mut();
        if input.len() < len {
            input.resize(len, 0.0);
        }
        let slice = &mut input[..len];
        if env.get_float_array_region(&data, 0, slice).is_err() {
            log::error!("pushAudio: get_float_array_region failed; dropping block");
            return;
        }

        let mut guard = LIVE_STATE.lock().unwrap_or_else(|p| p.into_inner());
        let state = match guard.as_mut() {
            Some(s) => s,
            None => return,
        };

        let stream_pos = state.total_pushed.fetch_add(len as u64, Ordering::SeqCst) + len as u64;

        let rms = crate::audio::fast_rms(slice);
        let is_sound = state.vad.observe(rms);

        if !state.has_speech {
            if is_sound {
                state.segment.clear();
                state.segment.append(&mut state.preroll);
                state.segment.extend_from_slice(slice);
                state.has_speech = true;
                state.silence_run = 0;
                state.samples_since_tick = state.segment.len();

                if state.pipeline.is_streaming() && !state.segment.is_empty() {
                    send_stream_input(
                        state,
                        StreamInput::Audio {
                            samples: state.segment.clone(),
                            utterance_id: state.utterance_id,
                        },
                    );
                }
            } else {
                state.preroll.extend_from_slice(slice);
                let excess = state.preroll.len().saturating_sub(PREROLL_SAMPLES);
                if excess > 0 {
                    state.preroll.drain(..excess);
                }
                return;
            }
        } else {
            state.segment.extend_from_slice(slice);
            state.samples_since_tick += len;
            if is_sound {
                state.silence_run = 0;
            } else {
                state.silence_run += len;
            }

            forward_stream_audio(state, slice);
        }

        let last_partial = state
            .last_partial_text
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .clone();
        let boundary =
            should_finalize_segment(state.segment.len(), state.silence_run, &last_partial);
        if boundary {
            let mut samples = std::mem::take(&mut state.segment);
            if state.silence_run >= CLAUSE_SPLIT_SILENCE_SAMPLES {
                let keep = samples.len() - state.silence_run + FINAL_TAIL_SAMPLES;
                samples.truncate(keep.min(samples.len()));
                state.has_speech = false;
                state.preroll.clear();
            } else {
                state.segment = split_forced_cut(state.pipeline.pipeline(), &mut samples);
                if state.segment.is_empty() {
                    state.has_speech = false;
                }
            }
            state.silence_run = 0;
            state.samples_since_tick = state.segment.len();

            clear_partial_text(&state.last_partial_text);
            state.segment_epoch.store(stream_pos, Ordering::SeqCst);
            state.utterance_id += 1;
            state
                .current_utterance_id
                .store(state.utterance_id, Ordering::SeqCst);

            match boundary_action(state.pipeline.pipeline(), samples.len()) {
                BoundaryAction::FinalizeStream => send_stream_input(state, StreamInput::Stop),
                BoundaryAction::CancelStream => send_stream_input(state, StreamInput::Reset),
                BoundaryAction::QueueFinal => {
                    state.worker_busy.store(true, Ordering::SeqCst);
                    state.pending_finals.fetch_add(1, Ordering::SeqCst);
                    queue_job(state, samples, true, stream_pos);
                }
                BoundaryAction::DropNoise => {}
            }
        } else if !state.pipeline.is_streaming()
            && state.samples_since_tick >= TICK_SAMPLES
            && !state.worker_busy.load(Ordering::SeqCst)
            && state.pending_finals.load(Ordering::SeqCst) == 0
            && partial_affordable(state)
        {
            state.worker_busy.store(true, Ordering::SeqCst);
            state.samples_since_tick = 0;
            let samples = state.segment.clone();
            queue_job(state, samples, false, stream_pos);
        }
    });
}

fn partial_affordable(state: &LiveSubtitleState) -> bool {
    let rtf = state.rtf_milli.load(Ordering::SeqCst) as f32 / 1000.0;
    let segment_secs = state.segment.len() as f32 / SAMPLE_RATE as f32;
    segment_secs * rtf <= MAX_PARTIAL_COST_SECS
}

pub fn merge_fits(current_len: usize, next_len: usize, cap: usize) -> bool {
    current_len.saturating_add(next_len) <= cap
}

/// Visible trace of a batch job that could not be transcribed (no engine
/// loaded yet, or the transcription itself failed). A lost final is
/// user-visible data loss, so the next delivered final is preceded by the
/// gap marker — the same signal the lag-drop path uses. A lost partial is
/// ephemeral (the next partial, or the final, supersedes it) and leaves
/// no marker. Both losses are always logged by the caller.
pub fn lost_job_marks_gap(is_final: bool) -> bool {
    is_final
}

#[cfg(test)]
mod tests {
    use super::*;

    // Piece M2: the batch route is how a non-streaming model — the
    // Cohere Nano over CrispASR since M1 — serves live subtitles.
    // The selection lives or dies in these four combinations and in
    // the stream-failure degradation; pin them so a refactor of the
    // pipeline state cannot silently reroute the Nano to streaming
    // (which its runtime refuses) or strand subtitles with no engine.
    #[test]
    fn loaded_streaming_model_streams() {
        let state = SubtitlePipelineState::new(true, true);
        assert_eq!(state.pipeline(), SubtitlePipeline::Streaming);
        assert!(state.is_streaming());
    }

    #[test]
    fn loaded_batch_model_takes_the_batch_pipeline() {
        let state = SubtitlePipelineState::new(true, false);
        assert_eq!(state.pipeline(), SubtitlePipeline::Batch);
        assert!(!state.is_streaming());
    }

    #[test]
    fn unloaded_engine_takes_the_batch_pipeline() {
        for streaming in [true, false] {
            let state = SubtitlePipelineState::new(false, streaming);
            assert_eq!(state.pipeline(), SubtitlePipeline::Batch);
        }
    }

    #[test]
    fn stream_failure_degrades_to_batch_once() {
        let mut state = SubtitlePipelineState::new(true, true);
        assert!(state.on_stream_failure());
        assert_eq!(state.pipeline(), SubtitlePipeline::Batch);
        assert!(!state.on_stream_failure());
    }

    #[test]
    fn batch_boundaries_queue_finals_and_drop_noise() {
        assert_eq!(
            boundary_action(SubtitlePipeline::Batch, MIN_SEGMENT_SAMPLES),
            BoundaryAction::QueueFinal
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Batch, MIN_SEGMENT_SAMPLES - 1),
            BoundaryAction::DropNoise
        );
    }

    #[test]
    fn exact_fit_appended() {
        assert!(merge_fits(100, 50, 150));
    }

    #[test]
    fn one_sample_over_starts_new_group() {
        assert!(!merge_fits(100, 51, 150));
    }

    #[test]
    fn empty_group_takes_first_segment() {
        assert!(merge_fits(0, 150, 150));
        assert!(merge_fits(0, 1, 150));
    }

    #[test]
    fn order_preserved_single_merge() {
        assert!(merge_fits(0, 60, 100));
        assert!(merge_fits(60, 40, 100));
        assert!(!merge_fits(60, 41, 100));
    }

    #[test]
    fn lost_final_marks_a_gap() {
        assert!(lost_job_marks_gap(true));
    }

    #[test]
    fn lost_partial_leaves_no_gap() {
        assert!(!lost_job_marks_gap(false));
    }

    fn feed(vad: &mut SubtitleVad, rms: f32, blocks: usize) -> usize {
        (0..blocks).filter(|_| vad.observe(rms)).count()
    }

    #[test]
    fn vad_detects_speech_in_digital_silence() {
        let mut vad = SubtitleVad::new();
        assert!(!vad.observe(0.0));
        assert!(vad.observe(0.05));
        assert!(!vad.observe(0.0));
    }

    #[test]
    fn vad_adapts_to_constant_background_music() {
        let mut vad = SubtitleVad::new();
        for _ in 0..(VAD_WINDOW_BLOCKS + 10) {
            vad.observe(0.02);
        }
        assert!(!vad.observe(0.02), "steady music must become background");
        assert!(vad.observe(0.08), "speech over the music must be detected");
        assert!(!vad.observe(0.02), "the pause back to music is silence");
        assert!(vad.noise_floor() > 0.014);
    }

    #[test]
    fn vad_adapts_to_low_background_hum() {
        let mut vad = SubtitleVad::new();
        for _ in 0..(VAD_WINDOW_BLOCKS + 10) {
            vad.observe(0.006);
        }
        assert!(!vad.observe(0.006));
        assert!(vad.observe(0.05));
    }

    #[test]
    fn vad_isolated_peak_does_not_poison_the_floor() {
        let mut vad = SubtitleVad::new();
        feed(&mut vad, 0.001, VAD_WINDOW_BLOCKS + 10);
        let before = vad.noise_floor();
        assert!(vad.observe(0.9), "a loud transient is itself sound");
        feed(&mut vad, 0.001, VAD_WINDOW_BLOCKS);
        assert!(vad.noise_floor() < before + 0.005);
        assert!(
            vad.observe(0.03),
            "normal speech after the peak is detected"
        );
    }

    #[test]
    fn vad_floor_is_clamped() {
        let mut vad = SubtitleVad::new();
        feed(&mut vad, 0.5, VAD_WINDOW_BLOCKS * 4);
        assert!(vad.noise_floor() <= MAX_NOISE_FLOOR_RMS + f32::EPSILON);
        assert!(vad.observe(1.0));
    }

    #[test]
    fn vad_sustained_speech_does_not_inflate_floor() {
        let mut vad = SubtitleVad::new();
        feed(&mut vad, 0.002, VAD_WINDOW_BLOCKS);
        let baseline = vad.noise_floor();

        assert_eq!(
            feed(&mut vad, 0.08, VAD_WINDOW_BLOCKS * 2),
            VAD_WINDOW_BLOCKS * 2
        );
        assert_eq!(
            feed(&mut vad, 0.025, VAD_WINDOW_BLOCKS * 2),
            VAD_WINDOW_BLOCKS * 2
        );
        assert!((vad.noise_floor() - baseline).abs() < 1e-6);
    }

    #[test]
    fn vad_ignores_non_finite_rms() {
        let mut vad = SubtitleVad::new();
        assert!(!vad.observe(f32::NAN));
        assert!(!vad.observe(f32::INFINITY));
        assert!(vad.noise_floor().is_finite());
        assert!(vad.observe(0.05));
    }

    #[test]
    fn pipeline_needs_both_engine_and_streaming_model() {
        assert_eq!(
            SubtitlePipelineState::new(true, true).pipeline(),
            SubtitlePipeline::Streaming
        );
        assert_eq!(
            SubtitlePipelineState::new(true, false).pipeline(),
            SubtitlePipeline::Batch
        );
        assert_eq!(
            SubtitlePipelineState::new(false, true).pipeline(),
            SubtitlePipeline::Batch
        );
        assert_eq!(
            SubtitlePipelineState::new(false, false).pipeline(),
            SubtitlePipeline::Batch
        );
    }

    #[test]
    fn stream_failure_degrades_one_way() {
        let mut state = SubtitlePipelineState::new(true, true);
        assert!(state.is_streaming());
        assert!(
            state.on_stream_failure(),
            "the first failure flips the mode"
        );
        assert!(!state.is_streaming());
        assert!(
            !state.on_stream_failure(),
            "a later failure must not report another change (single log line)"
        );
        let mut batch = SubtitlePipelineState::new(false, true);
        assert!(!batch.on_stream_failure());
        assert_eq!(batch.pipeline(), SubtitlePipeline::Batch);
    }

    #[test]
    fn stream_failure_clears_sender_and_disconnects_worker() {
        let mut pipeline = SubtitlePipelineState::new(true, true);
        let (tx, rx) = crossbeam_channel::unbounded::<StreamInput>();
        let mut slot = Some(tx);
        assert!(clear_stream_on_failure(&mut pipeline, &mut slot));
        assert!(!pipeline.is_streaming());
        assert!(slot.is_none());
        assert!(matches!(
            rx.try_recv(),
            Err(crossbeam_channel::TryRecvError::Disconnected)
        ));
    }

    #[test]
    fn streaming_boundary_actions() {
        assert_eq!(
            boundary_action(SubtitlePipeline::Streaming, MIN_SEGMENT_SAMPLES),
            BoundaryAction::FinalizeStream
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Streaming, MAX_SEGMENT_SAMPLES),
            BoundaryAction::FinalizeStream
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Streaming, MIN_SEGMENT_SAMPLES - 1),
            BoundaryAction::CancelStream
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Streaming, 0),
            BoundaryAction::CancelStream
        );
    }

    #[test]
    fn batch_boundary_actions() {
        assert_eq!(
            boundary_action(SubtitlePipeline::Batch, MIN_SEGMENT_SAMPLES),
            BoundaryAction::QueueFinal
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Batch, MAX_SEGMENT_SAMPLES),
            BoundaryAction::QueueFinal
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Batch, MIN_SEGMENT_SAMPLES - 1),
            BoundaryAction::DropNoise
        );
        assert_eq!(
            boundary_action(SubtitlePipeline::Batch, 0),
            BoundaryAction::DropNoise
        );
    }

    #[test]
    fn batch_pipeline_never_uses_stream_actions() {
        for len in [
            0,
            1,
            MIN_SEGMENT_SAMPLES - 1,
            MIN_SEGMENT_SAMPLES,
            MAX_SEGMENT_SAMPLES,
            MAX_SEGMENT_SAMPLES * 2,
        ] {
            assert!(
                matches!(
                    boundary_action(SubtitlePipeline::Batch, len),
                    BoundaryAction::QueueFinal | BoundaryAction::DropNoise
                ),
                "batch must stay on the batch path for {len} samples"
            );
        }
    }

    #[test]
    fn generation_mismatch_rejects_stale_callbacks() {
        assert!(generation_is_current(7, 7));
        assert!(!generation_is_current(6, 7));
        assert!(!generation_is_current(7, 8));
        assert!(!generation_is_current(0, u32::MAX));
    }

    #[test]
    fn sentence_punctuation_detected_across_scripts() {
        for text in ["Hola.", "你好。", "¿Qué?", "¡Ya!", "Well!", "End…"] {
            assert!(ends_with_sentence_punct(text), "{text}");
        }
    }

    #[test]
    fn sentence_punctuation_negative_cases() {
        for text in [
            "3.14",
            "U.S.",
            "A.",
            "version 2.0",
            "sin puntuacion",
            "",
            "   ",
        ] {
            assert!(!ends_with_sentence_punct(text), "{text}");
        }
    }

    #[test]
    fn clause_punctuation_detected() {
        for text in ["hola,", "你好，", "uno、", "a; b:", "x：", "y—"] {
            assert!(ends_with_clause_punct(text), "{text}");
        }
        assert!(!ends_with_clause_punct("hola."));
        assert!(!ends_with_clause_punct("hola"));
    }

    #[test]
    fn full_silence_or_hard_cap_always_finalizes() {
        assert!(should_finalize_segment(
            8_000,
            FINALIZE_SILENCE_SAMPLES,
            "hola"
        ));
        assert!(should_finalize_segment(MAX_SEGMENT_SAMPLES, 0, ""));
    }

    #[test]
    fn sentence_terminator_ends_early_with_short_pause() {
        assert!(should_finalize_segment(
            8_000,
            EARLY_SENTENCE_SILENCE_SAMPLES,
            "Hola."
        ));
        assert!(should_finalize_segment(
            8_000,
            EARLY_SENTENCE_SILENCE_SAMPLES,
            "你好。"
        ));
    }

    #[test]
    fn sentence_terminator_without_pause_or_terminator_does_not_cut() {
        assert!(!should_finalize_segment(8_000, 1_000, "Hola."));
        assert!(!should_finalize_segment(
            8_000,
            EARLY_SENTENCE_SILENCE_SAMPLES,
            "Hola"
        ));

        assert!(!should_finalize_segment(
            8_000,
            EARLY_SENTENCE_SILENCE_SAMPLES,
            "3.14"
        ));
        assert!(!should_finalize_segment(
            8_000,
            EARLY_SENTENCE_SILENCE_SAMPLES,
            "U.S."
        ));
    }

    #[test]
    fn clause_split_needs_length_punctuation_and_pause() {
        assert!(should_finalize_segment(
            CLAUSE_SPLIT_MIN_SEGMENT_SAMPLES,
            CLAUSE_SPLIT_SILENCE_SAMPLES,
            "hola,"
        ));
        assert!(!should_finalize_segment(
            CLAUSE_SPLIT_MIN_SEGMENT_SAMPLES - 1,
            CLAUSE_SPLIT_SILENCE_SAMPLES,
            "hola,"
        ));
        assert!(!should_finalize_segment(
            CLAUSE_SPLIT_MIN_SEGMENT_SAMPLES + 4_000,
            CLAUSE_SPLIT_SILENCE_SAMPLES - 1,
            "hola,"
        ));
        assert!(!should_finalize_segment(
            CLAUSE_SPLIT_MIN_SEGMENT_SAMPLES + 4_000,
            CLAUSE_SPLIT_SILENCE_SAMPLES,
            "hola"
        ));
    }

    #[test]
    fn forced_cut_carries_tail_only_in_batch_mode() {
        let mut batch_samples: Vec<f32> = (0..10_000).map(|i| i as f32 * 0.0001).collect();
        let batch_original_len = batch_samples.len();
        let tail = split_forced_cut(SubtitlePipeline::Batch, &mut batch_samples);

        assert!(!tail.is_empty() || batch_samples.is_empty());
        assert_eq!(batch_samples.len() + tail.len(), batch_original_len);

        let mut stream_samples: Vec<f32> = (0..10_000).map(|i| i as f32 * 0.0001).collect();
        let stream_original_len = stream_samples.len();
        let stream_tail = split_forced_cut(SubtitlePipeline::Streaming, &mut stream_samples);

        assert!(stream_tail.is_empty());
        assert_eq!(stream_samples.len(), stream_original_len);
    }
}
