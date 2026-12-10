# Waveform display gain (branch doc)

> Branch: `feat/waveform-gain` (from `main` `e591be3`). No push, no PR, no tag.
> Request: Miguel, on `A059` with the current build (10 Dec 2026), dictating
> with Aura itself — the capsule's audio bars look far too subtle: "el gráfico
> de ondas debería ser un pelín más exagerado, que la ganancia sea más alta;
> se ve como muy sutil". His capture shows the centre pill drawing a row of
> near-flat dots while he is speaking.

## 1. Where the level comes from (unchanged)

- The engine (`src/voice_session.rs`, **not touched**) computes a linear RMS
  per capture chunk and reports `level = clamp(rms * 6, 0, 1)` through the
  JNI callback `onAudioLevel(float, int)`, throttled to one callback every
  ≥ 50 ms. The level has real dynamics — it is not constant — but normal
  speech lands low in the range (roughly 0.15–0.45).
- `FloatingOverlayService.onAudioLevel` forwards it verbatim to
  `WaveformView.setLevel` on the two overlay waveform views (bubble centre
  piece, 56×24 dp, and the expanded card's header, 28×18 dp).
- `WaveformView` is **overlay-only**: the IME and the voice popup draw their
  level with `MicLevelView`, a different view, so nothing here changes the
  frozen IME surface. No JNI, no engine, no new parameter was needed.

## 2. The mapping before

`WaveformEnvelope.target` was purely linear:

```
target = clamp(level, 0, 1) * weight(i) * organic(i, t)
```

with `weight` peaking at 1 on the centre bar and falling to 0.45 at the
edges, and the bar height interpolated between a floor of
`barWidth * 1.15` (≈ 4.1 dp in the pill) and 92% of the view height
(≈ 22 dp). At a typical speech level of 0.2 the centre bar reached
4.1 + 17.9 × 0.2 ≈ 7.7 dp and the edge bars ≈ 5.7 dp against a 3.5 dp bar
width — a row of short, near-square stubs. That is exactly the "flat dots"
in Miguel's capture: the mapping wasted the top two thirds of the pill.

## 3. The mapping now

A pure shaping stage, `WaveformEnvelope.shape(level)`, sits in front of the
same weight/organic/follower pipeline:

```
shape(level) = 1 − exp(−SOFT_KNEE × DISPLAY_GAIN × clamp(level, 0, 1))
DISPLAY_GAIN = 1.75   SOFT_KNEE = 2.2
```

| Engine level | Before (centre bar) | Now (centre bar) |
|---|---|---|
| 0.05 (quiet) | 0.05 | 0.175 |
| 0.10 | 0.10 | 0.320 |
| 0.20 | 0.20 | 0.537 |
| 0.30 | 0.30 | 0.685 |
| 0.50 | 0.50 | 0.854 |
| 0.70 | 0.70 | 0.933 |
| 1.00 (peak) | 1.00 | 0.979 |

Why this curve:

- **Gain first** (×1.75) lifts the speech band into the visible range.
- **Exponential soft saturation** instead of a hard clamp: it is monotonic,
  exactly 0 at silence, and always below 1, so loud peaks approach full
  height (~0.98) without ever pinning flat — no constant clipping — while
  the top end compresses (a 0.7→0.9 step moves the bar ~0.04, a 0.1→0.3
  step ~0.37), which keeps the wave dancing instead of slamming.
- The follower (attack 45/s, decay 12/s), the weight envelope and the
  organic modulation are untouched, so the wave keeps its established
  motion character — only taller.

Bar geometry gets one supporting tweak in `WaveformView`: `GAP_RATIO`
0.85 → 0.65. In the 56 dp pill the bars grow from ≈ 3.5 dp to ≈ 3.8 dp
wide with ≈ 2.5 dp gaps, so at speech amplitudes they read as bars of a
wave, not as separated dots. Bar count (9), pill size and
`MAX_BAR_HEIGHT_FRACTION` (0.92) are unchanged.

Idle/resting behaviour is untouched: with no level the view still breathes
at `IDLE_LEVEL` 0.16 through `idleTarget`, which deliberately does not pass
through `shape` — resting subtlety is fine; only dictation was too quiet.

## 4. Tests

`WaveformEnvelopeTest` gains the shaping contract (run in CI; no `javac`
on this host):

- `shapingIsZeroAtSilence` — shape(0) and shape(negative) are exactly 0.
- `shapingExpandsQuietSpeech` — shape(0.05) > 0.15, shape(0.2) > 0.5.
- `shapingIsMonotonicAndNeverPinsAtFullScale` — strictly increasing over
  0→1, shape(1) in (0.95, 1).
- `shapingCompressesTheTopEnd` — the 0.7→0.9 step is smaller than the
  0.1→0.3 step.
- `speechLevelTargetsBeatTheOldLinearMap` — the centre bar at level 0.25
  targets > 0.4 at all times (was ≤ 0.25).
- `theTargetStaysWithinTheUnitRange` replaces
  `theTargetNeverExceedsTheInputLevel`: that test encoded the old linear
  contract (target ≤ raw level), which the gain deliberately breaks; the
  new contract is target ∈ [0, 1] for any input level.

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/marodriguezd/auratranscribe/WaveformEnvelope.java` | `DISPLAY_GAIN` / `SOFT_KNEE` constants, new pure `shape(level)`, `target` routes through it; class doc updated. |
| `app/src/main/java/com/marodriguezd/auratranscribe/WaveformView.java` | `GAP_RATIO` 0.85 → 0.65 (thicker bars, same pill size). |
| `app/src/test/java/com/marodriguezd/auratranscribe/WaveformEnvelopeTest.java` | 5 new shaping tests; 1 linear-contract test replaced by the unit-range contract. |
| `docs/ui/waveform-gain.md` | This doc. |
| `progress.md` | §1 / §2.P / §6. |

Deliberately untouched: `src/voice_session.rs` and every Rust/JNI surface,
`FloatingOverlayService` (the level is forwarded verbatim, as before),
`MicLevelView` (IME / popup / mic test), `RustInputMethodService.java`,
`ime_layout.xml`, `bg_dictation_card.xml`, the idle envelope, the follower
rates, strings (none needed, so no locale changes).

## 6. Verification

Local (this host has no Java/Rust toolchain, so the JUnit run goes
through CI):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- The shaping constants were cross-checked numerically against every new
  test assertion before committing.

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. Dictate at normal volume with Nemotron: the centre bars should live in
   the middle-to-upper range of the pill, visibly dancing with the voice —
   no more flat dot row.
2. Speak louder / shout a syllable: bars approach full height but keep
   moving (no frozen full-height row).
3. Pause mid-dictation: bars fall back smoothly and the wave returns to
   the gentle idle breathing after the level timeout.
4. Same check with Parakeet (levels only while it captures): same lively
   wave, spinner/dimmed-wave processing state unchanged.
5. Expand the card: the small header waveform (28×18 dp) shows the same
   gain, bars still separated and readable.
6. Resting bubble: idle breathing unchanged (subtle on purpose), Aura
   mark and badges untouched.
7. TalkBack / animations disabled: the static envelope still reflects the
   shaped level (no animation required to see a tall wave).
