# The phantom "included" model: making the Models screen agree with the first run

> Branch: `feat/model-default-coherence` (from `main` `e591be3`).
> Local only: no push, no PR, no merge — the upload is the main agent's.
> Follows `docs/ui/model-picker-grades.md` (PR #39) and
> `docs/ui/model-packs-per-surface.md` (PR #47): the badges those added
> stay; what changes is a possession claim they inherited.

## 1. What Miguel said

Screenshot from his A059, 2026-12-10 09:57, dictated over it: if
opening the app makes you choose between Parakeet and Nemotron, it
makes no sense for the Models screen to then present one of them as
already yours "by default" ("de serie"). In his capture, "Modelo
activo" lists a "Nemotron 3.5 ASR Streaming — Incluido en la app ·
… · Mejor para el IME y el dictado en vivo · Recomendado" row above
his selected, imported Parakeet — a Nemotron he does not even have a
file for on that phone.

## 2. The reality in code (before)

**No model is included, and the first run already says so.** Since
1.0.7 the APK/AAB ships no GGUF at all (AGENTS.md §3: "Model delivery
— nothing packaged"; `scripts/check_repo_hygiene.py` rejects a
tracked `.gguf` or `app/src/main/assets/builtin-model/`). The assets
folder carries only licences and notices. `ModelAvailability.
hasBundledModel()` probes `assets.list("builtin-model")`, which is
always empty in a current build, so it always returns `false`.

**The first-run chooser is the honest path.** When no model is ready,
`MainActivity.maybeDownloadDebugModel` shows `showModelChooser`,
whose body string (`model_choice_body`) reads: *"No model is
included. Both recommendations weigh about the same; pick the one
that fits how you use the app."* Picking Parakeet V3 or Nemotron
**downloads** that file (pinned revision, SHA-256 verified) into
`filesDir()/models/`, and `installDownloadedModel` writes
`active_model = <file name>`. The user's choice rules: from then on
the model is an ordinary file row in the Models list, and the checked
one.

**The "de serie" row is a pre-1.0.7 leftover.** `ModelsActivity.
refreshList` unconditionally prepended a synthetic row — title
`models_builtin` ("Nemotron 3.5 ASR Streaming"), subtitle
`models_builtin_sub` ("Included in the app · 40 language-locales ·
streaming · auto-detect"), the Nemotron surface/device badges from
PR #47 — **checked whenever the `active_model` marker is empty**, and
tapping it wrote `active_model = ""` (`selectModel(null)`).

**There is no model behind that row.** With an empty marker the
engine (`src/engine.rs`) skips `filesDir()/models/` and falls back to
`assets::extract_builtin_model`, which looks for a GGUF among the
packaged assets. There are none, so it errors out ("Asset error: …").
So the row (a) claimed possession of a model that is not on the
phone — on Miguel's phone there is no Nemotron file at all — and
(b) presented as *selected* a state that cannot transcribe. It
surfaces exactly when the marker is empty: a fresh install that
cancelled the chooser, or after deleting the active file
(`confirmDelete` → `selectModel(null)`).

**The header repeated the claim.** `models_desc`, shown both on the
Models screen and on MainActivity's "Speech model" card, opened with
"The built-in model works out of the box." — the opposite of what the
chooser had just told the same user.

## 3. The fix

Presentation only; no activation logic, no chooser, no engine, no
URLs or pins touched.

1. **The phantom row is gone.** `refreshList` now lists only real
   `.gguf` files in `filesDir()/models/`. A first-run Nemotron
   download already appears there as a file row carrying the truthful
   PR #47 badges ("Best for the IME and live dictation · Recommended"
   when it is the device pick, via `ModelSurfaceRecommendation.
   keyForFileName`), and a Parakeet download carries "Best for the
   floating bubble". With an empty marker **no row is checked** —
   which is the truth: no model is active until one is downloaded or
   imported, and MainActivity's probe offers the chooser again in
   that state. `selectModel(null)` remains for deleting the active
   file (it clears the marker); it just no longer has a row
   pretending to be a model.
2. **`models_desc` tells the truth** in all 8 locales. The
   "built-in model works out of the box" sentence is replaced by the
   chooser's own framing: *"No model comes with the app: the active
   one is a file on this phone — the model you picked on first run,
   or any transcribe.cpp GGUF model you've downloaded."* The rest of
   the paragraph (fully offline, browser downloads, keyboard restart)
   is unchanged.
3. **The dead strings are removed** from all 8 locales:
   `models_builtin` (base only, `translatable="false"`) and
   `models_builtin_sub`. Nothing else referenced them.

## 4. Deliberately not changed

- The first-run chooser, its labels, grades and device
  recommendation; `installDownloadedModel` and the `active_model`
  marker semantics.
- The surface roles and badges of PR #47 on real file rows, the
  packs dialog, and the download-links dialog.
- `ModelAvailability` and the engine's bundled-asset fallback in
  Rust: the probe still answers truthfully (`false`) for current
  builds, and the fallback is the pre-1.0.7 extraction path — dead
  on this build, but removing it is an engine change, out of scope
  for a presentation fix.
- No IME, JNI or Rust changes. No model bundled, ever.

## 5. A059 checks still pending

1. Ajustes → Gestionar modelos de voz: no "Incluido en la app" row
   anywhere; the list shows only real files (on Miguel's phone: his
   Parakeet row, checked, with "Mejor para la burbuja flotante").
2. The header reads "Ningún modelo viene incluido en la app…" on
   both the Models screen and MainActivity's "Modelo de voz" card.
3. Download Nemotron from the first-run chooser on a fresh install:
   it lands as a file row with "Mejor para el IME y el dictado en
   vivo" (+ "· Recomendado" if it is the device pick), checked.
4. Delete the active model file: the marker clears, no row stays
   checked, and relaunching the app offers the first-run chooser
   again instead of a phantom selection.
5. Switch between two installed files: engine reloads as before;
   the IME picks the change up after its restart, as the header
   still warns.
6. Light theme + large font: the longer header wraps without
   clipping the list or the buttons.
