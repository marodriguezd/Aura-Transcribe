# Model picker grades & device recommendation

How Aura helps the user pick a speech model, Handy-style: a per-language
grade (A–F) on every downloadable model, "Fastest" / "Most accurate" /
"Recommended" badges, and a first-run recommendation that depends on the
phone itself.

## 1. Per-language grades (`ModelLanguageGrades`)

Each of the 9 models linked from `ModelsActivity` has a grade for the
user's current language (the `model_language` marker, or the device
locale when it is `auto`/unset):

- **A** — best accuracy class for that language.
- **B** — strong support.
- **C** — supported but basic: a small model, or a second-tier locale.
- **F** — not supported. The line reads "Not supported in …" instead of
  a grade.
- A model whose language list was never verified gets no grade at all
  (the line is hidden). Omitting beats inventing.

The grade table is static data with the source per model:

| Model | Languages (verified against the upstream model card) | Grade |
|---|---|---|
| Parakeet TDT 110M | English only | C in en |
| Canary 180M Flash | en, de, es, fr (4) | B |
| SenseVoice Small | zh, yue, en, ja, ko (5); B in zh/yue, C in en/ja/ko | B/C |
| Whisper Small | 99 languages (all) | B |
| Nemotron 3.5 Streaming 0.6B | 19 transcription-ready locales: B; 13 broad-coverage: C; 8 adaptation-ready (el, lt, lv, mt, sl, he, th, nn): F — tokenizer-only, needs fine-tuning | B/C/F |
| Parakeet TDT 0.6B v3 | 25 European languages | B |
| Whisper Large-v3-Turbo | 99 languages (all) | A |
| Qwen3-ASR 0.6B | 30 languages; A in en/es ("best in English and Spanish"), B in the other 28 | A/B |
| Cohere Transcribe 2 Nano | 14 languages: en, fr, de, es, it, pt, nl, pl, el, ar, ja, zh, vi, ko (card of CohereLabs/cohere-transcribe-2.0-nano; the entry replaced Cohere Transcribe 03-2026 in the 1.3.10 migration, 2026-12-20) | A |

Accuracy-class claims come from the upstream cards and Aura's own model
descriptions: Whisper Turbo is "the most accurate in this list", Cohere
"highest local accuracy" / "best-in-class … in 14 languages", Qwen3
"best in English and Spanish". The Nano's A is also backed by Aura's own
2026-12-19 A/B: at the same size class it beat the shipped Parakeet in
EN and ES WER on desktop and on the maintainer's phone.

Badges, computed per language:

- **Fastest** — the smallest download among the models that support the
  language (size is the on-phone proxy for speed): Parakeet 110M in
  English, Canary in de/es/fr, SenseVoice in zh/yue/ja/ko, Whisper
  Small everywhere else.
- **Most accurate** — first A-graded model in priority order Whisper
  Turbo → Cohere → Qwen3 (Aura's own descriptions, in that order).
- **Recommended** — the device recommendation (see §2), when it
  supports the language.

The grades are shown in two places: the download-links dialog in
`ModelsActivity` (a grade line under each model description) and the
first-run chooser in `MainActivity` (a grade line under each option).
Installed `.gguf` files in the model list get no grade: an arbitrary
imported file has no known language coverage.

Implementation note: the model key is resolved from the link's display
name (`ModelLanguageGrades.keyForLinkName`), not by adding a field to
`ModelsActivity.ModelLink`, so the link table — whose URLs the
`feat/models-hygiene` branch pins — stays untouched and the two
branches merge cleanly.

## 2. Device recommendation (`ModelRecommendation`)

The first-run chooser marks one of the two models "Recommended" from
the phone itself:

- RAM tier from `DeviceMemoryPolicy` (via `ActivityManager`), and
- performance-core count: the same /sys cpufreq rule the native engine
  uses (`src/engine.rs performance_core_count`) — cores at ≥70% of the
  fastest core's max frequency, clamped to 1–4 — reimplemented in Java
  so no JNI surface changes.

Rule (initial thresholds, to validate on hardware):

- **Nemotron** when the tier is above baseline (more than ~4.5 GB, not
  a low-RAM device) **and** there are at least 2 performance cores.
- **Cohere Transcribe 2 Nano** otherwise: lighter on CPU, best for the
  floating bubble, the safe default on modest phones. (This fallback
  was Parakeet TDT v3 until the 1.3.10 Nano migration, 2026-12-20.)

Why those thresholds: live streaming needs sustained CPU, and the
496 MB streaming model plus its context are comfortable above the
baseline tier; below it the non-streaming model is the honest pick.
Validate on A059 and on a real low-end phone before trusting them
blindly — the thresholds are documented constants
(`MIN_PERF_CORES_FOR_STREAMING`), not magic numbers.

## 3. What is not covered

- No grade is a live benchmark: the letters come from the upstream
  language lists and accuracy classes, not from WER measured on the
  phone.
- The recommendation does not look at the SoC model name (`Build.HARDWARE`
  is never read): frequency clusters + RAM tier are the signal, which is
  what the engine already uses.
- Language detection is unchanged: the grade follows the configured or
  device language; it does not detect what the user is about to say.
