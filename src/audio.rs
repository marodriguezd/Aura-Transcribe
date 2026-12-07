use std::sync::atomic::{AtomicU32, Ordering};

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
        let chunks = samples.chunks_exact(8);
        let remainder = chunks.remainder();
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
