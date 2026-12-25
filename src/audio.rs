use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::time::Instant;

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use jni::JNIEnv;
use jni::objects::JObject;

use crate::engine;
use crate::jni_util::JvmGlobalRef;

pub fn update_noise_floor(noise_floor_bits: &AtomicU32, level: f32) {
    let mut current_bits = noise_floor_bits.load(Ordering::Relaxed);
    loop {
        let current_val = f32::from_bits(current_bits);
        let new_val = (current_val * 0.95 + level * 0.05).clamp(0.0, 1.0);
        match noise_floor_bits.compare_exchange_weak(
            current_bits,
            new_val.to_bits(),
            Ordering::Relaxed,
            Ordering::Relaxed,
        ) {
            Ok(_) => break,
            Err(b) => current_bits = b,
        }
    }
}

#[inline]
pub fn fast_sum_squares(samples: &[f32]) -> f32 {
    #[cfg(target_arch = "aarch64")]
    {
        use std::arch::aarch64::*;
        let len = samples.len();
        let ptr = samples.as_ptr();
        let mut i = 0;

        // SAFETY: NEON is baseline on the arm64 target this app ships (+neon is
        // pinned in .cargo/config.toml), so these intrinsics always have a CPU.
        let mut acc0 = unsafe { vdupq_n_f32(0.0) };
        let mut acc1 = unsafe { vdupq_n_f32(0.0) };
        let mut acc2 = unsafe { vdupq_n_f32(0.0) };
        let mut acc3 = unsafe { vdupq_n_f32(0.0) };

        while i + 16 <= len {
            // SAFETY: i + 16 <= len keeps all four 4-lane loads inside the slice.
            unsafe {
                let v0 = vld1q_f32(ptr.add(i));
                let v1 = vld1q_f32(ptr.add(i + 4));
                let v2 = vld1q_f32(ptr.add(i + 8));
                let v3 = vld1q_f32(ptr.add(i + 12));

                acc0 = vfmaq_f32(acc0, v0, v0);
                acc1 = vfmaq_f32(acc1, v1, v1);
                acc2 = vfmaq_f32(acc2, v2, v2);
                acc3 = vfmaq_f32(acc3, v3, v3);
            }
            i += 16;
        }

        // SAFETY: the accumulators are live NEON registers from the same function.
        let mut acc = unsafe {
            let sum01 = vaddq_f32(acc0, acc1);
            let sum23 = vaddq_f32(acc2, acc3);
            vaddq_f32(sum01, sum23)
        };

        while i + 4 <= len {
            // SAFETY: i + 4 <= len keeps this 4-lane load inside the slice.
            unsafe {
                let v = vld1q_f32(ptr.add(i));
                acc = vfmaq_f32(acc, v, v);
            }
            i += 4;
        }

        // SAFETY: the accumulator is a live NEON register from the same function.
        let mut total = unsafe { vaddvq_f32(acc) };

        while i < len {
            // SAFETY: the loop condition bounds i by len, so ptr.add(i) is in range.
            let x = unsafe { *ptr.add(i) };
            total += x * x;
            i += 1;
        }

        total
    }

    #[cfg(not(target_arch = "aarch64"))]
    {
        let (chunks, remainder) = samples.as_chunks::<8>();
        let mut sums = [0.0f32; 8];

        for chunk in chunks {
            for (sum, &x) in sums.iter_mut().zip(chunk) {
                *sum += x * x;
            }
        }

        let mut total =
            (sums[0] + sums[1]) + (sums[2] + sums[3]) + (sums[4] + sums[5]) + (sums[6] + sums[7]);
        for &x in remainder {
            total += x * x;
        }
        total
    }
}

#[inline]
pub fn fast_rms(samples: &[f32]) -> f32 {
    if samples.is_empty() {
        return 0.0;
    }
    let sum = fast_sum_squares(samples);
    if sum <= 0.0 || !sum.is_finite() {
        return 0.0;
    }
    (sum / samples.len() as f32).sqrt()
}

pub fn find_quietest_split(samples: &[f32], from: usize, to: usize) -> usize {
    const WIN: usize = 1_600;

    if from + WIN > to {
        return to;
    }

    let mut energy: f64 = fast_sum_squares(&samples[from..from + WIN]) as f64;
    let mut best_pos = to;
    let mut best_energy = f64::MAX;
    let mut i = from;
    while i + WIN <= to {
        if energy < best_energy {
            best_energy = energy;
            best_pos = i + WIN / 2;
        }
        let step = WIN / 2;
        if i + WIN + step > to {
            break;
        }
        let leaving = fast_sum_squares(&samples[i..i + step]) as f64;
        let entering = fast_sum_squares(&samples[i + WIN..i + WIN + step]) as f64;
        energy -= leaving;
        energy += entering;
        if energy < 0.0 {
            energy = 0.0;
        }
        i += step;
    }
    best_pos
}

pub struct SendStream(#[allow(dead_code)] pub cpal::Stream);
// SAFETY: the wrapped stream is *used* exactly once — `play()`,
// inside `open_mic_16k_mono`, on the thread that built it, before
// this wrapper exists. Afterwards the wrapper is only stored
// inside Mutex-protected session state (`recog_service`,
// `voice_session`), so no two threads ever touch it at once, and
// the only cross-thread operation is its destruction: a holder
// drops the `Option<SendStream>` on whichever thread finalizes
// the session. The Android cpal backend (AAudio through oboe)
// permits closing a stream from a thread other than its creator,
// which is what makes that drop sound (tanda C, Rust M2). If a
// future backend ever required creator-thread destruction, this
// impl would have to go and the stream would need a
// thread-confined owner instead.
unsafe impl Send for SendStream {}

pub enum MicError {
    NoDevice,
    Open(String),
    Play(String),
}

impl std::fmt::Display for MicError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            MicError::NoDevice => write!(f, "no microphone available. Check permissions."),
            MicError::Open(e) => write!(f, "failed to open microphone: {}", e),
            MicError::Play(e) => write!(f, "failed to start microphone: {}", e),
        }
    }
}

pub fn open_mic_16k_mono<D, E>(on_data: D, on_error: E) -> Result<SendStream, MicError>
where
    D: FnMut(&[f32], &cpal::InputCallbackInfo) + Send + 'static,
    E: FnMut(cpal::StreamError) + Send + 'static,
{
    let host = cpal::default_host();
    let device = host.default_input_device().ok_or(MicError::NoDevice)?;
    let config = cpal::StreamConfig {
        channels: 1,
        sample_rate: cpal::SampleRate(16_000),
        buffer_size: cpal::BufferSize::Default,
    };
    let stream = device
        .build_input_stream(&config, on_data, on_error, None)
        .map_err(|e| MicError::Open(e.to_string()))?;
    stream.play().map_err(|e| MicError::Play(e.to_string()))?;
    Ok(SendStream(stream))
}

pub struct EndpointVad {
    started_at: Instant,
    min_level: f32,
    margin: f32,
    min_run_samples: usize,
    last_voice_ms: AtomicU64,
    noise_floor_bits: AtomicU32,
    speech_started: AtomicBool,
    speech_run_samples: AtomicUsize,
}

impl EndpointVad {
    pub fn new(min_level: f32, margin: f32, min_run_samples: usize) -> Self {
        Self {
            started_at: Instant::now(),
            min_level,
            margin,
            min_run_samples,
            last_voice_ms: AtomicU64::new(0),
            noise_floor_bits: AtomicU32::new(0.0f32.to_bits()),
            speech_started: AtomicBool::new(false),
            speech_run_samples: AtomicUsize::new(0),
        }
    }

    pub fn observe(&self, data_len: usize, level: f32) -> bool {
        let floor = f32::from_bits(self.noise_floor_bits.load(Ordering::Relaxed));
        if level > self.min_level && level > floor + self.margin {
            if self.speech_started.load(Ordering::Acquire) {
                self.last_voice_ms
                    .store(self.elapsed_ms(), Ordering::Release);
            } else {
                let run = self
                    .speech_run_samples
                    .fetch_add(data_len, Ordering::SeqCst)
                    + data_len;
                if run >= self.min_run_samples {
                    self.last_voice_ms
                        .store(self.elapsed_ms(), Ordering::Release);
                    return !self.speech_started.swap(true, Ordering::AcqRel);
                }
            }
            return false;
        }
        if !self.speech_started.load(Ordering::SeqCst) {
            self.speech_run_samples.store(0, Ordering::SeqCst);
        }
        update_noise_floor(&self.noise_floor_bits, level);
        false
    }

    pub fn started_talking(&self) -> bool {
        self.speech_started.load(Ordering::Acquire)
    }

    pub fn elapsed_ms(&self) -> u64 {
        self.started_at.elapsed().as_millis() as u64
    }

    pub fn expired(&self, silence_ms: u64, no_speech_ms: u64, max_ms: u64) -> bool {
        let elapsed_ms = self.elapsed_ms();
        if elapsed_ms >= max_ms {
            return true;
        }
        if self.started_talking() {
            elapsed_ms.saturating_sub(self.last_voice_ms.load(Ordering::Acquire)) >= silence_ms
        } else {
            elapsed_ms >= no_speech_ms
        }
    }

    #[cfg(test)]
    pub fn samples_run(&self) -> usize {
        self.speech_run_samples.load(Ordering::SeqCst)
    }

    #[cfg(test)]
    pub fn noise_floor(&self) -> f32 {
        f32::from_bits(self.noise_floor_bits.load(Ordering::Relaxed))
    }
}

pub enum StreamOutcome {
    Completed {
        text: String,
        captured: bool,
    },
    Canceled,
    Skipped,
    Failed {
        message: String,
        handed_off: bool,
        fallback: Option<Result<String, String>>,
    },
}

pub fn stop_streaming(stream_lock: &Mutex<()>, streaming_active: &AtomicBool) {
    let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
    streaming_active.store(false, Ordering::SeqCst);
}

fn restore_audio(buffer: &Mutex<Vec<f32>>, local: &[f32]) {
    if local.is_empty() {
        return;
    }
    let mut pending = buffer.lock().unwrap_or_else(|p| p.into_inner());
    let tail = std::mem::take(&mut *pending);
    pending.extend_from_slice(local);
    pending.extend_from_slice(&tail);
}

#[allow(clippy::too_many_arguments)]
pub fn run_streaming_pump<F, C, P>(
    env: &mut JNIEnv,
    live: F,
    cancelled: C,
    target: &JvmGlobalRef,
    buffer: &Mutex<Vec<f32>>,
    rx: &crossbeam_channel::Receiver<engine::StreamCmd>,
    stream_lock: &Mutex<()>,
    streaming_active: &AtomicBool,
    mut on_partial: P,
) -> StreamOutcome
where
    F: Fn() -> bool,
    C: Fn() -> bool,
    P: FnMut(&mut JNIEnv, &JObject, &str),
{
    // The wait sleeps on the engine's publish condvar (Rust
    // B12), the same mechanism the load path uses, instead of
    // this pump's own polling loop.
    let engine_arc = match engine::wait_engine(&live) {
        Some(e) => e,
        None => return StreamOutcome::Skipped,
    };

    {
        let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
        if !live() || !engine::is_streaming_capable() {
            return StreamOutcome::Skipped;
        }
        streaming_active.store(true, Ordering::SeqCst);
    }

    let obj = target.as_obj();
    let mut local: Vec<f32> = Vec::with_capacity(30 * 16_000);
    let result = {
        let mut drain = |chunk: &mut Vec<f32>| {
            {
                let mut pending = buffer.lock().unwrap_or_else(|p| p.into_inner());
                chunk.extend(pending.drain(..));
            }
            local.extend_from_slice(chunk);
        };
        let mut partial = |text: &str| {
            let _ = env.with_local_frame(16, |local_env| {
                on_partial(local_env, obj, text);
                Ok::<(), jni::errors::Error>(())
            });
        };
        engine::transcribe_stream_shared(&engine_arc, rx, &mut drain, &mut partial)
    };

    match result {
        Ok(text) => {
            stop_streaming(stream_lock, streaming_active);
            StreamOutcome::Completed {
                text,
                captured: !local.is_empty(),
            }
        }
        Err(message) if message == "Canceled" => {
            stop_streaming(stream_lock, streaming_active);
            StreamOutcome::Canceled
        }
        Err(message) => {
            let handed_off = {
                let _guard = stream_lock.lock().unwrap_or_else(|p| p.into_inner());
                streaming_active.store(false, Ordering::SeqCst);
                let handed_off = live();
                if handed_off {
                    restore_audio(buffer, &local);
                }
                handed_off
            };
            let fallback = if handed_off || cancelled() || local.is_empty() {
                None
            } else {
                Some(engine::transcribe_shared(&engine_arc, local))
            };
            StreamOutcome::Failed {
                message,
                handed_off,
                fallback,
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn returns_to_when_window_does_not_fit() {
        let samples = vec![0.0; 100];
        assert_eq!(find_quietest_split(&samples, 0, 100), 100);
    }

    #[test]
    fn empty_range_returns_to() {
        let samples: Vec<f32> = vec![];
        assert_eq!(find_quietest_split(&samples, 0, 0), 0);
    }

    #[test]
    fn flat_signal_returns_first_window_center() {
        let samples = vec![1.0f32; 3200];
        assert_eq!(find_quietest_split(&samples, 0, 3200), 800);
    }

    #[test]
    fn quietest_window_center_selected() {
        let mut samples = vec![1.0f32; 4800];
        for s in &mut samples[1600..3200] {
            *s = 0.0;
        }
        assert_eq!(find_quietest_split(&samples, 0, 4800), 2400);
    }

    #[test]
    fn scan_is_bounded_to_from_to_window() {
        let mut samples = vec![1.0f32; 6400];
        for s in &mut samples[4000..6400] {
            *s = 0.0;
        }

        assert_eq!(find_quietest_split(&samples, 0, 3200), 800);
    }

    #[test]
    fn fast_sum_squares_edge_cases() {
        assert_eq!(fast_sum_squares(&[]), 0.0);
        assert_eq!(fast_sum_squares(&[0.0]), 0.0);
        assert_eq!(fast_sum_squares(&[2.0]), 4.0);
        assert_eq!(fast_sum_squares(&[1.0, 2.0, 3.0]), 14.0);

        for len in [7, 15, 17, 33, 65, 1024] {
            let data: Vec<f32> = (0..len).map(|i| (i as f32) * 0.1).collect();
            let expected: f32 = data.iter().map(|&x| x * x).sum();
            let actual = fast_sum_squares(&data);
            let diff = (actual - expected).abs();
            let tol = (expected.abs() * 1e-5).max(1e-3);
            assert!(
                diff <= tol,
                "len {}: actual {} != expected {}",
                len,
                actual,
                expected
            );
        }
    }

    #[test]
    fn fast_rms_computes_correctly() {
        assert_eq!(fast_rms(&[]), 0.0);
        let samples = vec![2.0f32; 100];
        assert!((fast_rms(&samples) - 2.0).abs() < 1e-5);

        let alternating = vec![1.0f32, -1.0f32, 1.0f32, -1.0f32];
        assert!((fast_rms(&alternating) - 1.0).abs() < 1e-5);
    }
}
