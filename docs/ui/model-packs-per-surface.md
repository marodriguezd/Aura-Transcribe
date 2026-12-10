# Recommended packs per surface, and badges on the model list

> Branch: `feat/model-packs-per-surface` (from `main` `7e6ddc1`).
> Local only: no push, no PR, no merge — the upload is the main agent's.
> Builds on `docs/ui/model-picker-grades.md` (PR #39): the grade/badge
> system and the device recommendation are extended here, not replaced.

## 1. What Miguel asked

Screen recording from his A059, 2026-12-10 08:17: the "Modelos de voz"
screen (Ajustes → Gestionar modelos de voz) is improvable. He wants
more Wispr Flow-like clarity, and above all the recommended packs
adapted to what the project already established: a recommended model
for the floating bubble and a recommended model for the IME, the
standard one set by default, and an easy, clear way to change later —
from this same screen — if the first choice was wrong or he changes
his mind after using the app.

## 2. Before: what a "pack" was, and how the active model read

**Packs were presentation-only dialog rows.** `ModelsActivity` held a
static `RECOMMENDED_PACKS` table of `{titleRes, descRes, actionUrl |
isPostProcessSettings}`, rendered as a list dialog:

| Pack | What it really did |
|---|---|
| 🏆 Pro Integrated Pack (Recommended) | Not a model at all: opened `PostProcessSettingsActivity`. |
| ⚡ Ultralight Offline Pack (<500 MB) | Opened the Canary 180M URL in the browser. |
| 🚀 Whisper Extended Pack | Opened the Whisper Large-v3-Turbo URL in the browser. |

Nothing was bundled, downloaded in-app or installed by a pack: two
entries were browser shortcuts whose URLs were **duplicated by hand**
from the `MODEL_LINKS` table, and the third was a settings shortcut
wearing a "(Recommended)" claim. No grades or badges applied (the
binder hid the grade line: "Packs are not models"). Neither surface
pick from the first-run chooser — Parakeet V3 for the bubble, Nemotron
3.5 for the IME — appeared anywhere in the dialog.

**The active-model list was bare.** The "Active model" card lists the
built-in row (selected when the `active_model` marker is empty; the
engine's fallback) plus one row per `.gguf` in `filesDir()/models/`,
showing the raw file name and size. Switching was already one tap
(radio row → marker write → engine reload), but nothing said which
model serves which surface, nor which one this phone recommends — the
guidance of the first-run chooser (PR #39) existed only in the
download-links dialog. On Miguel's phone the active row is a
hand-imported `nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf`: a raw file
name, no hint that it is the keyboard/IME pick.

## 3. The pure rule: `ModelSurfaceRecommendation`

New class, no Android dependencies, unit-tested
(`ModelSurfaceRecommendationTest`):

- `Surface { BUBBLE, KEYBOARD }` and the two picks, stated once:
  bubble = `ModelLanguageGrades.PARAKEET_V3`, keyboard =
  `ModelLanguageGrades.NEMOTRON` — the same roles the first-run
  chooser labels already state (`model_choice_parakeet` /
  `model_choice_nemotron`).
- `surfaceForKey` / `keyForSurface` map between model keys and
  surfaces; every other catalog model has no surface role.
- `keyForFileName` resolves an installed file name to a model key,
  **conservatively**: only the two surface models, matched on the
  distinctive tokens of their upstream file names (`nemotron`;
  `parakeet` + `v3`), case-insensitive and quantisation-agnostic, so
  the first-run Q4_K_M downloads and a hand-imported Q5_K_M Nemotron
  both resolve. Anything else returns null and stays unbadged — an
  arbitrary import's identity is not guessed. This is also why
  installed rows still get **no per-language grade**: PR #39's
  rationale stands (a grade describes the verified catalog model; a
  manual import is not hash-verified). A surface badge is a weaker,
  truthful claim — it says what the model family is *for* (streaming
  vs phrase-by-phrase), which the file name does identify.
- `badgesFor(modelKey, deviceRecommendedKey)` returns the badge set:
  the surface badge, plus `FOR_DEVICE` when the model is also this
  phone's pick from `ModelRecommendation` (the "standard"). EnumSet
  order is surface first, device second.

`ModelRecommendation` is untouched: it still answers "which of the two
should *this phone* download first". The surface rule answers a
different question — "which surface is a model *for*" — and the UI
composes both.

## 4. After: the packs dialog

Entries are now keyed by model key and resolved against `MODEL_LINKS`
for name, size and URL (`linkForKey`), so a pack can never drift from
the pinned download table — the two hand-duplicated URLs are gone. No
URL changed; the hygiene pins of PR #38 are intact.

Order and content:

1. **Parakeet TDT 0.6B v3 Q4** — new `pack_bubble_desc`:
   "Recommended for the floating bubble. No live streaming…".
2. **Nemotron 3.5 Streaming 0.6B** — new `pack_keyboard_desc`:
   "Recommended for the voice keyboard (IME) and live dictation…".
3. **Canary 180M Flash** — the old Ultralight pack, same description,
   now under the model's own name with its size.
4. **Whisper Large-v3-Turbo** — the old Whisper Extended pack, same
   description, same treatment.
5. **AI post-processing settings** — the old "Pro" entry, retitled
   honestly (`pack_pro_title`/`pack_pro_desc` rewritten in all 8
   locales): it is a settings shortcut, not a speech model, and it no
   longer claims "(Recommended)". It stays in the dialog because the
   shortcut is useful, but it reads as what it is and sits last.

Model entries now show the same grade line as the download-links
dialog (`ModelLanguageGrades.formatGradeLine` with the device
recommended key), so the phone's standard pick is visibly marked
"Recommended" inside the packs dialog too — that is the "standard set
by default" in presentation terms: ModelsActivity downloads nothing
itself (downloads happen in the browser, imports by file), so the
standard can only be *marked*, exactly as the links dialog already
marked it. The emoji pack titles (`pack_ultralight_title`,
`pack_multilingual_title`) are removed from all 8 locales; rows carry
the models' real names instead.

## 5. After: badges on the active-model list

`item_model.xml` gains a badge line under the subtitle
(`txt_model_badge`, `textAppearanceLabelMedium` + `colorPrimary` — the
same style as the first-run chooser's badge). `ModelsActivity`
computes the device key once per `refreshList` and composes the line
from `ModelSurfaceRecommendation.badgesFor`:

- Built-in row → Nemotron key: "Best for the IME and live dictation"
  (plus "· Recommended" when this phone's pick is Nemotron).
- A `.gguf` row → key from `keyForFileName`: Miguel's Q5_K_M Nemotron
  now reads "Best for the IME and live dictation"; a Parakeet v3 file
  reads "Best for the floating bubble". Unresolved files get no line.
- Switching is unchanged mechanically (tap a radio row), but it is now
  as guided as the first run: the chooser's two roles and the phone's
  standard are visible on the very list where the change happens.

New strings in all 8 locales: `pack_bubble_desc`,
`pack_keyboard_desc`, `model_badge_bubble`, `model_badge_keyboard`
(badge wording mirrors the tails of `model_choice_parakeet` /
`model_choice_nemotron` in each locale).

## 6. Deliberately not changed

- No model is bundled, downloaded or hash-verified differently; no
  URL, pin or SHA was touched (`MODEL_LINKS` and the first-run
  downloads are byte-identical).
- `ModelRecommendation` thresholds and `ModelLanguageGrades` data are
  untouched; the first-run chooser is untouched.
- The rest of the Models screen (language, translate, streaming
  latency, threads, backend cards) is untouched; the visual polish is
  limited to the badge line and the packs dialog content/order, in the
  same M3 style as the rest of the app.
- No IME, JNI, engine or Rust changes. Settings still go through
  marker files.

## 7. A059 checks still pending

1. Ajustes → Gestionar modelos de voz: the active Nemotron Q5_K_M row
   shows "Mejor para el IME y el dictado en vivo" (plus "· Recomendado"
   if the A059's pick is Nemotron); the built-in row shows the same
   keyboard badge.
2. "Packs recomendados": entries appear in the order Parakeet V3
   (burbuja), Nemotron (IME), Canary, Whisper Turbo, posprocesado; the
   first four show name + size + grade line, and the phone's standard
   carries "Recomendado" in its grade line.
3. Tapping Parakeet/Nemotron/Canary/Turbo opens the same Hugging Face
   URLs as "Dónde conseguir modelos" (spot-check one against the links
   dialog).
4. The last entry reads as post-processing settings and opens them.
5. Import a Parakeet v3 `.gguf`: its row shows "Mejor para la burbuja
   flotante"; import an unrelated `.gguf`: no badge line.
6. Switch the active model between rows: engine reloads as before
   (status line), IME picks the change up after its restart, as the
   screen already warns.
7. Light theme + large font: badge lines do not clip and rows keep
   48 dp targets.
