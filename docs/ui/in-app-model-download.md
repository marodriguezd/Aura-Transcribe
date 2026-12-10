# In-app model downloads with progress notification

> Branch: `feat/in-app-model-download` (from `main` `e591be3`).
> Local only: no push, no PR, no merge — the upload is the main agent's.
> Builds on `docs/ui/model-picker-grades.md` (PR #39) and
> `docs/ui/model-packs-per-surface.md` (PR #47).

## 1. What Miguel asked

2026-12-10, testing the current build on his A059: the model download
part "should be more visual — a notification should pop up, everything
well integrated". Presented with the trade-off (in-app download means
the app goes online for that), he chose explicitly: **download inside
the app, with its notification**, even though the app connects when the
user asks it to. Recognition stays 100% on-device; only the download
channel changes.

## 2. Before: how a model arrived

- **First run (already in-app):** `MainActivity`'s chooser downloads
  one of the two recommended models (Parakeet V3 / Nemotron) on a plain
  thread with OkHttp, a progress notification with a Cancel action,
  SHA-256 verification against the per-model pin, and installation into
  `filesDir()/models/` + the `active_model` marker. Limited to those
  two models and tied to the activity's statics.
- **Models screen (browser):** everything else left the app. The
  "Where to get models" dialog and the recommended packs (PR #47) rows
  fired `ACTION_VIEW` at the pinned Hugging Face URLs; the user
  downloaded in the browser and imported the `.gguf` by hand.
- **Manual import (unverified):** the file picker copies the file into
  `filesDir()/models/` with progress, but **no hash check** — the audit
  gap: an import is whatever the file claims to be.
- The screen copy said so: "The app stays fully offline; downloads
  happen in your browser" (`models_desc`, all 8 locales), and the
  dialog was titled "Model downloads (open in browser)".
- Permissions were already in place for the network itself: `INTERNET`
  is in the manifest (the BYOK post-processing uses OkHttp), as are
  `FOREGROUND_SERVICE` and `POST_NOTIFICATIONS`.

## 3. The catalog: `ModelDownloadCatalog`

New pure class (no Android dependencies), unit-tested
(`ModelDownloadCatalogTest`): for each of the 9 catalog models, keyed
by its `ModelLanguageGrades` key — file name, pinned-revision URL,
exact byte size and pinned SHA-256. The URLs are the PR #38 pinned
URLs; the hashes and sizes are the values verified against the Hugging
Face API on 2026-12-09 and recorded in `MODEL_LICENSE.md` (the two
first-run models match `MainActivity`'s existing pins byte for byte,
and a test pins them so the tables cannot drift).

`ModelsActivity`'s display rows no longer carry a URL at all:
`ModelLink` lost its `url` field, and both dialogs resolve the model
through the catalog by key. One source for what gets fetched and what
it must hash to — the drift the packs work removed in PR #47 cannot
come back through a second table.

## 4. The download: `ModelDownloadService`

A foreground service in the app's only process (no `android:process`,
as everywhere):

- **Type and permission:** `foregroundServiceType="dataSync"` with the
  `FOREGROUND_SERVICE_DATA_SYNC` permission — the type Android 14+
  requires for user-initiated data transfers at `targetSdk 37`.
  Started only from the foreground screen, via
  `ContextCompat.startForegroundService`, and promoted with
  `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)`.
- **One at a time.** A second start while one is active is refused;
  the screen says which model is already downloading
  (`model_download_busy`). A model whose file already exists is not
  re-downloaded (`model_download_already_have`).
- **Flow:** free-space check against the model's own size (+64 MB
  margin) → stream (OkHttp, same timeouts as the first-run download)
  into `filesDir()/models/<file>.part` reusing
  `ModelImportHelper.copyToTemp` → **verify** `FileSha256` against the
  catalog pin → rename into place. The installed file is exactly what a
  manual import produces, so the model list, its surface badges
  (PR #47) and the engine treat it identically. A hash mismatch
  deletes the temp file and reports the discard honestly
  (`model_download_checksum_failed`) — in-app downloads close the
  unverified-import gap; manual imports stay unverified, and
  `MODEL_LICENSE.md` now says both things plainly.
- **Cancel:** the notification action, the screen's Cancel button and
  `onDestroy` all set the same flag and cancel the OkHttp call; the
  temp file is deleted and the state lands on CANCELLED.
- **No resume.** An interrupted download restarts from zero
  (`START_NOT_STICKY`, stale `.part` deleted at the next start). This
  is a deliberate, documented limit, not a silent behaviour.
- **Notification:** one low-importance channel ("Model downloads").
  Ongoing progress with percentage + model name and the Cancel action;
  final states are posted as ordinary auto-dismissing notifications —
  done / failed (checksum failure gets its own wording) / cancelled —
  so the outcome is visible even if the user never returns to the
  screen. Without `POST_NOTIFICATIONS` the download still runs (the
  screen keeps its own progress); the screen asks for the permission
  first, mirroring the first-run flow, and says so when it is denied.
- **Screen progress:** `ModelsActivity` observes the service's static
  snapshot (registered in `onStart`, removed in `onStop`): a progress
  area under the model list shows name + percentage (indeterminate
  while the total is unknown, and while verifying) with its own Cancel
  button, and terminal states surface as snackbars + a list refresh.
  Leaving the screen does not touch the service.

## 5. Entry points after

| Entry point | Before | After |
|---|---|---|
| First-run chooser | In-app (2 models, activity thread) | Unchanged — it already was the in-app pattern the rest now follows |
| Recommended packs | Browser (`ACTION_VIEW`) | In-app download via the service; post-processing entry unchanged |
| "Where to get models" dialog | Browser for all rows | In-app download for the 9 catalog models; the last row (the Hugging Face organisation page, for anything else) still opens the browser |
| Manual `.gguf` import | File picker, unverified | Unchanged (still offered, still unverified — and the docs now say so) |

Copy updated in all 8 locales: `models_desc` no longer claims the app
"stays fully offline; downloads happen in your browser" — it now says
recognition is 100% on-device and the app only goes online when asked
to download a model; `models_links_title` drops "(open in browser)".
Thirteen new `model_download_*` strings in all 8 locales.
`MODEL_LICENSE.md` and `THIRD_PARTY_NOTICES.md` (root + packaged
copies, kept byte-identical) correct the "the app itself never
downloads" claim the same way.

## 6. Deliberately not changed

- The first-run download in `MainActivity` keeps its own
  implementation and semantics (it sets `active_model` and initialises
  the engine on success); unifying it onto the service is a possible
  later refactor, not part of this change.
- No model is bundled; no URL, revision or hash changed anywhere.
- Manual import is not hash-verified (it cannot be: an arbitrary file
  has no pin to check against) — the gap is closed for in-app
  downloads, which is where a pin exists.
- No IME, JNI, engine or Rust changes. No new settings markers.

## 7. A059 checks still pending

1. Ajustes → Gestionar modelos de voz → "Dónde conseguir modelos":
   tapping a model that is not installed starts an in-app download —
   notification with model name + live percentage and a working Cancel
   action; the screen shows the same progress under the list.
2. Leaving the screen (or the app) mid-download: the download
   continues; returning shows the progress area again.
3. On completion: final "downloaded — ready to use" notification, the
   model appears in "Modelo activo" with its surface badge, and it can
   be selected and used.
4. Cancel from the notification and from the screen button: state
   lands on cancelled, no `.part` file remains, nothing is installed.
5. Recommended packs: Parakeet/Nemotron/Canary/Turbo entries download
   in-app in the same way; the post-processing entry still opens its
   settings.
6. The organisation-page row still opens the browser; manual import
   still works as before.
7. Deny the notification permission: the download still runs and the
   screen explains there will be no progress notification.
8. Airplane mode mid-download: honest failure state, temp file gone,
   retry works.
9. Light theme + large font: the download area does not clip; the
   Cancel button keeps its 48 dp target.
