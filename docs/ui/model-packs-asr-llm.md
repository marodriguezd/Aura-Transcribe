# Real packs: speech model + companion LLM

> Branch: `feat/model-packs-asr-llm`, **stacked** on the local commit
> `824f606` of `feat/in-app-model-download` (PR #54) — the packs are
> built on its `ModelDownloadCatalog` + `ModelDownloadService`
> infrastructure. Local only: no push, no PR, no merge — the upload is
> the main agent's; when #54 merges, this branch is rebased onto `main`.
> Builds on `docs/ui/model-packs-per-surface.md` (PR #47) and
> `docs/ui/in-app-model-download.md` (#54).

## 1. What Miguel asked

2026-12-10: a real pack is **a speech model plus a small companion LLM**
for local post-processing (prompts/styles) — not a lone ASR model. What
the app called "packs" until now (the per-surface ASR picks of PR #47)
should be called **"Recommended models"** instead. He approved the
researched design with its recommendations: default companion
**Qwen3-1.7B**, the Light pack **does** carry an LLM (Qwen3-0.6B), and
**S1-mini stays out** (neither in packs nor loose). EuroLLM, Salamandra
and Llama stay out of this wave too.

## 2. The LLM catalog: `LlmDownloadCatalog`

Mirror of `ModelDownloadCatalog` (pure data + lookups, unit-tested):
key, display name, installed file name, URL pinned to a Hugging Face
revision, exact byte size and SHA-256 — verified against the Hugging
Face API on 2026-12-10 and recorded in `MODEL_LICENSE.md` (and its
byte-identical packaged copy). All four are Apache-2.0.

| Key | Repo (GGUF) | Revision | File | Bytes | SHA-256 |
|---|---|---|---|---:|---|
| `qwen3-0.6b` | `unsloth/Qwen3-0.6B-GGUF` | `50968a44…61a56b` | `Qwen3-0.6B-Q4_K_M.gguf` | 396,705,472 | `ac2d9771…80d524a` |
| `qwen3-1.7b` | `unsloth/Qwen3-1.7B-GGUF` | `d7f544ee…933222` | `Qwen3-1.7B-Q4_K_M.gguf` | 1,107,409,472 | `b139949c…a181897` |
| `qwen3-4b` | `Qwen/Qwen3-4B-GGUF` | `bc640142…f3869b` | `Qwen3-4B-Q4_K_M.gguf` | 2,497,280,256 | `7485fe6f…e8534fdf5` |
| `smollm3-3b` | `ggml-org/SmolLM3-3B-GGUF` | `4965cb60…078f894` | `SmolLM3-Q4_K_M.gguf` | 1,915,305,312 | `8334b850…761863e` |

(Full hashes live in the catalog and in `MODEL_LICENSE.md`; the test
`LlmDownloadCatalogTest` pins every value.) This catalog **replaces**
`LocalModelSettings.RECOMMENDED_LOCAL_MODELS`: the browser links to
unpinned repository pages are gone.

SmolLM3's card lists EN, FR, ES, IT, PT, ZH, AR, RU — **no German**;
the Quality pack card says so openly.

## 3. Two destinations: `ModelDownloadService` generalized

The service gains a `Kind { ASR, LLM }`: ASR jobs install into
`filesDir()/models/`, LLM jobs into `filesDir()/llm_models/` — each
exactly where the matching manual import puts them. Same rules as
before, unchanged for single downloads: one job at a time, `.part`
temp file, SHA-256 verified before the rename, a file already present
with the catalog's exact size is never re-downloaded, no resume, same
progress notification with Cancel. The notification's content intent
follows the kind (LLM → post-processing settings; ASR/pack → voice
models).

A **pack** is a queue of up to two jobs (speech model first, then the
companion) under the same notification. Only when **every** piece is in
place does the service activate the pack: `active_model` marker for
the speech model, `pp_local_model` marker (`LocalLlmModelStore`) plus
the local-LLM provider (`SettingsManager.setProviderId`) for the
companion. A failed or cancelled piece aborts the queue and activates
nothing. `Snapshot` carries `kind` and `packTitle` so each screen
renders only its own downloads.

## 4. Pack policy: `ModelPacks` (pure, unit-tested)

| Pack | Speech model | Companion | Total | Min tier |
|---|---|---|---:|---|
| Light | Canary 180M Flash | Qwen3 0.6B | 615,153,024 B (~615 MB) | BASELINE |
| Standard (recommended) | Nemotron 3.5 Streaming | Qwen3 1.7B | 1,603,240,992 B (~1.60 GB) | MID |
| Quality | Parakeet TDT 0.6B v3 | SmolLM3 3B | 2,400,730,816 B (~2.40 GB) | HIGH |

- **Fit of the pair** delegates to the existing `DeviceMemoryPolicy`
  contract applied to the companion (the binding constraint; the loose
  local-LLM path keeps using the same policy with the same meaning —
  its contract is not changed).
- **Degradation, stated up front:** on a BASELINE phone the Standard
  pack's 1.7B is `TOO_LARGE`, so the pack resolves with the companion
  degraded to Qwen3 0.6B (pair 892,536,992 B) and the card says so
  **before** installing. Quality has no degraded form: below HIGH it is
  `REQUIRES_HIGHER_TIER` and cannot be installed blind.
- **Piece state** (conservative, like `ModelSurfaceRecommendation`):
  catalog file present with the catalog's exact size = `INSTALLED`;
  same name, other size = `PRESENT_UNVERIFIED` (counts as missing —
  the pack re-downloads and verifies); absent = `MISSING`.
- **Recommended for your phone:** BASELINE → Light; MID/HIGH →
  Standard (Quality stays the top option, not the default).

## 5. UI

- **Voice models screen:** the "Recommended packs" button now opens
  the real packs dialog: one card per pack with both pieces named
  ("Nemotron 3.5 Streaming 0.6B + Qwen3 1.7B"), total size, tier line
  and state — `Installed`, `Only the cleanup model is missing · 397 MB`,
  `Install pack`, `For phones with 8 GB RAM or more` — plus the
  degraded-companion note and the Quality pack's no-German note where
  they apply. One tap downloads the missing pieces in sequence
  (ASR → LLM) through the existing progress UI/notification; on
  completion the pack is active and the screen says so. Tapping an
  installed pack activates it in place (no download). The old PR #47
  dialog moves to a new **"Recommended models"** button, renamed in
  all 8 locales with its content and badges untouched.
- **Post-processing settings:** the recommended-models dialog now lists
  the `LlmDownloadCatalog` companions with size, description and fit
  note; tapping one downloads it in-app (progress in the local-model
  summary + the shared notification) or, when already installed in
  verified form, selects it. Manual SAF import stays as the advanced
  path, unchanged.

## 6. Invariants kept

Single process (no `android:process` added), IME untouched, no JNI or
engine changes, no model bundled in the APK/AAB, markers via
`MarkerFileHelper` / `LocalLlmModelStore` (no new `SharedPreferences`).
Local post-processing stays optional: a pack leaves the companion
selected, the user can still turn post-processing off or switch to
BYOK, and if the LLM does not fit or fails, dictation keeps delivering
the raw transcript (`PostProcessor` behaviour, untouched).

## 7. Pending checks on the A059

- Packs dialog renders the three cards with correct states on the
  A059's tier; the Standard card's recommendation line shows.
- Install the Light pack end-to-end: notification sequence ASR → LLM,
  final "Pack installed" notification, `active_model` = Canary,
  `pp_local_model` = Qwen3 0.6B, provider = local LLM; dictate and
  confirm local cleanup runs.
- Reopen the dialog: Light shows "Installed"; tapping it re-activates
  without downloading.
- Cancel mid-pack: nothing is activated; already-downloaded piece
  stays and the next attempt only fetches the missing piece.
- Post-processing settings: download Qwen3 1.7B loose, watch the
  summary progress, confirm it becomes the selected local model;
  manual import still works.
- Quality pack on the A059: check what its card promises against the
  phone's actual tier (degraded/higher-tier honesty).
