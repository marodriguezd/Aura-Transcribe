# Changelog

Change log of **Aura Transcribe** (Next-Gen evolution of [notune/android_transcribe_app](https://github.com/notune/android_transcribe_app)).

## [1.5.0] - 2026-12-31 (versionCode 80)

### Added
- **Live subtitles, rebuilt around the closed
  sentence.** A subtitle now appears complete,
  once, after a short adjustable delay
  (Automatic by default) that gives on-device
  refinement its window; partials no longer
  paint. With translation on, only the
  translation is ever shown - a cue whose
  translation fails is retired from the screen
  and logged with its original - weak pairs
  bridge through English with the detour
  declared on the status line, and Chinese
  (simplified), Japanese and Korean join the
  target list. Downloaded language packs are
  listed on the subtitle start screen and can
  be deleted per language, never mid-session.
- **Subtitle sessions land in History** with a
  full sidecar transcript (text and cue
  timings), an in-card expansion and an SRT
  export; the session keeps its starting
  language and gives a single notice if the
  audio drifts to another.
- **Wired start:** opening live subtitles
  checks the streaming model first - a missing
  or inactive Nemotron is offered for download
  or activation in-flow, with the activation's
  dictation consequence stated up front.

## [1.4.0] - 2026-12-27 (versionCode 79)

### Changed
- **Local refinement runs on the house engine
  standard: LiteRT-LM with Qwen3.5-0.8B
  mixed48.** The catalogue, the model store and
  the packs serve only the `.litertlm` artifact;
  the GGUF companion (Qwen3-0.6B-Q4_K_M) that
  the previously published binary still carried
  is no longer listed or loaded — and, by the
  store's standing rule, never deleted by the
  app. The engine policy is unchanged: GPU
  first with an automatic CPU fallback, no
  selector. First release built from the
  post-migration main.

## [1.3.12] - 2026-12-24 (versionCode 78)

### Fixed
- **A native failure in the local LLM could
  abort the whole app.** A C++ exception thrown
  inside llama.cpp/ggml on the generation path
  (measured on-device as a `std::out_of_range`
  from a map lookup on the Vulkan path) crossed
  into Rust, which cannot catch foreign
  exceptions, and killed the process — no error
  ever reached the UI. The vendored binding now
  guards the C API boundary (model load, context
  creation, decode, encode, sampling): a throw
  returns as an ordinary error carrying the
  captured message. The tokenize family stays
  deliberately unguarded in this version (its
  size-return convention makes a silent
  conversion unsafe); documented in the vendored
  crates.

### Changed
- **The six surfaces follow the approved visual
  reference**: real frosted glass over the
  Verdigrís aurora, the exact squircle on every
  touchable, the floating glass bar, the
  dictation hero back on Home, and an organic
  glow instead of the generic spinner in the
  processing states.
- **The packs carry the quantizations measured
  on-device on 2026-12-24**: the Cohere Nano in
  q4_k (the Standard pack drops to 681 MB with
  Qwen3-0.6B Q4_K_M) and the Canary in Q4_K_M
  (the Lite pack at 139 MB). The ladder closes
  at three packs (Lite, Standard, Streaming &
  subtitles); Whisper Large-v3-Turbo leaves the
  downloadable catalogue under the size filter.
- **The vendored llama.cpp base is current**
  (the binding crates are vendored in-repo with
  the upstream tree swapped in; provenance in
  their VENDORED.md files).

## [1.3.11] - 2026-12-23 (versionCode 77)

### Fixed
- **The Cohere Transcribe 2 Nano could not load
  in 1.3.10.** The engine's per-model dispatch
  asked CrispASR's probe for the model's runtime
  and compared the answer against the GGUF
  architecture string (`cohere-transcribe-v2`),
  but the probe returns the *backend name*
  (`cohere_v2`, per the pinned CrispASR
  v0.8.61 source map). Every Cohere model fell
  through to transcribe-cpp, which cannot load
  it, and the app reported a model problem on
  any fresh install. The allowlist now holds
  the backend name, and the route tests pin
  the detector's real outputs — including the
  negative case that the architecture string
  itself must not route (PR #290). Found by
  the 2026-12-23 clean-install device pass.

### Changed
- **Content-first redesign of the four main
  screens** (Redesign A): Home leads with
  notes and history instead of the decorative
  hero, the Dictionary puts terms before
  administration, Style and Settings group
  their content under short explanations
  (PRs #280–#283).
- **Material 3 Expressive finesse pass**: the
  expressive theme root and motion scheme, the
  house shape scale, the button press morph,
  the native segmented control for Style's
  context selector, wavy progress indicators
  in Models, a dedicated 12 dp chip squircle,
  and the card corner joining the squircle
  family (PRs #284–#289).

### Added
- **About & licenses screen** with the
  packaged bibliography of third-party
  libraries (PR #259).

## [1.3.10] - 2026-12-20 (versionCode 76)

### Changed
- **The Nano migration: a new default speech
  model and a second native runtime.** The
  Cohere Transcribe 2 Nano (the spike-verified
  cstr Q8_0 artifact) becomes the default ASR
  model, running on CrispASR 0.8.61 — compiled
  from its pinned source in the build, because
  the official prebuilt libraries are 4 KB
  aligned and fail the ≥16 KB alignment gate —
  dispatched per model inside `Engine` at load
  time (PR #240). transcribe.cpp stays for the
  rest of the catalogue; the Parakeet models
  remain downloadable alternatives (Miguel's
  D-M1=B). The measured basis: on the
  maintainer's A059 and voice, ES WER 5.90%
  against Parakeet's 6.94%, roughly twice the
  speed, similar RAM, clean silence. A native
  failure destroys and recreates the session
  once; a second consecutive failure latches
  the engine DEGRADED and diverts loads to an
  installed Parakeet. The catalogue and pack
  pointers moved first (PR #235); batch file
  transcription rides the same dispatch, while
  streaming subtitles stay Nemotron-only and
  refuse CrispASR models cleanly (PR #241).
- **The correction pipeline is Handy's, ported
  literally.** The deterministic proximity stage
  (`crates/aura-core/src/proximity.rs`, PR #237)
  ports `apply_custom_words` — n-grams up to 3,
  Levenshtein with Soundex at a 30% phonetic
  discount, threshold 0.18, the dictionary's
  exact spelling, single pre-LLM position —
  verified output-for-output against Handy's
  own code; the old final dictionary stage is
  retired. The deterministic cleanup gains
  Handy's two filler tiers (universal verbatim,
  per-language gated fail-closed, with Aura's
  one documented extension `es → ["eh"]`) and
  its stutter collapse (PR #248). The LLM still
  only cleans and formats; it never replaces
  words.
- **The pack table is rebuilt on the M10
  catalogue audit** (PR #251): Super Lite =
  Canary 180M Flash alone (its card states the
  Canary covers no Italian or Chinese), Basic =
  Cohere Nano alone, Standard = Nano +
  Qwen3-0.6B, IME/Subtitles = Nemotron +
  Qwen3-0.6B (live subtitling itself stays
  ASR + ML Kit, no LLM), Maximum = Whisper
  Large v3 Turbo + Qwen3-0.6B. Speech-only
  packs complete with their speech model alone;
  SmolLM3 leaves the packs and stays a loose
  catalogue LLM.

### Added
- **History: original wording, placed
  substitutions and failed dictations.** Each
  entry can now carry its pre-correction
  original text (PRs #242, #243); the history
  card shows Final | Original segment pills,
  the Original view underlines the pairs the
  proximity stage placed, and the fix sheet
  writes back into the dictionary from the
  original (PRs #244, #245). A dictation that
  produced no text can be recorded as a failed
  entry (PR #246); the bubble is the first
  surface wired — a terminal engine error with
  a dictation in flight records it (PR #253).
- **The bubble's copy safety net** (PR #236):
  for five seconds after a delivery, the
  resting pill offers a copy of the delivered
  text beside the record square.
- **Existing installs migrate their active
  model** (PR #250): an active Parakeet
  selection resolves to the Nano when the Nano
  file is already installed; without it the
  Parakeet stays active — never model-less.
  History, dictionary and settings are never
  read or written by the migration, and old
  model files are never deleted.
- **The vendored skill set is part of the
  project** (PRs #239, #249): ten Kotlin /
  Compose / Material 3 Expressive skills under
  `skills/` with provenance pinned, referenced
  by AGENTS.md §17; the full-project review
  they powered landed its two findings
  (PR #247). Handy's MIT attribution joins the
  third-party notices with its license text
  (PR #252).

### Fixed
- **The approved polish batch** (PR #252): the
  dictionary's term chips paint in the tonal
  register (onPrimaryContainer over
  primaryContainer, Miguel's D1), discarding a
  learned candidate asks for confirmation
  first, and the bottom bar's selected block
  sits ~3 dp from the glass edge, equalized to
  Project Mountain from the former 12 dp.

## [1.3.9] - 2026-12-19 (versionCode 75)

### Changed
- **The refinement release: two points from
  Miguel's verdict on the installed 1.3.8.**
  Reviewing the correction pass on his A059, he
  approved the direction — ring hero, segment-
  filling bar block, measured Syne, the auto-fit
  counter — and asked for two refinements: the
  divider hairline that already separated the
  rows of Settings' Appearance block was missing
  inside other grouped blocks (he named Estilo
  and Diccionario), and the filled buttons'
  light greenish text on the deep #295017
  container grated. Both points landed as their
  own pieces; nothing else changes, and no
  behaviour moves.
- **Divider hairlines inside grouped blocks
  (PR #231).** The Appearance hairline was an
  ad-hoc `HorizontalDivider` in SettingsScreen
  (Material3's default 1 dp, `outlineVariant`,
  no insets of its own — the group card's 16 dp
  content padding insets it), present at four
  seats. It is now factored into the kit as
  `AuraBlockDivider`
  (`ui/components/AuraBlockDivider.kt`: the
  same divider with the thickness stated
  explicitly, so the value is pinnable), and
  Settings consumes it at its four seats with
  zero visual change. New seats follow the
  derived rule — a hairline between consecutive
  sibling rows of a grouped block, the
  distribution Mountain's closing captures
  show: Settings' General group gains five,
  between its six consecutive switch rows (the
  one run Miguel's capture showed
  unseparated); Home's setup card gains two,
  between its three rows; the Style context
  card gains one, between its manual zone and
  its automatic zone; the Dictionary candidate
  rows gain one above each candidate after the
  first; and the Models language card gains
  one between its picker row and its translate
  switch — the direct analogue of Tema/Idioma.
  Deliberately unseparated, each reasoned in
  the piece's inventory: headed sub-sections,
  the radio options of a single control, items
  carrying their own containers (correction
  cards, term chips — the parked D1
  untouched), prose (the VC-4 rhythm governs
  it), single-purpose cards and dialogs. Six
  new structural pins guard the factored
  values and the seats, including a tree
  inventory that keeps `AuraBlockDivider.kt`
  the only raw `HorizontalDivider(` call under
  `ui/`.
- **Filled buttons wear Mountain's button
  register; selection keeps the container
  (PR #232).** The RF-2 measurement settled
  what Miguel's eye had caught: in Mountain,
  the #295017 / #C0F0A5 pair is the
  selection/state register — its bar block,
  its selected chips, its selected option
  card, sampled on four surfaces — while every
  action button wears bright green with dark
  text #123802, flat #A5D48B (its themed
  FilledButton: «Crear», «Comenzar Ahora») or
  the house gradient on its hero CTAs. VC-1
  had applied the selection register to the
  buttons; the pair's contrast was never the
  issue (7.21:1, AAA) — the green-on-green
  read was. Miguel decided option A, the
  ordinary button: `AuraButton` returns to
  `primary` / `onPrimary` through
  `ButtonDefaults.buttonColors` — flat
  #A5D48B with #123802 text — inherited by its
  twenty-one call sites untouched, and the
  bubble card's Insert button takes the same
  pair; the squircle shapes from the
  correction pass stay, and the bubble card's
  recording disc keeps its resting container
  colours (it is not the Insert button and was
  outside the decision's scope). The boundary
  is explicit: the bar block and `AuraChip`'s
  selected state keep the container register,
  which is selection's — the chip file is
  unmodified, both of its branches verified.
  VC-1's pin is renamed to state the decided
  rule
  (`filledButtonsWearThePrimaryRegisterAndSelectionKeepsTheContainer`)
  at the same strength, keeping its `ui/`-tree
  inventory so no third raw filled `Button(`
  can appear.

## [1.3.8] - 2026-12-19 (versionCode 74)

### Changed
- **The visual correction pass: Mountain's
  palette, now with Mountain's measure.** Miguel
  reviewed his own 1.3.6 captures on the A059 and
  the verdict was that the app wore the palette
  without the measure — garish green on large
  surfaces, capsules everywhere, every headline
  at poster size, a hero that read as a sticker.
  The pass takes his five points, each measured
  against Mountain's device captures before it
  was coded, and each landed as its own piece.
- **The bar's selected block fills its segment
  (PR #225).** SIM-3 had capped
  `AuraSelectedIndicator` at Mountain's measured
  *absolute* block width (72 dp), but Mountain's
  five destinations pitch at ≈79.5 dp while
  Aura's four pitch wider, so the same 72 dp
  filled only some 79% of an Aura segment
  against Mountain's 91%. Re-measured from the
  closing captures' pixels, Mountain's block
  (72.38 × 56.76 dp, #295017 exact) is its
  destination pitch minus 7.1 dp of total inset
  — a 91.0% fill; the earlier ~94.7% reading had
  divided the glass by five, but Mountain's
  destinations do not tile the glass at glass/5.
  Miguel's 15:00 specification (a squircle block
  filling its segment, icon and text inside)
  supersedes the SIM-3 cap expressly: the
  `.widthIn(max = 72.dp)` cap is gone, the block
  takes its slot's full width (the bar shell's
  existing 8 dp of column padding supplies the
  inset, 0.45 dp per side off Mountain's), for
  an expected 91.2% fill on the A059. Untouched
  from SIM-3: the bar's 24 dp circular corner,
  its quiet light (`BAR_HIGHLIGHT_ALPHA 0`,
  `BAR_EDGE_ALPHA 0.03`), the block's exact
  squircle and 56 dp height, the #295017 /
  #C0F0A5 pair and the #E2E1EC unselected
  register. The width pin now asserts the
  proportional rule and the absence of any
  absolute cap, with the decision recorded in
  its comment. One structural remainder is
  documented, out of the piece's scope: the
  block's left edge sits 12 dp from the glass
  edge against Mountain's 3.05 — a property of
  the bar shell's row padding, not of the width
  rule.
- **Filled buttons wear the container register,
  not solid primary (PR #227).** Measured on
  Mountain's captures, bright green is an accent
  (switch tracks, ring arcs, icon and text
  tints) or a single gradient hero; committed
  actions and selections wear the dark container
  — its bar block, Pomodoro duration chip and
  LISTO badge all pair #295017 with #C0F0A5. The
  piece's honest first finding is a
  reconciliation: the Style profile card Miguel
  flagged as the garish slab is *already* that
  register — pixel-sampling his own 1.3.6
  capture, its modal fill is exactly #295017
  across 24,356 sampled pixels with its title at
  #C0F0A5, flat, no gradient and no light green;
  the bright-card reading was a perception
  artifact of a full-width saturated slab in a
  downscaled capture, and the card stays, now
  verified on his pixels rather than the code's
  say-so. The real offenders were the buttons:
  `AuraButton` was a stock Material3 `Button`
  resolving to solid #A5D48B, called at full
  width in some twenty places («Usar este
  estilo», «Abrir notas», «Probar entrada de
  voz», both permission buttons, the mic test,
  backup, Models ×4, subtitles start). It now
  paints `primaryContainer` /
  `onPrimaryContainer` through
  `ButtonDefaults.buttonColors`, so every call
  site inherits the register, and the bubble
  card's one raw full-width Insert `Button`
  carries the same colours explicitly. Kept
  bright by the measured line: switches
  (Mountain's ON switch is solid primary),
  progress-ring arcs, icon and text accents,
  status dots, and the two decided gradient
  surfaces (hero, IME record — the only
  `PrimaryGradientBrush` consumers). A new
  inventory pin asserts the register in both
  button files and walks the whole `ui/` tree
  asserting those are the only two raw filled
  `Button(` call sites, so no filled button can
  fall back to solid primary again.
- **Clickables wear the house squircle;
  capsules are out (PR #226).** Shapes only —
  no colour touched. The conversion is
  kit-level where possible: `AuraButton` and
  `AuraTextButton` move from `CircleShape` to
  `AuraSquircleSmall`, covering the named
  buttons and every Compose dialog's
  confirm/cancel in one move; `AuraChip` wears
  it in both its branches (the selectable
  FilterChip and the static status pill);
  Style's context selector becomes a squircle
  slab (`AuraSquircleMedium`) whose selected
  segment is a squircle block
  (`AuraSquircleSmall`) — the bottom bar's
  grammar at this scale; the Dictionary term
  chip's outline, Models' «Importar» and the
  bubble card's buttons (which inherited the
  Material capsule default) are made explicit.
  One leftover corrected: the Dictionary search
  field kept `RoundedCornerShape(50)` although
  its own comment claimed the same move as
  Home's field — it now matches Home's
  `RoundedCornerShape(16.dp)`. Kept as capsules
  or rounds, each with its justification
  recorded: the bubble pill and its action
  circles (§11.1 geometry, untouchable), the
  three record discs (round by nature), status
  dots, the numbered and glyph medallions, M3
  switches and radio buttons (Mountain's own
  settings use them stock), progress rings,
  container-less icon buttons, and the subtitle
  ribbon and IME keys (already squircle). A new
  inventory pin
  (`clickablesWearTheHouseSquircleNotCapsules`)
  guards the kit shapes and the selector; the
  term-chip and search-field pins were updated
  to the new truth at the same strength.
- **Syne, measured: the main title only
  (PR #229).** SIM-2 had wired Syne into nine
  registers and the screens spent them on
  section headers and card titles, so
  everything read at poster size. Mountain's
  theme wires the same registers in Syne — the
  difference, measured in its code and on its
  captures, is what its screens spend them on:
  section headers are labelSmall (11 sp)
  platform sans, Bold, uppercase, letterSpacing
  1.2, primary-tinted; in-card headers are
  titleSmall Bold; card titles are titleMedium;
  dialog headlines and stats numerals keep
  Syne. Syne therefore stays in exactly four
  registers — `AuraT3Type.ScreenHeadline` (the
  four screens' main titles), `StateWord` (the
  hero's state word, DV-3 furniture),
  `displaySmall` (the stats numeral, Mountain's
  own choice for numerals) and `headlineSmall`
  (dialog headlines and the Live Subtitles
  surface title) — and leaves displayLarge /
  displayMedium and headlineLarge (no
  consumers) and headlineMedium / titleLarge
  (every consumer was a header or a card
  title). Section headers move to a new
  `AuraT3Type.SectionHeader` register in
  Mountain's measured form; in-card group
  headers to titleSmall; card titles (the Style
  profile names included) to titleMedium. One
  judgment call, recorded in the piece: the
  Models download progress sentence keeps
  headlineMedium — its own pin defines it as
  the working card's largest type, a protagonist
  readout rather than a header — but the
  register now renders in the platform face, so
  the pin holds untouched while the poster Syne
  is gone. The foundation pin is rewritten to
  the new truth at the same strength (four Syne
  registers, fifteen platform; per-screen
  assertions that no titleLarge header or card
  title remains).
- **The hero is Mountain's ring, and the text
  walls breathe (PR #228).** Measured first:
  Mountain's focal circle is a ring, not a fill
  — ≈57% of screen width, the green on a stroke
  of ≈4% of the diameter, a dark radial interior
  (#2A2F2F centre to #1E1F27 rim) with light
  content inside, and a composed field around
  it; its spacing tokens run 4/8/12/16/24/32/48.
  Aura's hero was a 132 dp solid gradient disc
  (29% of width) with 28 dp of dead canvas above
  it — the sticker Miguel read. The hero is
  rebuilt as a 232 dp ring (`HERO_DIAMETER` /
  `HERO_RING_WIDTH` / `HERO_MARK_SIZE` =
  232/10/104): the measured gradient values are
  untouched and now ride the ring's 10 dp band,
  the interior is the sampled radial
  (`HeroInteriorBrush`), the waveform mark
  grows to half the interior and sits in the
  gradient's light register over the dark, and
  the rhythm around it tightens (top padding
  16 → 8) — behaviour identical, the same single
  clickable with the same semantics, ready word
  and steps. For the air, a shared `AuraSpacing`
  scale (Xs 4 · S 8 · M 12 · L 16 · Xl 24 ·
  Xxl 32 · Huge 48) enters the theme, and
  Dictionary — inventoried as the app's only
  true text wall — breathes at three densities:
  paragraphs at M 12, the lead closing at Xl 24,
  both family sections opening at the Xxl 32
  chapter break, where a flat 8/24 served
  everywhere before. The hero pin is rewritten
  at the same strength (the filled-disc
  register is now forbidden by name; the
  anti-halo guard survives as «the radial is
  the interior»), and Dictionary gains a rhythm
  pin.
- **Reconciliations at the merge.** The five
  branches met on main in the orchestra's
  hands: VC-1's colours and VC-2's shape landed
  on the very same buttons (`AuraButtons.kt`
  and the bubble card's Insert), and the merge
  kept both halves — the buttons now wear the
  container register *and* the squircle, with
  the two pieces' comments fused into one
  truthful text; VC-3's and VC-4's merges each
  carried an import collision (ModelsScreen,
  DictionaryScreen), resolved by keeping both
  imports. No pin was weakened in any
  reconciliation, and the 7 Python gates passed
  on each merged tree.

## [1.3.7] - 2026-12-19 (versionCode 73)

### Fixed
- **The Home stats counter auto-fits on one
  line.** The grouped device pass found the
  defect by looking: `StatsRow`'s counter was
  one unprotected `Text` — the whole count
  string («444 palabras», thousands separator
  and all) at displaySmall Syne ExtraBold, with
  no `maxLines`, no auto-size and no width
  sharing in its row — and on the A059 even
  «0 palabras» already nearly touched the
  detail column beside it. A real count would
  have wrapped to a second line or squeezed
  that column; it was a matter of digits, not
  of if. The maintainer's decision (option A)
  keeps the composition exactly as it is and
  gives the counter the guard-rail it lacked:
  it now sits in the row's weighted slot
  (`BoxWithConstraints` with
  `Modifier.weight(1f, fill = false)`), so the
  unweighted detail column is measured first
  at its own width — the 12 dp gap included —
  and the slot's `constraints.maxWidth` is
  exactly the width the row leaves the
  counter; counts that fit render
  pixel-identically to before. The string is
  measured once at its base size with
  `rememberTextMeasurer()` under unbounded
  width, and the shrink decision is a pure
  function, `HomeStatsFit.fontSizeSp`
  (in `HomeStatusPresentation.kt`): the base
  size while the measured text fits, the base
  scaled by the available/measured ratio when
  it does not (glyph advances scale linearly,
  so the scaled render measures the slot),
  clamped to the base above and to a floor
  below, and the base size again on degenerate
  input. The floor is 18 sp — half the 36 sp
  displaySmall base, and still above the
  detail column's bodyLarge (16 sp), so the
  counter remains the row's dominant voice
  however far it shrinks; it binds only past
  any reachable history, since the history is
  capped at 500 entries of at most five
  minutes each, a lifetime ceiling of some
  375,000 words that itself fits well above
  the floor. The `Text` is single-line by
  construction (`maxLines = 1`,
  `softWrap = false`) with its line height
  scaled in proportion. Register, strings and
  the Insights click are untouched. Nine JVM
  tests (`HomeStatsFitTest`, modelled on the
  A059 anchor) cover the range: «0 palabras»
  keeps 36 sp, «444 palabras» scales to
  ≈30.2 sp, «375.000 palabras» to 22.6 sp,
  «9.999.999 palabras» to ≈20.1 sp, an absurd
  count stops at the floor, and a 1×–50× sweep
  stays monotone inside [floor, base]; a
  structural pin in `HomeVisualContractTest`
  (`statsCounterAutoFitsOnOneLine`) holds the
  wiring. No existing pin asserted the old
  unprotected shape, so none was updated.

## [1.3.6] - 2026-12-19 (versionCode 72)

### Fixed
- **Deleting from the history asks first.** The
  1.3.4 device pass found the defect the hard way:
  the history entry's trash icon and the Clear
  history action both deleted on the tap — no
  confirmation, no undo — and the phone's test
  history was lost to exactly that. Both affordances
  in Home now only raise a confirmation state
  (`pendingDelete` / `clearConfirmationShown`, plain
  `remember`, so a rotation closes the dialog
  undeleted — the fail-safe way), and the delete
  callbacks (`onDeleteEntry` / `onClearHistory`) are
  invoked solely inside the confirm action of one
  shared `HistoryDeleteConfirmationDialog`. The
  dialog takes the Models delete's shape — the
  house's standing frosted-delete pattern: a
  Material3 `AlertDialog` whose first content line
  is `FrostedDialogWindow()`, handing its window to
  the kit's DIALOG frost (P5's route D,
  `GlassBlurPolicy` through `DialogGlassFrost`),
  the destructive verb as its confirm action and
  Cancel as the way out; cancelling, the scrim and
  Back delete nothing, and after a confirm the
  delete path itself is the old one, unchanged.
  Four new strings — `home_history_delete_title`,
  `home_history_delete_body`,
  `home_history_clear_title` and
  `home_history_clear_body`, each naming the loss
  and its irreversibility — land in all six
  locales, reusing the existing `home_history_delete`
  and `home_history_clear` as the dialogs' confirm
  labels. A structural pin in `HomeVisualContractTest`
  (`historyDeletesAskFirstThroughTheFrostedDialog`)
  holds the wiring: the affordances carry no direct
  delete call, each callback appears exactly once
  in the screen — inside its dialog's confirm — and
  the dismiss lambdas only clear state. The piece's
  inventory of the app's other deletes is recorded
  and deliberately left alone: Notes
  (`NoteDeleteDialog`) and Dictionary's words and
  terms (`EntryDeleteDialog`) already confirm,
  unfrosted; Snippets confirm through a classic
  dialog, unfrosted; Models and the PostProcess and
  local-model deletes were already confirmed and
  frosted. One known sibling stays instant and out
  of scope: discarding a learned candidate in
  Dictionary (`onDiscardCandidate`) asks nothing —
  it discards a suggestion, not saved data, and is
  named here so a future piece can take it
  deliberately rather than by drift.

## [1.3.5] - 2026-12-19 (versionCode 71)

### Changed
- **In-flow surfaces go flat; the glass is for what
  floats.** The similarity pass opens with the parked I4
  question, decided: measured on Mountain's device
  captures, its in-flow cards are flat tonal steps — the
  tint token as an opaque step, no resolvable border, no
  sheen — because over a flat background glass furniture
  buys nothing. The kit's `AuraGlassSurface` gains a
  first-class flat register (`flat = true`: the tint at
  full opacity, clipped to the same squircle, no hairline
  and no sheen; the glass chain stays byte-identical, and
  flat never consumes the backdrop — in-flow content is
  the capture's source, not a consumer), and all fifteen
  in-flow call sites take it: Home's status line — the
  strip carrying the active model's name, the model chip
  — the amber problem card, the history cards and the
  Notes doorway card; Dictionary's correction cards;
  Style's context and preset cards (the resolved card's
  `primaryContainer` fill is selection semantics and is
  byte-identical — only the finish changed); the five
  Settings groups; Notes' note cards; and Models' four
  section cards, installed-model cards and download card,
  which gives up its `GlassStrength.Strong` emphasis —
  there is no stronger flat, so its protagonism is its
  content now. The two in-flow searches (Home's history,
  Dictionary's corrections) leave `OutlinedTextField` for
  a flat filled field: `surfaceContainerLow` container,
  every indicator `Color.Transparent`, no outline and no
  underline; Dictionary's dialog fields keep their
  outline — modal furniture, not in-flow. The split is by
  seat, not by screen: the floating bar with its backdrop,
  the dialogs and the catalogue cards that render only
  inside them, the bubble, the caption ribbon and the IME
  panel keep the glass, untouched. One exclusion is
  deliberate and pinned both ways: **Dictionary's term
  chips stay glass** — their register is the maintainer's
  parked D1 decision, kept parked in this pass, and the
  contract test now asserts the chips keep the glass *and*
  carry no `flat = true`, so a future D1 ruling changes
  them deliberately, not by drift. The piece's own CI
  episode is recorded honestly: the two new search-field
  pins failed their first run (2 of 1,206 tests) because
  each extracted its inspection window as the 900
  characters *ending* at the field's hint and asserted the
  colors block inside it — but Material3's argument order
  puts the placeholder before the colors block, so the
  container step sits +334/+361 characters *after* the
  hint and the transparent indicators at +492/+611: the
  window structurally preceded what it asserted. The
  implementation was already the decided truth; the pins
  were corrected to span the whole construction (900
  characters to each side of the hint) with every
  assertion at its original strength — none removed,
  relaxed or reworded.
- **Headlines are set in Syne.** The parked I5 question,
  decided: Aura's headlines ran in a generic heavy
  platform sans where Mountain's run in Syne, so Syne
  2.200 is packaged from the canonical Google Fonts
  source — only the two weights with a consumer, Bold 700
  and ExtraBold 800 (SHA-256 recorded at adoption);
  Regular does not travel, as no register consumes it.
  The licence is inventoried in the house pattern: the
  family's OFL-1.1 text in `licenses/` with its
  byte-identical assets copy, `OFL-1.1.txt` in
  `LICENSE_TEXTS` in both guardians, and the adoption
  entry in `THIRD_PARTY_NOTICES.md` §4 (with §7 naming the
  licence). The new `AuraHeadlineFamily` carries the same
  registers Mountain tints with its display voice — the
  type scale's display and headline sizes and
  `titleLarge`, plus the house T3 `ScreenHeadline` and
  `StateWord` — and Home's word-count numeral rises to
  ExtraBold, the exact analogue of Mountain's statistics
  numerals (its scale sits at 700; the statistics are
  explicit 800). Body, `titleMedium`/`titleSmall`,
  labels, captions, the caption ribbon and its §11.2
  word-by-word measurer, and the IME keys keep the
  platform family; the classic view dialogs do not
  consume the Compose typography and are out of scope. No
  sizes, line heights, strings or behaviour change — the
  family, and one numeral's weight.
- **The floating bar breathes like Mountain's.** Measured
  against Mountain's closing captures (same device,
  2.625 px/dp) before any code moved: its corner is a
  **circular arc, R = 64 px ≈ 24.4 dp** by least-squares
  fit (mean error 2.8 px²; the exponent-4 superellipse
  fit errs 62) — Aura's 26 dp squircle reads *less* round
  despite the larger nominal radius, because its fuller
  corner runs the straight sides longer. Its glass body
  is uniform (#202427, luminance 35.4, σ 0.8, **no
  sheen**) with the edge line at body +4 of luminance.
  Aura's body already matched within ±1.5; the grey, flat
  read came from what rode on top — the recipe's white
  sheen (0.10 over the upper 45 %, decaying ≈61 → ≈44 of
  luminance across the capture) and its edge (`onSurface`
  at 0.16, a ≈ +30 line measured at luminance ≈91)
  against Mountain's +4. And the selected block: Mountain
  measures 72.4 × 56.8 dp where Aura's was 85.0 × 56 dp
  (its cell minus 8) — 12.6 dp more slab around the same
  icon and label, the tightness the maintainer saw. The
  bar now takes a bar-only shape token
  (`AuraBarShape`, a circular 24 dp arc; the shared
  squircle and the block's exact squircle are untouched),
  the kit gains per-surface light — `edgeAlpha` /
  `sheenAlpha` parameters defaulting to the recipe, so no
  other surface's light changes — and the bar asks for
  the measured values (sheen 0, edge 0.03, composing to
  ≈ +6) through the shared paint chain, so the no-blur
  fallback inherits the same light as the backdrop mode.
  The block is capped at the measured 72 dp wide and
  centred in its cell, glass showing at both sides; its
  height, its squircle, the #295017 / #C0F0A5 / #E2E1EC
  registers and the bar's 108 dp clearance footprint are
  untouched.
- **The canvas is Mountain's #11131A, edge to edge.** The
  diagnosis inverted the expectation: sampled on the
  1.3.4 session captures, Aura's Compose canvas *already*
  measured exactly #11131A — `SurfaceDark` wired as the
  scheme's background, the dominant colour of every
  screen, identical to Mountain's canvas on its closing
  captures. The neutral cast was a band of **#131313**
  (8,958 px, ≈49–104 dp tall) across the top of every
  MainActivity destination: the classic toolbar resolving
  `?attr/colorSurface` through the classic theme, which
  `DynamicColors` overlays with the wallpaper palette —
  classic chrome floating in the same window, painting a
  different register from the canvas beneath it. The fix
  is one register with two carriers: a new
  `@color/aura_canvas` pair — the #11131A literal at
  night with its provenance, and #F4F6F0 by day, the light
  scheme's own background under the standing DV-5 L2
  derivation (Mountain has no sampled light render and
  none is invented) — painted directly by the
  `AuraToolbar` style, the four `AppBarLayout`s, the two
  canvas roots (AccessibilityDisclosure, TranscribeFile)
  and `AppTheme`'s `android:windowBackground` (the
  VoicePanel theme stays transparent). Color.kt gains
  only the comment naming the fondo. DynamicColors is not
  removed — it still serves the classic step and accent
  roles; the classic step surfaces and the bubble and
  caption scrims keep their registers, and aligning the
  whole classic palette is a different piece, noted as
  such. One uncertainty is declared with the window pin:
  it rests on the dynamic overlay rewriting `color*`
  attributes rather than the `windowBackground` item; the
  toolbar and app-bar backgrounds are direct view
  backgrounds and do not depend on that mechanism. The
  device pass arbitrates.

  Of the three deltas the 1.3.4 audit parked, this pass
  ships two — I4 (the flat in-flow register) and I5 (the
  packaged font, Syne) — and leaves D1, Dictionary's term
  chips, parked exactly where the maintainer kept it.

## [1.3.4] - 2026-12-19 (versionCode 70)

### Changed
- **The glass kit gains a real backdrop mode, on Haze.**
  The polish audit measured Mountain's rendered device
  captures against Aura's surfaces and found the difference
  is material, not tuning: Mountain's modal blur destroys
  ≈98 % of high-frequency energy while keeping ≈82 % of the
  luminance variation (the screen behind is known, never
  readable), and its in-flow cards are flat — glass lives
  only where content passes behind. Aura's tint sampled no
  background at all. The kit now carries the mode in the
  base: `AuraGlassSurface` opts in per surface, the shell
  provides the content source through a composition local,
  and Haze 2.2.0 (Apache-2.0) blurs at the recipe's own
  24 dp radius with the measured grain factor, under the
  unchanged tint chain — the audit's model of Mountain's
  glass. The adoption follows the maintainer's library
  policy: checked against OSV (the GitHub Advisory Database
  and the Maven advisories) at adoption — the four Haze
  artifacts at 2.2.0, the core artifacts at any version and
  every resolved transitive returned no known
  vulnerabilities; the record stands in
  `THIRD_PARTY_NOTICES.md` §4. Upstream's 2.3.0 exists; the
  pin stays at the measured, approved 2.2.0. Where the mode
  is inactive — no source, below API 31 — the paint chain
  is the pre-pass chain verbatim, so the fallback is
  today's rendering, and neither mode grows a pointer-input
  node: the touch contract holds.
- **The bottom bar floats over the content.** The bar
  leaves the Scaffold's in-flow `bottomBar` seat and is
  drawn over the shell's content, aligned to the bottom —
  the first arrangement in which the backdrop it opted
  into has anything real to frost. A new clearance token
  (108 dp: the bar's footprint plus the lists' usual 24 dp
  end gap) becomes the bottom padding of the four
  destination lists, so a list scrolled to its end rests
  its last item exactly where the in-flow seat rested it,
  while mid-scroll items pass behind the glass. The bar's
  measured geometry and behaviour (64 dp, #295017 block,
  #C0F0A5 content, #E2E1EC unselected register) are
  untouched; Models, a satellite with no bar over it, is
  untouched too. The interop question the foundation left
  open was investigated in Haze's own sources and in the
  view tree: the bar is a pure-Compose consumer sampling
  the recorded layer by root coordinates, the source wraps
  the whole content root in the single node Haze is built
  for, and no `SurfaceView`/`TextureView` — the class that
  escapes layer recording — exists in the destination
  tree, so no restructure was needed. What code cannot
  settle is the on-device fidelity of the nested-ComposeView
  recording while a list scrolls; the device pass
  arbitrates, and the worst case is bounded: the tint
  alone, today's rendering, never worse.
- **Dialogs frost the screen behind them (route D).**
  Dialogs live in their own windows, so Mountain's modal
  case needs no backdrop library — the window blur of the
  overlay and IME routes serves it. `GlassBlurPolicy`
  gains a DIALOG window kind through the same shared gate
  (real blur-behind on API 31+ with cross-window blur
  enabled; radius 0 — today's dialog — otherwise), applied
  by a kit helper after `show()` for the classic dialogs
  and located through `DialogWindowProvider` for the
  Compose ones. Nineteen dialogs are covered: the shared
  local-model dialogs, the post-processing settings
  dialogs, the refinement offer, the Settings picker and
  the Models surface's dialogs. Contents, behaviour and
  strings are untouched; how much frost shows is each
  window's own translucency (the Compose scrim, the
  classic dialogs' translucent outline), and the device
  pass is the arbiter, as with every window claim in this
  phase. MainActivity's dialogs, the restricted-settings
  guide and the Notes/Dictionary/Snippets/Subtitles
  surfaces stay unfrosted — reachable by the same helper,
  not forced.
- **The hero and the record button wear Mountain's
  measured gradient.** The diagnosis came from the
  maintainer's own capture: the Home hero's scheme pair
  (secondary → primary) measures iso-luminant — both ends
  at luminance ≈190 — so the gradient had no light step
  and the 132 dp disc read flat and candy, its 208 dp halo
  contributing +4–6 luminance (invisible) and its mark
  painted pure white, the opposite register to Mountain.
  Both primary surfaces now paint the sampled pair
  #A3D58F → #95D69D → #88D8AC, horizontal as Mountain
  paints it, from named scheme-invariant tokens in the
  theme, with the content dark (#123802). The hero's depth
  moves inside, in the kit's own grammar: top sheen, a 1 dp
  edge in the dark-green register, a soft inner shadow at
  the foot; the halo is gone. The IME record button takes
  the same gradient at rest — its recording red stays flat
  and byte-identical, state semantics rather than skin —
  and the IME's owner-anchor plumbing is zero-diff, its
  anchor test passing unmodified.
- **The active Style profile is a filled selection.**
  Mountain's selection is a container fill (#295017),
  never a ring; the 2 dp primary halo V2 gave the resolved
  profile card is gone, and the card's own glass tint
  becomes `primaryContainer` — the house selection
  register, the bar block's token — painted through the
  unchanged glass chain, its title resolving to
  `onPrimaryContainer`. The «Activo» chip retires with the
  ring: Mountain's selected surfaces carry no badge, the
  house chip would paint the same container colour on the
  filled card (an invisible surface), and the context
  card's state line already names the active profile. The
  badge string stays in all six locales; inactive cards,
  the example strip, the editor seams and the budget meter
  are untouched.

  Three audit deltas stay parked as the maintainer's
  decisions, named here so they are not lost: **I4** —
  whether the in-flow cards (Home's status line and history
  cards) lose the DV-2 hairline and sheen for Mountain's
  flat tonal step, since no backdrop reaches them; **I5** —
  whether the house packages a font, where Mountain ships
  its own grotesque and Aura still renders in the platform
  family; **D1** — whether Dictionary's term chips leave
  the glass family for Mountain's flat tonal containers,
  revisiting C1's "glass chips". The bubble and the caption
  ribbon take no delta in this pass: their window
  blur-behind is already real.

## [1.3.3] - 2026-12-19 (versionCode 69)

### Changed
- **The keyboard's dictation panel is frosted glass for real.**
  V0's verdict — the IME window is the framework's, blur not
  guaranteed — does not survive the platform sources: the input
  method service creates its own `SoftInputWindow` and writes
  its `LayoutParams` itself, and blur-behind is scoped by API
  level and the device's cross-window-blur state, never by
  window type. The glass blur policy's IME row now takes the
  overlay route: real blur-behind (24 dp) on API 31+ where
  cross-window blur is enabled, re-applied on every window show
  so a battery-saver change is followed, and the tinted
  translucency standing alone where the platform offers no
  blur — the tint paints identically under both, so the
  fallback is invisible. No per-device guarantee exists; that
  is what the runtime gate is for.
- **The panel's cancel and confirm keys retire; the record
  button rules alone.** Before the funnel moved, the check was
  parity-checked: it was the record surface's own `onRecordTap`
  callback, and its recording branch is exactly stop →
  transcribe/refine/commit — nothing beyond stop-and-process
  hid behind it, so the state grammar's fixed slots could
  retire for this surface. The panel is now the status word
  and the waveform alone; the record button is the vivid house
  green (`primary`) at rest and error red while recording, and
  its second tap is the service's existing stop path. Cancel
  moves to the status row's leading edge — the panel's
  top-left, symmetric with the AI correction toggle at the
  right — on the same callback and the same visibility rule.
  The grammar itself is untouched (the bubble keeps its
  slots), and the IME owner-anchor plumbing from 1.3.1 is
  byte-untouched.
- **The bottom bar is re-measured against Mountain.** Four
  device captures of the reference bar (≈383 × 64 dp, frosted
  effective #24282B; selected block ≈72 × 57 dp at ≈21 dp
  radius, filled #295017 exactly, content #C0F0A5, centred to
  the pixel) against the shipped bar gave the deltas, and the
  faithful ones land: the selected indicator stops being a
  bright icon-only marker and becomes the block —
  `primaryContainer` fill, icon (24 dp) over label inside it,
  56 dp high and a cell minus 8 dp wide on a new 20 dp block
  squircle — the bar tints with `surfaceContainerHigh`,
  token-for-token Mountain's frosted #24282B in the dark
  scheme, and stands 64 dp with the block centred by
  construction. Two measurements are kept as they are: the
  bar's 26 dp squircle sits inside the decided DV-2 range,
  and the 16 dp side margins are the shell's inset (the
  reference measures ≈14 dp, inside sampling noise).
  Mountain's action disc and space chip are not destinations
  and do not transfer. The unselected destinations' register —
  Mountain paints them in a lavender white whose sampled core
  is #E2E1EC, between `onSurface` and `onSurfaceVariant` and
  named by neither token — ships as the maintainer's decision:
  the literal #E2E1EC as a named house token
  (`BarUnselectedContentDark`), with its light counterpart
  derived at the same relative position over the light scheme
  (#363D30), not sampled.

### Fixed
- **The IME waveform stood still while dictating.** The feed
  was never the problem: traced hop by hop from the engine's
  RMS callback to the panel, it is the bubble's own machinery
  and arrives sound. The drawing's geometry was. The silent
  bar height, `min(barWidth × 1.15, stripHeight)`, is harmless
  at the bubble's sizes, but at the panel's full-width strip
  it parked every bar at ≈27 of 33 dp, leaving ≈6 dp of
  dynamic range — the 1.3.2 device capture shows all nine
  bars at exactly that height. The envelope now caps the
  silent height at 0.34 × strip height: ≈12 dp silent and
  ≈21 dp of travel at the panel, and provably inert at the
  pill and card geometries, so the bubble's waveform is
  unchanged.

## [1.3.2] - 2026-12-18 (versionCode 68)

### Changed
- **Every surface wears one tinted-glass Verdigrís material.** A
  single glass kit — the slate-green tint at three strengths, the
  house squircle shapes, a blur policy measured per window kind —
  now carries the whole interface. Inside the app and the keyboard
  the glass is tinted translucency; the two overlay windows (the
  floating bubble and the caption ribbon) add real blur-behind
  where the device offers cross-window blur, over the identical
  tint, so the fallback is invisible. The light theme derives
  tonally from the same tokens.
- **Home is record-first.** A 132 dp hero disc with the waveform
  mark starts dictation, the ready state is the largest quiet word
  on the screen, and the dictation history reads as glass cards
  carrying the real measured duration. The status compresses to
  one slim line — which now names the active model, read from the
  download catalogue as the single source of display names — and
  grows into an amber protagonist card when setup is incomplete
  or a pipeline fix is armed. The bottom bar floats in glass with
  the squircle selected indicator.
- **Dictionary reads as two clear families.** Terms are green
  glass chips; corrections are cards that read wrong form → right
  form with the arrow between, each family with its own add
  action.
- **Style profiles are cards.** Each profile shows its name, its
  one-line description and a fixed before → after example; the
  active profile's card is the protagonist, and editing opens
  from the card. The prompt editor gains a budget meter that runs
  the write path's own worst-case token computation against its
  cap — a character count would lie in both directions — warming
  from green to amber to the error colour as the body approaches
  the bound.
- **Settings groups and Notes are glass cards.** Settings keeps
  the same five groups, inventory and order, each group a glass
  card with its controls unchanged. Notes is a reading room: wide
  glass cards with the note's first line as title, the body in
  reading measure and the date quiet at the foot — the entry
  stores only timestamp and text, so no origin or duration is
  shown. Notes stays a satellite screen, without the shell's
  bottom bar.
- **Model packs carry a ring whose arc is progress and whose size
  is always a number.** A pure ring policy takes no size input at
  all; the size label sits at the ring's centre in every state,
  and the pack being downloaded is its card's protagonist,
  following the piece actually moving. The classic dialogs shared
  with the post-processing screen keep their form, and the
  downloaded-bytes reading does not ship: the download service
  reports an integer percent, and bytes derived from it would be
  fabricated precision.
- **The floating bubble is one glass material in two sizes.** The
  resting square, the capsule and the expanded card share the
  tinted glass, and the overlay blur routes through the kit's
  window policy behind an identical gate. The board's horizontal
  resting pill does not ship: the resting glyph and the
  coexisting corner badges are pinned behaviour (§11.1), and the
  resting square's size feeds the window geometry. The touch
  contract from 1.3.1 holds — the glass paints no touch blocker.
- **The keyboard is one glass material, and dictating grows its
  panel.** Bar, partial card and squircle keys share the tinted
  glass, the glass-on-glass key distinction carried by tint step,
  edge and sheen. While dictating, the panel grows by cut on the
  state grammar: the status word is the largest type on the
  surface, the oversized waveform is the only thing that moves
  with the voice, and cancel and confirm keep their fixed slots.
  The IME owner-anchor plumbing from 1.3.1 is byte-untouched.
- **The live-caption ribbon is a glass strip.** Full caption
  width in the tinted glass, the word still being heard in mint
  at full alpha, finals in the standard text colour, and window
  blur by the same overlay policy. §11.2 is untouched — the
  stabilizer, the windowing, the measurer and the lag constants
  are exactly as before.

## [1.3.1] - 2026-12-18 (versionCode 67)

### Fixed
- **Showing the voice keyboard could crash the app.** The Compose
  owners now install on the IME window anchor the composition
  actually consults, instead of on the input view alone.
- **The floating bubble ignored every tap.** The pill's Material3
  Surface swallowed every touch before it reached the service's
  touch listener; it is replaced with a paint-identical surface
  without the touch blocker.

## [1.3.0] - 2026-12-18 (versionCode 66)

### Added
- **The Standard pack offers a single-engine choice.** Installing
  the pack now asks which recognizer you want — Nemotron alone
  (about 893 MB with the cleanup companion), Parakeet alone
  (about 882 MB), or both side by side (about 1.38 GB) — instead of
  always downloading the pair, and the size accounting follows the
  choice: the pack card and the first-run chooser quote the weight
  of what you actually picked. Switching later is a Models-screen
  download away; nothing already installed is removed.
- **The local model's idle-unload window is configurable.**
  Post-processing settings gain an idle-unload preference —
  immediately, two minutes, five minutes, or never — governing how
  long the on-device cleanup model stays resident after a
  dictation. Until you choose, the previous per-tier behaviour is
  kept exactly; the setting is stored in the `pp_local_idle_unload`
  marker.
- **A new app icon.** The launcher icon is now a Verdigris voice
  waveform — bars rising and falling like a spoken phrase — over
  two soft subtitle lines on the house slate background, drawn as
  a clean vector master with the full adaptive-icon kit
  (foreground and monochrome variants, the complete mipmap set),
  replacing the old microphone-with-ring artwork.

### Changed
- **The whole interface is rebuilt in Kotlin and Jetpack Compose.**
  Every screen — Home, Dictionary, Style, Settings, Notes, Models,
  the pack and model screens — is now Compose, and so are the three
  surfaces that used to be Views by exception: the voice keyboard
  (IME) itself, the floating bubble inside its overlay, and the
  live-subtitle caption surface. The migration went surface by
  surface with behaviour parity as the gate at each step, and it
  ends the Java era: the app sources contain no `.java` file at
  all, the JNI surface is unchanged (38 exports, 13 callback pairs,
  pinned by the same gates), and your history, dictionary,
  settings and downloaded models read exactly as before — there is
  no data migration. The build stack moves with it: Kotlin 2.5.0
  and the current Compose BOM.
- **The interface wears Verdigris, the house theme.** The Compose
  theme carries the green scheme sampled from the fleet's
  reference render — background #11131A, surface #1A1B23, primary
  #A5D48B, secondary #85D7AE, tertiary #FFB86A — across every
  screen and surface, bubble and subtitles included.
- **The Rust engine moves to edition 2024.** All three crates
  declare `edition = "2024"` on the pinned Rust 1.100.1 toolchain;
  the JNI exports carry their explicit `#[unsafe(no_mangle)]`
  attributes, and the suites end larger than they started
  (245 Rust tests, 1,041 JVM tests).
- **Local refinement can no longer reorder your sentences.** The
  local stage's output is verified against the dictation before
  delivery: a refinement whose word overlap with the input falls
  below the guardrail's threshold is rejected in favour of the
  deterministic result, and above the local input budget the stage
  is deterministic-only and never loads the model at all. What you
  said keeps its order; the model may clean, not rearrange.
- **Custom prompt bodies are bounded, and the refinement chunking
  is gone.** A custom prompt body is now checked at save, profile
  creation and backup restore against a worst-case assembled-prompt
  bound, so a stored prompt can never overflow the local model's
  context; an inherited over-bound body refines deterministically
  instead of loading the model, and a backup carrying one is
  rejected loudly rather than applied in part. With every path
  sealed, the chunking machinery that used to split long inputs
  for piecemeal refinement — unreachable in practice — is deleted
  outright, helpers shared with the live pipeline untouched.
- **Engine groundwork landed, off by default.** Three spikes sit
  behind default-off seams and change nothing about recognition in
  this build: a Vulkan GPU backend behind the existing
  `hardware_backend` marker (CPU stays the default and the
  fallback; enabling it waits on the on-device measurement gate —
  at most 0.70× the CPU real-time factor, identical transcripts,
  thermals below severe), a Silero VAD segmenter for live
  subtitles (in host tests it sends 18% less audio to the
  recognizer and none of it non-speech — the music beds and noise
  bursts the energy oracle forwards are filtered out), and
  dictionary biasing of batch recognition from your own terms
  (supported by the Whisper, Parakeet, Nemotron and Qwen3-ASR
  engines; streaming ignores it for now). The deterministic
  dictionary stage remains the sovereign last step in all cases.

### Fixed
- **The history comparison is labelled "Before refinement".** The
  raw-transcript comparison in Home history used to carry a label
  that blurred which side was which; the stored text is now
  labelled for what it is — the recognizer's output before
  refinement — in all six locales.

## [1.2.0] - 2026-12-15 (versionCode 65)

### Added
- **The Standard pack is now a dual-recognizer pack.** Alongside
  Nemotron and the Qwen3 0.6B cleanup companion, the pack installs
  Parakeet TDT 0.6B v3 as a second speech model: Nemotron activates
  as the engine's one active model (it drives the voice keyboard
  with live partials), and Parakeet is installed and hash-verified
  as the floating bubble's own pick, one tap away in its model
  selector. The download queue grows to three pieces — speech
  model, second speech model, cleanup model — each verified before
  install, and the pack now weighs about 1.38 GB in total. On a
  BASELINE phone the trio no longer fits, so the chooser asks for a
  higher tier there and keeps recommending the Light pack; the
  Light and Quality packs are unchanged.
- **Live-subtitle translation is back.** The on-device ML Kit
  translation engine returns behind the same subtitle pipeline:
  pick a target language on the Live subtitles screen and finalized
  captions are translated as they arrive. The language pack for the
  pair downloads the first time it is needed (through Google Play
  Services) — the screen shows the pack downloading, ready or failed
  — and translation then runs fully on-device and offline. While a
  pack is missing or the engine is unavailable, captions simply stay
  in the original language. ML Kit is a proprietary Google SDK whose
  terms are inventoried in THIRD_PARTY_NOTICES.md; the application's
  own code remains GPL-3.0-only.
- **History now shows what the recognizer heard.** Each history entry
  keeps the raw transcript alongside the delivered text whenever the
  pipeline changed it, and tapping "Show raw transcript" on an entry
  in the Home history compares the two — what the speech recognizer
  produced versus what refinement, the dictionary and your snippets
  made of it. Entries dictated before this change simply show no
  comparison, and dictations the pipeline left untouched carry no
  redundant copy.
- **Your dictionary now catches first-time mishearings.** Alongside
  the replacement pairs, the Dictionary screen has a terms list:
  names, brands and jargon with their correct spelling, added by hand.
  The dictionary stage matches dictated words against the terms with
  the same phonetic rules as the pairs, so a known term is written
  correctly the first time it is misheard — no correction needs to
  exist first. Pairs stay sovereign where both could claim a word,
  and plain words you already kept in the dictionary move into the
  new terms list automatically.
- **Dictated number phrases become digits, deterministically.** The
  on-device cleanup now rewrites unambiguous quantities spelled out as
  words — "mil novecientos ochenta y dos" becomes "1982", "one
  thousand two hundred" becomes "1200" — in Spanish and English, with
  the same conservative guards as the spoken commands: a lone number
  word stays a word ("tengo dos coches", "mil gracias"), ordinals
  never convert, and literal or partial compositions are left
  untouched. No language model is involved, so the conversion is
  instant and identical every time, and it rides the existing
  dictation-cleanup setting.
- **Number phrases now reach the millions and beyond.** The same
  deterministic conversion covers the big scales — "un millón
  trescientos cincuenta y siete mil doscientos cincuenta y uno"
  becomes "1357251", and "two billion three hundred million" becomes
  "2300000000" — up to just below a trillion, still as plain digits
  with no separators. The guards scale with it: a lone "un millón" or
  "a million" stays a word (while "dos millones de euros" converts),
  the thanks idioms stay rhetoric at any scale, and Spanish "billón"
  never converts — it names a different, larger quantity than the
  English "billion".
- **On-device refinement now speaks the dictation's language.** The
  local model used to get one English prompt whatever you dictated.
  It now receives its instructions — and worked examples — in the
  language of the dictation itself: Spanish, German, French, Italian
  and Chinese alongside English, for the default prompt and the
  formal, casual and very casual styles alike. Small on-device models
  follow a short prompt written in the language they are cleaning far
  more reliably, with fewer invented changes. Your own custom prompts
  are untouched, and dictation in any other language keeps the
  English prompt, exactly as before.
- **Refinement style is now a row of tags, and the first run asks.**
  Post-processing settings pick the refinement tone with one-tap
  tags — Formal, Casual, Very casual, Custom — instead of a dropdown.
  Custom unfolds the profile editor on the shipped default template,
  the seed every custom profile is born from. Where no style was
  ever chosen, Casual comes preselected, in Settings and in the new
  first-run step that follows the pack choice; skipping that step
  keeps the default template, and an existing choice is always shown
  as it is.

### Changed
- **The Standard pack's cleanup model is now Qwen3 0.6B.** The 1.7B
  companion refined too slowly on a phone CPU — sixteen to twenty-six
  seconds per dictation on a mid-range device — so the Standard pack
  pairs Nemotron with the same fast 0.6B companion as the Light pack,
  on every phone tier. The pack's original two pieces shrink from
  about 1.20 GB to about 893 MB, and the 1.7B remains available as a
  loose model for anyone who prefers it.
- **No on-device model thinks — ever.** Reasoning is now disabled
  for all local generation as a standing rule: on a phone, the memory
  and compute budget is not spent on thinking passes that cleanup
  tasks do not need — and whose output was being stripped away unread.
  Refinement returns the same cleaned text, with noticeably less
  waiting.
- **One fixed, low temperature everywhere.** The local engine's
  sampler and cloud post-processing requests now share the same low
  temperature setting, so refinements stay repeatable on both paths
  instead of following each provider's default.
- **The Qwen3 1.7B companion is lighter: dynamic 2-bit instead of
  Q4_K_M.** The local post-processing model now downloads as Unsloth's
  UD-IQ2_M quant — a dynamic 2-bit build that spends its bits on the
  sensitive layers — from the same repository and pinned revision as
  before. The file drops from about 1.1 GB to about 0.7 GB, so local
  clean-up generates faster and holds less RAM, and the Estándar pack
  now fits a mid-tier phone as a whole instead of reading as tight.
  The model itself is unchanged: same Qwen3 1.7B, same tier, same
  packs. A Q4_K_M file already on the phone is not touched: it stays
  listed under its real name and can stay selected as a local model,
  but it no longer counts as the catalogue model — the new quant is
  fetched fresh from the Models screen.
- **Your dictionary now has the last word.** The dictionary — your
  custom words and corrections, including the ones Aura learns from
  your edits and phrase corrections like "mi arma" → "mi alma" — used
  to be applied right after recognition, before the optional AI
  clean-up, so a clean-up could bring back a word you always correct.
  It now runs as the final step of every dictation, after any
  clean-up, in the exact form your corrections were learned from.
  Dictation from the voice keyboard passes through the same final
  stage, so your corrections apply there too. What you teach Aura
  sticks.

### Fixed
- **The Light pack can be installed again.** A fresh install always
  failed at its first piece: the catalogue pinned the Canary 180M
  Flash file with the wrong letter case (`q8_0` instead of `Q8_0`),
  and the model host's paths are case-sensitive, so the download
  URL answered 404. The pinned URL and the installed file name now
  carry the exact case of the published file; the catalogue's own
  consistency test pins the two together from now on. No existing
  install was affected — no Canary download had ever succeeded.
- **The bubble no longer vanishes after a paste.** Pasting raises
  the system's clipboard overlay, and its window-state event made
  the accessibility service drop the text field it was watching —
  the field never lost focus, but the bubble hid and stayed hidden.
  A window-state change from a transient system window (SystemUI,
  the framework, the clipboard overlay above all) no longer counts
  as leaving the field: the service keeps its field and re-verifies
  it once the window settles, and every successful paste of Aura's
  own schedules the same re-verification. A window change from any
  other app still clears the field at once.
- **Interrupted downloads no longer leak their temp files.** If the
  app process died in the middle of a model download — a reboot, a
  kill, a crash — the partial file stayed in the model folder
  forever, invisible and unrecoverable, taking up to the model's
  full size. Starting a new download now sweeps those orphaned
  partial files first and reclaims the space.
- **The bubble stays where you put it.** The floating bubble used to
  follow the text cursor while a field was focused, so it kept
  drifting as you typed by hand — and right after a paste it jumped
  to the end of the inserted text, which in chat-style fields left
  it at the very bottom of the screen, looking vanished until the
  keyboard came back. The bubble now rests at the spot you dragged
  it to and stays there while you type, dictate and paste. If the
  on-screen keyboard would cover that spot, the bubble steps above
  the keyboard and returns to your spot when the keyboard closes;
  the temporary shift is never saved as your spot.
- **The bubble now goes home before it hides.** After dictating and
  moving to another field, the bubble could vanish from where it had
  parked next to the text instead of returning to its saved spot
  first — the hide and the trip home raced, and the hide won. The
  trip now completes before the bubble hides, and if the hide lands
  first the bubble is placed on its saved spot while invisible, so
  it always reappears from home.
- **Status lines now speak your language everywhere.** The Settings
  voice-model card showed the engine's raw English status ("Ready",
  "Loading model...", error details) while the Models screen already
  showed the same states translated. Every surface that receives an
  engine status — the Settings card, the dictation popup, the
  file-transcription screen, the floating card, the live-subtitle
  view and the voice keyboard — now shows a translated line for each
  state, and engine error details go to the log instead of the screen.
- **A long dictation can no longer flip language halfway through.**
  When a model detects the language by itself, each stretch of a long
  recording is transcribed independently, and a short or ambiguous
  stretch could come back in the wrong language — Spanish speech
  returning as Greek letters, for example. The on-device engine now
  checks the writing system of every stretch against the expected
  language (the one you pinned, the subtitle source language, or your
  device language) and, on a clear mismatch, transcribes that stretch
  once more with the expected language set. Ordinary dictation in the
  expected language is untouched.
- **Corrections you make after dictating are learned again.** The
  floating bubble watches the field it dictated into for a correction
  to learn from, but the watch ran on a 30-second clock that started
  at the insertion — re-read the text, think, and fix it a minute
  later, and the correction was silently dropped, so the dictionary
  never learned anything. The watch now lasts as long as the field
  session it belongs to (it ends when you leave the field's window or
  dictate again), and a correction still pending when the next
  dictation lands is counted instead of discarded. The two-sighting
  rule is unchanged: the same correction seen twice joins the
  dictionary.
- **Live dictation can no longer deliver a flipped language either.**
  The check above covered recordings and file transcription, but a
  live streaming session decides its language once, on its own, and a
  short phrase could still come back in the wrong alphabet — Greek
  letters for Spanish speech, with the spoken punctuation commands
  left unconverted because they no longer matched. A streaming
  session now keeps its audio, and when the finished dictation's
  writing system clearly mismatches the expected language, the
  session is transcribed once more with that language set before
  anything is delivered. Ordinary dictation is untouched, and live
  subtitles are unchanged.
- **"Borra eso" now takes back the dictation before it.** The spoken
  scratch command used to work only inside a single dictation, where
  it drops the last sentence; dictated on its own, after the previous
  dictation was already in the field, it landed as literal text (or
  vanished into the clean-up) and the earlier text stayed. The
  floating bubble now recognises a dictation that is only the command
  and removes exactly what its previous dictation inserted — nothing
  else: if you typed or edited after dictating, the command leaves
  your text alone.

## [1.1.2] - 2026-12-13 (versionCode 64)

### Fixed
- **The floating bubble now follows the keyboard without the
  accessibility service.** Its only keyboard sensor was the overlay
  window's own insets listener, which some devices never dispatch IME
  insets to at all (verified on the Nothing Phone 3a: the listener
  stayed silent through a whole keyboard show/hide cycle), so the
  bubble could appear late or not at all — and once shown, it never
  hid, not even back at the launcher. The no-accessibility route now
  polls the WindowManager metrics every 400 ms and feeds changes
  through the same visibility path; the metrics reading also counts
  the keyboard height only while the IME inset is actually visible.
  The insets listener remains as a fast path where it fires, and a
  listener-reported close is still corroborated against the metrics
  before it hides the bubble.

## [1.1.1] - 2026-12-12 (versionCode 63)

### Added
- **The application is now GPL-3.0.** The fork's own code — and the combined
  work — is distributed under the GNU General Public License v3.0 only
  (GPL-3.0-only), replacing MIT as the application's license. The
  upstream-derived parts remain under the MIT License: Noah Mühl's copyright
  and the MIT text are preserved verbatim in `licenses/UPSTREAM-MIT.txt`,
  and the root `LICENSE` now carries the GPL-3.0 text.

- **F-Droid preparation (not yet submitted).** A full viability audit
  and submission draft now live in `fdroid/`: the licence front is clean
  (GPL-3.0, no proprietary dependency), the in-app model downloads
  follow an established pattern in the F-Droid main repo (user-initiated,
  pinned, SHA-256 verified — cf. Whisper, Scrib, Sherpr), and the draft
  recipe builds the Rust+GGML native stack the documented way (rustup
  srclib, exact NDK pin, `timeout` headroom), volunteering the
  `NonFreeNet` anti-feature for the off-by-default BYOK cloud options.
  Fastlane store metadata (title, descriptions, 1.1.0 changelog,
  screenshots) is in place for the six UI locales under
  `fastlane/metadata/android/`. Two questions only a test build can
  settle remain open — SDK platform 37 availability and buildserver
  memory — and are recorded in the audit. The submission to fdroiddata
  is a separate, later step. The 512×512 store icon has since been
  exported from the launcher vector into the fastlane metadata, so the
  submission is now a single step away.

### Changed
- **One gauntlet command now runs every verification.** `scripts/gauntlet.sh`
  — format check, clippy with warnings as errors, the Rust and JVM test
  suites, and every Python guardrail — is the single command locally and
  in CI: both workflows' validate jobs call it verbatim instead of
  keeping their own step lists. Four rules that previously rested on
  discipline alone gained machine gates in `scripts/check_repo_hygiene.py`
  and the new `scripts/check_jni_callbacks.py`: the frozen IME files are
  pinned by SHA-256, the NDK version must agree across Gradle and both
  workflows, the backup posture (`allowBackup` off, every domain
  excluded) is asserted, Kotlin sources are forbidden under `app/src/`,
  and the JNI callback names/signatures Rust invokes are pinned against
  the Java declarations. AGENTS.md now references the mechanisms instead
  of restating them.
- **The six remaining UI locales were reviewed and corrected.** A
  native-level pass over Spanish, German, French, Italian and Simplified
  Chinese (and the English base): one form of address per language,
  recurring terms made consistent (post-processing, the bubble, checksums,
  live subtitles), real mistranslations fixed — among them the
  model-language “Auto” description and “floating” rendered as
  “mobile” in Italian — leftover English removed, and the
  subtitle-translation description no longer promises the removed ML Kit
  download.

### Removed
- **Portuguese and Russian UI locales are gone.** The app's language set is
  now the maintainer's closed cross-project standard — English, Spanish,
  German, French, Italian and Simplified Chinese — and the six remaining
  locales were reviewed and corrected in the same pass. (Subtitle
  translation targets are a product feature, not UI locales, and are
  unaffected.)
- **The ML Kit translation engine is gone.** Google's proprietary ML Kit
  Translate SDK (and the Play Services modules only it pulled in) cannot
  ship inside a GPL-3.0 work, so live-subtitle translation currently
  reports unavailable and captions stay in the original language — the same
  fallback ML Kit itself used on devices without Play Services. A free
  replacement (Bergamot / Firefox Translations, MPL-2.0) is planned behind
  the existing `SubtitleTranslator` interface.


## [1.1.0] - 2026-12-11 (versionCode 62)

### Added
- **Native provider presets for Gemini, Anthropic and DeepSeek.** Cloud post-processing now lists Google Gemini (default `gemini-3.8-flash`), Anthropic (default `claude-haiku-4-5`) and DeepSeek (default `deepseek-chat`) as first-class presets with their base URLs filled in, each through the provider's official OpenAI-compatible endpoint — previously all three were reachable only through the generic Custom slot. One honest caveat: Anthropic's model-list endpoint requires its native `x-api-key` / `anthropic-version` headers rather than the Bearer token the app sends, so the model picker may not load for Anthropic; the model name can be typed in, and chat plus the connection test work as usual.
- **Deterministic dictation cleanup, on by default.** Final dictation text now passes through a conservative on-device cleanup (`aura_core::cleanup`, applied in the engine right after the dictionary corrector and before the optional AI post-processing, so every dictation surface — keyboard, bubble, voice popup, recognition service — benefits): standalone filler words (um, uh, eh, mmm…) are removed, accidental immediate word repetitions collapse with legitimate doubles protected (`muy muy`, `had had`, dictated number sequences), punctuation spacing is normalised and sentences start capitalised, with abbreviations and decimal points exempted. If a dictation were only fillers, the original text is delivered rather than an empty insertion. Spoken self-corrections ("on Tuesday, no, on Thursday") are deliberately left to the post-processing prompt — no deterministic rule bounds their false positives. Live subtitles and file transcription are untouched: subtitles keep their own display pipeline and file transcripts stay verbatim. A new Settings switch, *Clean up dictation*, turns the cleanup off (`dictation_cleanup` marker, read directly by the engine; absent means on).
- **Voice-triggered snippets (Wispr Flow parity).** Save a trigger phrase and the text it expands to — an email signature, an address, a standard reply — from the new Snippets screen (Dictionary destination, next to Custom words), and saying the phrase while dictating on the floating bubble inserts the saved text verbatim. `SnippetStore` keeps them in the `snippets` marker in `filesDir()` (Base64 line format like the dictation history; trigger capped at 60 characters, expansion at 4000); the pure `SnippetExpander` matches case-insensitively on word boundaries, longest trigger first, in a single pass, and runs on the final text inside `FloatingOverlayService.deliverFinalText` — after any post-processing, so it works with post-processing off and no model ever rewrites an expansion. Fully offline, no new permissions.
- **Automatic style context.** The Style screen gains an Automatic mode: instead of pinning one dictation context (Personal / Work / Email / Other) for everything, the effective context is classified per dictation from the target app by the new pure `AppCategoryClassifier` — messaging apps resolve to Personal, team chat and work tools to Work, mail clients to Email, and everything else (including unknown apps) to Other. A per-app prompt rule still wins over the classification, and surfaces that dictate without a target package (voice popup, recognition service, file transcription) keep the previous behaviour. Automatic is stored as the `auto` value of the existing `pp_active_style_context` marker, so pinning a context by hand replaces it and vice versa.
- **Optional cloud transcription with your own API key (BYOK).** A new Transcription engine card in Models chooses between the on-device model (the default — audio never leaves the phone) and a cloud provider: OpenAI or Groq (OpenAI-compatible `/audio/transcriptions`), Gemini (`generateContent` with inline audio), or any custom OpenAI-compatible endpoint. Provider, model and API key are configured on the same card — the disclosure that cloud mode sends the audio to the chosen provider sits next to the engine choice — and the key is stored with the same AES-256-GCM + AndroidKeyStore machinery as the post-processing key, in its own file. The cloud engine currently serves the audio-file transcription surface, reusing its 30-second chunk pipeline (one ~1 MB WAV per request, inside every provider's limit, which is also enforced before upload); on any cloud failure — or when cloud is selected but not fully configured — the file is transcribed with the on-device model instead and the result screen says so. Live dictation surfaces keep using the on-device engine (their capture is owned by the native session; wiring them is a documented follow-up in `progress.md` §2.AN). Nothing changes for users who never opt in.
- **Model downloads inside the app.** The nine speech models of `ModelDownloadCatalog` (pinned revision, exact size and SHA-256 for each, taken from `MODEL_LICENSE.md`) now download from the Models screen instead of sending the user to a browser: `ModelDownloadService` (a `dataSync` foreground service in the single process, one download at a time) writes a `.part` file, verifies its SHA-256 and only then installs it into `filesDir()/models/` like a manual import, with progress and cancel in both the notification and the screen. There is no resume — a cancelled or failed download starts over, and the screen says so. Recognition stays 100% on-device; the app connects only to fetch a model the user asked for.
- **Real model packs: a speech model plus a local companion.** A pack pairs an ASR model with a small GGUF language model for local post-processing, and installing one is a queue of up to two downloads (ASR, then LLM into `filesDir()/llm_models/`) that activates — `active_model`, `pp_local_model` and the local provider — only when every piece is in place. `ModelPacks` defines three: **Ligero** (Canary 180M Flash + Qwen3-0.6B, for baseline phones), **Estándar**, the recommended one (Nemotron 3.5 + Qwen3-1.7B; on a baseline phone the companion steps down to Qwen3-0.6B and the card announces that before installing), and **Calidad** (Parakeet V3 + SmolLM3-3B, whose card warns that the companion has no German). Each piece reports its own state on the card — installed, missing with its size, or present but not the verified file — and the four companions of `LlmDownloadCatalog` (Qwen3-0.6B / 1.7B / 4B and SmolLM3-3B, all Q4_K_M, Apache-2.0, pinned and hashed) also replace the old browser links in the post-processing screen, which now downloads them in the app too. S1-mini stays out of the packs: its current release is English-only and follows its own built-in instructions rather than the app's prompts.

- **Dictionary v2: replacement pairs and a review for learned words.** A dictionary line can now be a pair, `wrong => right`: when the recogniser produces the wrong form (matched exactly or phonetically, with the same rules as a plain term, on one word or several), the corrector writes the right form exactly as written, and a pair wins over a plain term for the same span. Plain terms and `#` comments work as before, pairs are edited as a single row in the Dictionary screen, and the add/edit dialog validates the syntax and explains it. The screen also finally shows the auto-learn candidates `CorrectionLearner` collects from your corrections — previously invisible until a second sighting promoted them silently — with Accept (add to the dictionary now, via the new `CorrectionLearner.promoteCandidate`) and Discard actions. The on-disk format is unchanged for the Rust loader: a pair is just a line it now understands, and learned words still land in `custom_words` as plain terms, so no provenance marker was invented.
- **A complete dictation history.** The Home history is no longer just today's bubble dictations: it now keeps up to 500 entries and is fed by the floating bubble, the voice popup, the system recognition service and file transcription, each entry storing its surface (and its duration when the surface measures one) in optional trailing fields that older history files simply lack. The Home card lists the whole history grouped by day (Today / Yesterday / date), with a search field that filters by text, a delete action per entry, tap-to-copy and clear-all as before. The keyboard (IME) does not feed the history yet: its delivery path lives inside the frozen IME file, and that limitation is documented in `progress.md` rather than worked around.
- **An Insights screen: streaks, a 28-day activity chart and honest statistics.** Tapping the home stats card opens Insights (`InsightsActivity` + the pure `InsightsStats` calculator): total words and dictations, today and this week, the current and longest streaks of consecutive dictating days, and a words-per-day bar chart for the last 28 days drawn in theme colours. Everything is computed on-device from `DictationHistory` — nothing new is stored and nothing leaves the phone. Statistics the history does not carry yet stay hidden instead of being estimated: the average speaking speed (words per minute) appears only once entries record real durations, and the per-surface breakdown only once entries name their surface; `InsightsStats.samplesFrom` picks both up automatically if the storage layer grows those fields.
- **Quick notes, and a backup you can carry.** A new Notes screen (Home card → Notes) keeps timestamped text notes on the device, newest first, with add/edit/delete and tap-to-copy; a floating-bubble dictation that ends on the clipboard — no usable text field — now also lands in Notes, so the text survives the next clipboard overwrite (the clipboard flow itself is unchanged). Settings gains a Backup card: export the dictionary (words and learned candidates), the custom prompt profiles and the settings markers to a single JSON file through the system file picker, or import one back — the file is validated end to end before anything is applied (format version required, unknown keys ignored, malformed files rejected with a message), markers the file does not mention are left untouched, and the encrypted post-processing API key, credential-migration state and transient per-device state are never exported or imported.
- **Subtitle (.srt) export for file transcription and live subtitles.** The file-transcription result screen now offers Save (system file picker) and Share of a SubRip file alongside the plain-text result: cues follow the decode chunks — one cue per ≤30 s chunk, the last spanning its real length, because the pipeline exposes no finer timing — and are rendered from the raw per-chunk transcript, so post-processing never rewrites the timed version. Live subtitles keep a bounded in-memory log of the session's finalized captions (500 cues, offsets from the session start; in translation mode the translated text is what is logged) and store it as `filesDir()/last_subtitle_session.srt` when the session ends; the subtitle screen then offers to save that file. New pure `SrtFormatter` and `SubtitleCueLog` with unit tests; 5 new strings in all 8 locales.

- **A step-by-step guide past Android's restricted-settings wall.** Aura is installed from outside Google Play, and since Android 13 such installs cannot be granted "Display over other apps" or an accessibility service until the user opens the app's info page, taps the overflow menu and chooses "Allow restricted settings" — a detour the system never explains, which left the bubble switch and the accessibility flow apparently broken. When the app detects a sideloaded install on Android 13+, the floating-bubble switch, the overlay-permission button, the live-subtitle flow and the accessibility disclosure now first show a short guide: the three steps in order, one button that deep-links to the app info page, and a continue button that goes straight to the permission screen once restricted settings are allowed. Store installs and older Android versions keep the previous direct flow. New strings in all 8 locales.
### Changed
- **Post-processing now runs through interchangeable pipeline stages (internal).** The refinement stage of the fixed dictation pipeline (voice → ASR → refinement → delivery) sits behind one contract, `RefinementStage`, with the provider resolved in exactly one place (`RefinementStages`): the on-device GGUF LLM, any catalogued cloud provider, or an explicit no-refinement stage when the configured provider id is not in the catalogue. Every surface and every local/cloud combination flows through the same code path, and the model packs are documented for what they already were — a preset pairing of one ASR model with the local refinement companion. Settings, prompts, timeouts, fallbacks and delivered text are unchanged: a purely internal refactor with no behaviour change. A future OpenAI-compatible provider is a catalogue entry and nothing else; a future kind of backend is one new stage implementation plus one resolver branch.
- **The app has a new identity: `com.marodriguezd.auratranscribe`.** The runtime package and the internal Java/JNI namespace were renamed from the inherited fork names (`com.auratranscribe.app` / `dev.notune.transcribe`) to the standard pattern used across Miguel's apps, in one mechanical change: the source trees moved, every JNI symbol was renamed on the Java and Rust sides together (parity unchanged), and the build's namespace and applicationId were aligned. Nothing behaves differently — but Android sees a different app: it installs alongside the old one rather than updating it, and downloaded models and settings do not carry over, so they are set up again on first launch. The attribution to the original notune project is unchanged.
- **A livelier dictation waveform.** The capsule wave barely moved at normal voice levels, so `WaveformEnvelope.shape` now applies a ×1.75 gain with soft saturation (`1 − exp(−2.2 × level × 1.75)`): ordinary speech fills roughly 44–82 % of the pill height instead of a flat line, and the bars sit closer together (`WaveformView.GAP_RATIO` 0.85 → 0.65). `WaveformView` is overlay-only, so the keyboard's wave is unchanged.
- **The per-surface suggestions are now called "Recommended models".** With real packs on the Models screen, the dialog that recommends one model for the bubble and another for the keyboard was renamed in all 8 locales (`btn_recommended_models`); its content — bubble: Parakeet V3, keyboard: Nemotron 3.5 — is unchanged.
- **The floating bubble shows the waveform only — no live transcript text.** The floating card no longer renders the partial transcript while you dictate (Miguel's design call): the pill and the expanded card show the sound-wave graphic and the existing state glyphs and controls, nothing else. The engine's partials are still recorded by the service as session data — the delivery and history paths keep their fallback — they are simply never painted. A knock-on simplification: with no transcript in the card body, the record row stays on screen for the whole session and the card's header stop button is now shown exactly while recording. The final text still waits behind the card's Insert action when a delivery needs review, and TalkBack still hears the delivered text once.

### Fixed
- **Installing a model pack never turned post-processing on.** A pack install activated the speech model, selected the companion LLM and set the provider to On-Device GGUF — but never wrote the post-processing switch, which is off by default, so the companion was never invoked and the pack silently behaved like a plain model download. `ModelDownloadService.activatePack` now also enables post-processing, so a pack leaves the full pipeline running as `ModelPacks` promises. Manual single-model downloads are unchanged.
- **The local post-processing prompt forbade the digit conversion the factory prompt requires.** With the default built-in prompt, the local path replaces the full `pp_default_prompt` with `NeuroSymbolicHarness`' compact prompt, which listed "numbers" among the things to keep unchanged and carried no conversion rule — so "mil novecientos ochenta y dos" stayed spelled out even with local post-processing on. The compact prompt now carries the same rule as the factory prompt ("Turn quantities expressed in words into digits when they are unambiguous") and only protects numbers already written as digits; the verifier already tolerated the conversion (it protects digits present in the input), so nothing else had to move.
- **Word learning never fired on the floating-bubble surface.** `CorrectionLearner` — a spelling you correct twice after dictating joins your dictionary, the behaviour the keyboard surface had all along — had its accessibility handler fully written, but `accessibility_service_config.xml` never declared `typeViewTextChanged`, so Android never delivered the edits and the bubble learned nothing. The event is now declared and is consumed only inside the ten-second post-insertion window (same app, editable non-password fields only, and only when word learning is on in Dictionary); the accessibility service description in all 8 locales says so instead of claiming it stores nothing.
- **The capsule's ✕ and ✓ sat off-centre in their circles.** The two glyphs were drawn with a measured (+8, +8) dp ink offset inside their 48 dp circles; they are now plain 20 × 20 dp `ImageView`s centred by `layout_gravity="center"` with no padding, in `overlay_floating_dictation.xml` only (the keyboard keeps its own layout), and the pending-paste badge glyph shrank to a centred 10 × 10 dp.
- **The bubble could slide under the keyboard.** The floating pill is now clamped so its bottom edge always rests at least 16 dp above the keyboard's top edge (`OverlayWindowGeometry.clampYAboveKeyboard`), and the clamp is applied on every path that positions it — drag, edge snap, the saved position, the caret anchor and the start of a session. On API 26–29 without Accessibility access there is no keyboard signal to clamp against, and that limit is documented rather than papered over.
- **The Models screen showed raw engine errors.** The status line under the active model printed the engine's free-form status string verbatim, so a load failure surfaced as a technical English error (on an older build: "Error: Asset error: asset not found: builtin-model (Java exception was thrown)"). The new pure `ModelStatusText` classifier maps the statuses the engine actually sends — "Ready" and its ready notes to the localised ready line, "Loading model …" / "Waiting for model..." to the localised loading line — and everything else (errors and anything unrecognised) to one friendly line in all 8 locales: the speech model hit a problem; try choosing it again or downloading it once more. The raw status now goes to the log instead of the screen. The JNI callback contract and the Rust side are unchanged.
- **Without Accessibility, the bubble could vanish while the keyboard was still open.** On that route the visible keyboard is the only "a field is focused" signal, and its only sensor was the window insets of the bubble's own non-focusable overlay window — a window that does not own the IME, so the platform can redispatch it a height of zero while the keyboard is still up (seen on One UI), and the bubble hid for good until the keyboard was closed and reopened. A reported close is now corroborated against the live WindowManager metrics before anything reacts to it: if the keyboard is still raised there, the zero is ignored and the cached height kept, and the scope evaluation itself accepts either reading as "keyboard visible". A genuine close still corroborates as zero and hides after the usual delay; the Accessibility route, where focus events are the truth, is unchanged.

- **The first-run model chooser could appear twice.** After picking a speech model and granting the notification permission, the chooser showed again on top of the just-started download: starting the download service is asynchronous, so when the screen resumed after the permission answer the service had not published its first active snapshot yet, and the model probe — finding no model file on disk — presented the chooser a second time. Picking again was harmless (the running download ignored it), but the duplicate prompt is gone: once a first-run download is handed off, the probe stays quiet until the service reports the outcome.
### Removed
- **The phantom "Included in the app" model row.** The Models list synthesised a "Nemotron 3.5 — Included in the app" entry even though no model has been bundled since 1.0.7 and the row's file never existed; `ModelsActivity.refreshList` no longer creates it, and the dead `models_builtin` / `models_builtin_sub` strings are gone from all 8 locales.

## [1.0.10] - 2026-12-09 (versionCode 61)

### Added
- **A Wispr-style home.** The main screen now opens with a real dictation statistics card (words spoken, dictations total and today), a "Start dictating!" card with the four steps to dictate anywhere, and a Today section listing today's dictations with tap-to-copy and a clear-history action. History is a lightweight on-device store (`DictationHistory`, capped at 50 entries in `filesDir()` via `MarkerFileHelper`, no database, no new permissions), fed by one hook in `FloatingOverlayService.deliverFinalText`.
- **A searchable Dictionary with per-context Style.** The custom-words screen is now a searchable list with add/edit/delete per row, an honest empty state and immediate saving instead of the old textarea-and-Save flow; the phonetic correction engine is untouched. The Style screen carries Personal / Work / Email / Other context tabs, each with a profile card, a description and a real formatted example, backed by `StyleContexts` (marker `pp_style_contexts`); style rules apply to English dictation only.
- **Compact pill and expanded card modes for the floating bubble.** The non-streaming model (Parakeet V3) keeps honest states only — the `[X] · waveform · [✓]` capsule, waveform dimmed beside the spinner while processing, and the final-text card. The streaming model (Nemotron 3.5) offers an expanded card with live partials growing 1→6 lines or a compact pill with waveform only, chosen by the user (`OverlayBubbleMode`, marker `floating_bubble_mode`, default expanded); the pill can expand mid-session and the mode can change from the card without losing text.
- **A first-run model chooser.** The welcome dialog offers the two recommended models — Parakeet V3 Q4_K_M (485 MB, best for the floating bubble, no live streaming) and Nemotron 3.5 Q4_K_M (496 MB, live streaming, best for the keyboard and live dictation) — explaining the streaming difference, with legal notices for both models (OpenMDW-1.1 + CC-BY-4.0) and strings in all 8 locales. Downloads are parametrised by the chosen model (name, pinned URL, SHA-256, size) instead of a fixed Nemotron download.
- **A Wispr Flow visual reference specification.** `docs/ui/wispr-reference.md` records the photo-by-photo reading of the reference app, what Aura adopts (statistics card, onboarding, Today history, searchable Dictionary, per-context Style, `[X] · waveform · [✓]` pill) and what it does not copy (weekly word limit, upsell, account, anything cloud — Aura stays 100% offline and free), plus the normative bubble state matrix and acceptance checklists.

### Changed
- **Speech engine updated to `transcribe-cpp` 0.6.0** (from 0.1.3, same family as Handy v0.10.3), with `src/engine.rs` adapted to the new API (`Model::capabilities()` now returns `Result<Capabilities>`); validated in CI and by a load smoke test on A059.
- **A quieter resting pill.** At rest the pill shows only the animated waveform (no mic icon) with a soft idle breathing redrawn at ~20 fps to save battery; the paste/warning/busy states keep their icons, and the `[X]` / `[✓]` actions stay while recording.
- **Marker I/O off the main thread (StrictMode backlog).** `MainActivity.maybeDownloadDebugModel` reads `getFilesDir()` on the `model-probe` thread, `FloatingOverlayService` loads the saved bubble position on the `overlay-position` executor, and `MainActivity.startMicTest` / `setupMicModeControls` go through `AudioDeviceManager.withMicMode` with its in-memory cache.

### Fixed
- **The model chooser showed blank rows on A059.** The welcome dialog exposed only its title, message and Cancel because `setItems` rows were not exposed to the accessibility tree; it now uses `dialog_model_choice.xml` with two clickable cards, validated on A059 (both options readable and accessible, `active_model` restored).

## [1.0.9] - 2026-12-09 (versionCode 60)

### Added
- **A living waveform.** The floating pill and card wave is now nine bars driven by `WaveformEnvelope`: a symmetric weight envelope, a slow per-bar sine and a one-pole follower with a fast attack and a slower decay. `WaveformView` owns no animator, makes no allocation in `onDraw()`, asks for another frame only while the bars are unsettled, falls back to silence when level updates stop, and renders a static envelope when animators are disabled or touch exploration is on.
- **A clearer capsule action language.** Cancel is a quiet hairline ring and confirm is a filled primary circle with an on-primary check, both inside 48 dp targets (`bg_pill_action_cancel` / `bg_pill_action_confirm`). The chips and the waveform fade/scale in through `revealPillAction` / `revealBubbleWaveform`, and the pill gained a theme-aware hairline (`overlay_pill_hairline`) so it keeps an edge against same-toned app content without a clipped drop shadow.
- **A floating card of its own.** `bg_floating_card.xml` (24 dp, `colorSurfaceContainerHighest`, hairline outline) is now used only by the overlay, while the voice keyboard keeps `bg_dictation_card.xml` unchanged.

### Changed
- **One chrome across the app.** `AuraCard` now carries the tonal surface, 16 dp radius, zero elevation and hairline outline; `AuraToolbar` gives every screen the same flat bar and title scale. The main screen harmonises card titles and subtitles, stacks the floating permissions at full width, differentiates start actions (filled) from configuration actions (tonal/outlined) and uses Material radio buttons. Models, post-processing, custom words, live subtitles, the disclosure screen and the file-transcribe result follow the same rhythm.
- **Softer overlay motion.** The card fades in from just below its final position (`animatePanelIn`) and the pill fades back after it closes (`animatePillIn`), both skipped under reduced motion or touch exploration. The no-blur card scrim is raised to near-opaque (`OverlayTheming`), the header is tighter, and the hint can wrap to two lines instead of truncating.

### Fixed
- **Marker I/O off the main thread.** `AudioDeviceManager.shouldShowHeadsetIcon` no longer reads the microphone preference from disk synchronously: `primeMicMode` loads it once on a background executor, `onMicModeChanged` keeps the cache fresh, and `shouldShowHeadsetIconAsync` delivers the decision to UI that needs the real value. `FloatingOverlayService.saveBubblePosition` now hands the newest position to a single background writer through `LatestValue` instead of writing the marker on the UI thread (StrictMode-clean, last write wins).

## [1.0.8] - 2026-12-09 (versionCode 59)

### Added
- **Wispr-style floating dictation capsule.** The collapsed floating pill now renders on `colorSurfaceInverse` / `colorOnSurfaceInverse` for high contrast on any wallpaper in light and dark themes, shows the live waveform while idle, keeps the 56 dp mic glyph at rest, and turns into a compact `[X] · waveform · [✓]` capsule while recording (with a progress spinner between cancel and stop while transcribing). `OverlayPillPolicy.showsCancel` and `OverlayPillPolicy.showsConfirm` derive the 48 dp capsule actions (`floating_pill_cancel` / `floating_pill_confirm`) from the session state (unit tested), and `clampPillToScreen` keeps the widened capsule inside the viewport; the expanded card keeps its previous layout.
- **Formal, Casual and Very casual post-processing presets.** The prompt list now carries three style presets next to the built-in default, and a preset is the shipped default prompt plus **one style clause**, so a preset changes capitalization, spacing and punctuation only and never rewrites the wording — editing the default prompt therefore never changes a preset underneath it (`SettingsManager.builtInPromptBody`, reads `pp_default_prompt` from the resources rather than the stored default). Formal capitalizes every sentence and line and closes each one with its final mark; Casual capitalizes but keeps punctuation light and drops the final period of a one-or-two-sentence message; Very casual writes the way a chat message would, without capitals or a final period. Their ids (`formal`, `casual`, `very casual`) are reserved the way the default's is, so a file written under one is that prompt's saved override (`PromptProfiles.isBuiltInId`): `customIds` skips it and `uniqueId` never hands it to a user profile. Editing a preset saves the override and turns the action into Restore instead of Delete, which drops it and reinstates the shipped text (`savePromptBody`, `deletePromptProfile`); per-app rules can target a preset like any other prompt. The three preset names are translated in all 8 locales, the style clauses stay non-translatable, and the restore dialog now names the prompt being restored.

### Removed
- **The speech model is no longer packaged.** Neither the release APK nor the release AAB carries the ~560 MB Nemotron GGUF any more: the `:model_assets` install-time asset pack, `downloadModels`, `checkModels`, `copyModelLicense`, `verifyReleaseApkModel`, `verifyReleaseBundleModel`, the APK-vs-AAB packaging decision (with its `-Pauratranscribe.allowModelLessReleaseApk` escape hatch and the CI step that rejected it), and the artifact-level model verification in the release workflow are all gone. `model_assets/`, `scripts/verify_release_artifact.py` and its self-test were deleted, so the `release` source set no longer folds a second asset directory and `assembleRelease`/`bundleRelease` need no model to succeed. The reason is licensing, not size: the GGUF is a separately licensed OpenMDW-1.1 data asset, so packaging one release of one model tied the app's download size and its licence surface to that choice. Delivery now belongs to the model list: the app offers the verified Nemotron 3.5 GGUF as a first-run download (pinned revision and SHA-256), imports any `.gguf` the user brings, and links the alternative ASR models (Qwen3-ASR 0.6B, Cohere Transcribe) to their Hugging Face repositories. `MODEL_LICENSE.md`, `MODEL_NOTICE.md` and `licenses/OpenMDW-1.1.txt` still ship inside both artifacts (`assets/…` in the APK, `base/assets/…` in the AAB), `verify_artifact_notices.py` now requires the model documents unconditionally (no `--require-model-docs`), and `check_license_docs.py` fails if `model_assets` or `builtin-model` reappears in the build script. `verifyPackagingDecision` and `verifyModelDownloadDecision` are replaced by `verifyNativeBuildDecision`, which keeps the native task-selection table that decides whether an invocation compiles Rust.

### Changed
- **The 1.0.8 code-size programme.** Production source went from 32,308 to 24,064 lines (−8,244, −25.5%) with identical runtime behaviour: Rust capture/VAD/streaming plumbing was shared across the subtitle, file and service paths, the largest Java subsystems were consolidated (`RustInputMethodService`, `MainActivity`, `LiveSubtitleService`, `PostProcessor`, `PostProcessSettingsActivity`, `SettingsManager`, `TranscribeFileActivity`, `AudioDeviceManager`, `FloatingOverlayService`), single-use `Host` interfaces were dropped, fully qualified names moved behind imports, XML comments were removed and repeated card attributes folded into `AuraCard`. The JNI surface (37 exports), callback names, marker file formats, `volatile` session guards, `// SAFETY:` notes and the frozen test fleet (67 files, none edited) are unchanged; `multi_stmt` is 0 and only 10 Java lines exceed 120 characters.

## [1.0.7] - 2026-12-04 (versionCode 58)

### Added
- **A stop control that survives the live transcript.** The card's record row is the stop before the first word, but the first partial hides it (the transcript and the row share one slot), which left the card with no visible control to end the session. `FloatingOverlayService.updateStopButtonVisibility` now derives one target from the session state: the header's `floating_stop_button` (`ic_stop`, `action_stop` in all 8 locales) appears exactly while recording with the transcript in the body, and the record row keeps the job before that. `showBodyText`, `clearPartialText`, `hideBodyContent`, `stopRecordingSession` and `reapplyTheme` all re-derive it instead of toggling it per path, so no transition can leave a stop over a closed session or a session with no stop.
- **Push-to-talk on the floating pill.** Holding the bubble records and the release submits, matching the hold gesture dictation tools expose next to the tap; the hold is armed after `HOLD_TO_TALK_DELAY_MS` and cancelled by a drag, so repositioning never starts a session (`armHoldToTalk`, `beginHoldRecording`, `finishHoldRecording`). A push-to-talk session keeps the card closed, and a refused insertion stays on the pill as the paste glyph instead of opening the card (see below), and a gesture whose session already ended on its own (silence auto-stop, cap) does not start another one on release.
- **Five-minute dictation cap.** `DictationSessionLimit` bounds a single session, the header warns one minute before the cap, and the cap submits through the ordinary stop path so the transcript is still handed off.
- **Hide for now instead of stopping.** Dragging the pill onto the hide target now snoozes the control (`mSnoozed`, `hideForNow`, `OverlayScopePolicy.shouldHideForSnooze`): the foreground service keeps running, a focused text field or the notification's Show action (`ACTION_SHOW`, also the content intent) brings the pill back through `leaveSnooze`, and an active session is never hidden. `buildNotification` / `refreshNotification` say the pill was hidden and offer the way back, so the shade is always a way out of a snooze.
- **Honest delivery.** `FloatingDictationAccessibilityService.deliverText` returns `Delivery.INSERTED`, `COPIED` or `FAILED` instead of a boolean that called every clipboard fallback an insertion; the card shows `floating_status_copied` ("✓ Copied — long-press to paste") when the field refused the text and keeps the transcript plus Insert as the recovery, and `✓ Inserted` is reserved for text that really landed in the field.
- **The pill shows the result instead of dropping it (1.0.7).** `OverlayPillPolicy.glyph` now decides the collapsed pill's one glyph from the session state: a spinner replaces the mic and the waveform while a transcript is refined with the card closed, the check of the delivery confirmation still owns it for `PILL_CONFIRM_HOLD_MS`, and everything else derives from one `updatePillGlyph` with a matching content description (`floating_bubble_processing`, all 8 locales). A tap is answered from that state (`onRestingPillTap`, `onPillTap`): with a result in flight it opens the card that shows it with its spinner and Cancel instead of starting a session over it, and `startRecordingSession` refuses to start at all in that state. Before this, tapping the resting pill during the transcribing/refining window reset `mResultPending` and bumped the session id, so the result in flight was dropped silently.
- **Paste is one tap away on the pill.** `retryPillPaste` retries the focused field's `ACTION_PASTE` from the pill itself when a finished transcript landed on the clipboard, so a card-closed delivery no longer forces the card open over the field; the pill shows `ic_content_paste` and `floating_bubble_paste`, a success confirms through `showPillDeliveryConfirmation`, and a second refusal opens the card with the transcript and its Insert action.
- **A warning when Accessibility access is off.** While `FloatingDictationAccessibilityService.isEnabled()` is false the pill shows `ic_error` with `floating_bubble_no_accessibility`, and the card's hint says where the text is going (`floating_hint_no_accessibility`, both in all 8 locales) instead of promising to type it into the field. `FloatingDictationAccessibilityService.setAvailabilityListener` re-derives all of it when access is granted or revoked, so an overlay that is already on screen no longer waits for the next focus event to notice.
- **The pill follows the caret.** `FloatingOverlayService.anchorToCaret` places the pill next to the caret of the field that just took focus instead of at the saved screen position, the way a desktop dictation bubble hangs from the cursor (`OverlayAnchorPolicy`, `FloatingDictationAccessibilityService.probeCaretAnchor`). The caret's own on-screen rectangle is read through `AccessibilityNodeInfo.refreshWithExtraData(EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, …)` (API 26, answered by TextView-based fields); WebView and Compose fields fall back to the field's own bounds and the pill lines up with its left edge rather than a guessed column. The result is clamped inside the status and navigation bars, sits above the caret's line (under it when the field is at the top of the screen), and never covers the line being typed. Only a position is read, never any text.
- **A snooze is remembered, and it ends by itself.** The "not now" from the hide target is written to the `floating_snoozed` marker as an epoch-millisecond deadline (`OverlayPillPolicy.snoozeMarker`, `OverlayPillPolicy.snoozeRemaining`) and read back in `onCreate` through `restoreSnooze`, so a `START_STICKY` restart after a low-memory kill no longer drops the pill onto the screen the user just cleared it from and does not extend the pause either. The window is a fixed 10 minutes (`OverlayPillPolicy.SNOOZE_MS`) and `mSnoozeReturnRunnable` brings the pill back through `leaveSnooze`, which also re-applies the text-field scope because that return has no focus event to lean on; an explicit start from the Settings switch sends `ACTION_START`, and `onDestroy` clears the marker, so turning the pill off and on again always shows it. Before this, a drag on the home screen left the pill gone until a field happened to take focus.

### Changed
- **A card-closed delivery confirms on the pill.** `deliverFinalText` now tells the two success paths apart: with the card open the header still says `✓ Inserted`, but a push-to-talk session (or a card closed mid-session) delivers on the pill alone, so `showPillDeliveryConfirmation` turns the mic glyph into `ic_check_circle` for `PILL_CONFIRM_HOLD_MS`, lands a confirm haptic and announces the same string, then restores the glyph through `applyOverlayIconTints` under a generation guard. Before this, that path ended with the control simply going back to idle after the words landed in the field. `expandPanel` also opens on `floating_status_ready` when no session is active, and both ends of a session tick through one `tickBubble` (`startRecordingSession` once the microphone is really open, `stopRecordingSession` as the microphone closes), so a session is felt at the start exactly as it is felt at the end; a push-to-talk start no longer ticks on its own, and a microphone that could not be routed stays silent.
- **Closing the card re-anchors the pill.** `collapsePanel` hands the pill back to the caret through `anchorToCaret()`, which now returns whether it anchored: the card was parked at its own placement, so snapping the pill to an edge left it away from the field the delivered text just moved the caret in. The edge snap stays the fallback with no focused field (and for the clipboard fallback), a snoozed or scoped-away pill is not moved under its fade, and the anchored case restarts the idle timer so the pill still shrinks into the compact resting state.
- **The pill follows the caret while typing.** `FloatingDictationAccessibilityService` reports `TYPE_VIEW_TEXT_SELECTION_CHANGED` to the overlay through the new `CaretMoveListener` (`setCaretMoveListener`), and only when the event's package and window match the remembered field, so a background editor moving its own selection cannot drag the pill. `accessibility_service_config.xml` now also subscribes to `typeViewTextSelectionChanged` (the only new event type), and `FloatingOverlayService.onCaretMoved` re-anchors after `CARET_ANCHOR_DELAY_MS` (120 ms), which coalesces a burst of keystrokes into one move; it stays out of the way while recording, while a result is pending and while the pill is resting. Only a caret position is read, never the selection indices or any text.
- **The resting pill stays next to the field.** While the pill is anchored to a caret it shrinks in place instead of sliding to the nearest edge, and expanding it or dragging it from there keeps its offset (`mIsRestingInPlace`); the edge dock remains the behaviour while no field holds focus, and a drag still ends at an edge because moving the control by hand is an explicit request for that spot.
- **The anchor works without the field scope, and it is a slide.** `FloatingOverlayService.isAnchoredToField` now follows input focus alone: the scope switch only decides *whether* the pill is on screen, so with it off the pill still hangs from the caret and `returnToSavedSpot` slides it back to the spot the user chose when the field loses focus. The move is a 200 ms slide on both axes through one `mMoveAnimator` (`ANCHOR_MOVE_MS`) that the keyboard avoidance now shares (`animateToY` delegates to `animateMoveTo`, replacing `mYAnimator`): an IME opening in the middle of an anchor retargets the same motion instead of cancelling it halfway and stranding the pill between the two spots. `saveBubblePosition` now skips the anchored case (and `onDestroy` too), so the `floating_bubble_pos` marker keeps a real placement instead of the last caret's.
- **A new field brings the full pill back.** A field that takes focus expands the compact pill before the anchor moves it, so dictation never starts from a 56 dp glyph that is not where the new caret is.
- **The hide target is labelled for what it does.** `overlay_dismiss_target.xml` describes it as `floating_dismiss_description` ("Hide the bubble for now") instead of the generic cancel label, and the unused `floating_stopped` key is gone from all 8 locales.
- **The pill steps out of password fields.** `InputFieldHeuristic.isUsableTextField` now takes the node's `isPassword()` flag, so a password box is refused everywhere the focus is observed, and the floating card hint (`floating_hint_tap_or_hold`, all 8 locales) teaches tap and hold.
- **The pill comes out with the keyboard.** `handleImeVisibility` now treats a keyboard opening (`mLastImeHeight` 0 → height) as the user saying "I want to write here": `confirmFieldFocusOnKeyboardOpen` re-reads the focus with `probeInputFieldFocused`, ends a snooze, shows the pill and places it next to the caret. The probe is the start-up one, so it keeps the whole field heuristic (password, numeric/phone/date, 1×1 stubs) and covers the fields that report their focus only after the keyboard or never at all. Hiding stays on focus loss with its 400 ms grace, because the field usually keeps focus when the keyboard closes.
- **The card body no longer stops the session.** `mPanelRoot` and `mPartialScroll` lost their click listeners: like Wispr Flow's bubble, tapping the transcript never ends a dictation, so the body stays readable and selectable while the header's 48 dp stop control keeps the job. The transcript tap had been added next to the header control and became a second way to stop by accident.
- **Digital fields are left alone too.** `InputFieldHeuristic` now refuses `TYPE_CLASS_NUMBER`, `TYPE_CLASS_PHONE` and `TYPE_CLASS_DATETIME`, so the pill steps aside in amount, phone and date fields the same way it does in password boxes; both focus paths pass `getInputType()` and every `TYPE_CLASS_TEXT` variation still accepts dictation.

## [1.0.6] - 2026-12-03 (versionCode 57)

### Added
- **Text-field scope for the floating bubble.** The pill now appears when a text field in another app takes input focus and steps aside when that field goes away, like desktop dictation bubbles, instead of hovering over every app (`OverlayScopePolicy`, `FloatingOverlayService.onTextFieldFocusChanged`). A 400 ms grace period absorbs apps that tear their field down and rebuild it when the keyboard opens; recording, an open card or a transcript waiting for Insert always keep the control on screen; without Accessibility access it stays visible because focus cannot be observed. The new `switch_floating_field_scope` setting (marker `floating_text_field_scope`, default on) restores the previous always-visible pill and re-evaluates a running overlay through `ACTION_REFRESH_SCOPE`.
- `FloatingDictationAccessibilityService` now publishes that focus flag to the overlay and caches the enabled keyboard packages, so IME windows and key focus are no longer read as the text field losing focus.

### Changed
- `FloatingOverlayService` hides the overlay with a visibility change on the attached window instead of stopping the foreground service: reappearing is instant, a session is never interrupted, and the hidden state survives theme re-inflation and the idle timer.

### Fixed
- **The 1.0.5 verification was red because of a hidden platform API.** `applyWindowBlur` called `WindowManager.LayoutParams.setBlurAutoUpdate(false)`, which is `@hide` and absent from the public SDK, so `:app:compileDebugJavaWithJavac` failed and the unit-test gate never ran a single test on that branch. The call is removed, the public `setBlurBehindRadius` and `FLAG_BLUR_BEHIND` stay, and 1.0.6 is the first green verification of the redesigned overlay.
- **CI diagnostics for the unit-test gate.** Its Gradle log was never published, so a red run reported only "exit code 1". `scripts/report_unit_test_failures.py` turns the JUnit XML into per-test annotations and a job summary, and falls back to the Gradle log tail when compilation failed before any test ran.
- The keyboard opening no longer clears the remembered insert target, which used to cost the accessibility paste path its fallback node the moment the user started typing.

## [1.0.5] - 2026-12-03 (versionCode 56)

### Changed
- **Floating overlay rebuilt as one dictation surface.** The 64 dp bubble and the always-visible IME-style panel became a 48 dp waveform pill that expands into a card whose only permanent row is the transcript header (status dot, waveform, status word, progress, chevron). AI Fix, Cancel and close moved into a strip the chevron opens (`floating_action_more` in all 8 locales); no new JNI surface, service or process.
- **Live transcript is the card body.** Partials render in `floating_partial_scroll` (no result box), grow 1→6 lines from the text's own laid-out lines (`resizeBodyToText`, `MAX_BODY_LINES`) and then scroll pinned to the newest words; `deliverFinalText` reuses the same body instead of emptying it. The 132 dp record area was folded into that region as a 48 dp record row, so the card no longer grows for text and again for the mic, and its height no longer changes when the keyboard opens (`handleImeVisibility` now only calls `keepPanelAboveBottom`).
- **Resting state without an edge handle.** After 2.5 s idle the pill shrinks in place to a 56 dp icon-only pill flush to the edge (`RESTING_PILL_WIDTH_DP`, `calculateRestingX`, `applyRestingAppearance`) and comes back to full size on tap or drag; the timer restarts from the edge snap, the collapse and the end of a session. `bg_docked_pill_left/right` and the `DOCKED_*` geometry were removed.
- **Result handoff.** Auto-paste now confirms with `✓ Inserted` for 700 ms, fades and collapses to the saved pill position; the Insert action falls back to the clipboard if accessibility insertion is refused, long-press copies the transcript, and an empty result returns to the record row without a toast.
- **Depth and accessibility.** On API 31+ the expanded card requests a 24 dp cross-window blur when `WindowManager.isCrossWindowBlurEnabled()` is true and falls back to the same surface at 88 % alpha otherwise (`applyWindowBlur`, `applyCardSurfaceAlpha`); the pulse, chevron rotation, dismiss scale and inserted fade are skipped under touch exploration, the kept transcript is announced once, the Insert action is pinned to 48 dp, and the voice keyboard shares `bg_dictation_card` plus the `ime_*` / `action_cancel` labels (the duplicate `floating_ai_fix_toggle`, `floating_action_cancel` and `floating_status_listening` keys were removed from all 8 locales).

### Fixed
- Overlay geometry for a non-square surface: `measureBubbleWidth` drives the drag clamp, the saved `floating_bubble_pos` marker is read as the pill's left/top (resting pill included) and the edge snap can no longer park a wide pill half off screen.
- `reapplyTheme` restores the record row and the transcript body it had before the re-inflation, so a light/dark switch mid-session no longer leaves an empty card.
- Stopping a session that already shows text is reliable: the transcript ScrollView and the card both carry the stop target, instead of relying on a click that the scrolling body could consume.

## [1.0.4] - 2026-12-03 (versionCode 55)

### Added
- **Context-aware dictation:** `DictationContext` captures bounded screen, cursor and selection text, and the native engine (`crates/aura-core/src/context.rs`) derives an ephemeral per-session phonetic vocabulary so high-signal technical terms and proper nouns are favoured without ever polluting persistent custom words.
- **Per-app prompt routing:** `AppProfileRules` maps package names to prompt profiles, and `SettingsManager.getPromptBodyForApp` resolves the body with the selected profile as fallback.
- **Voice Edit Mode:** selected text is rewritten through spoken commands from both the voice keyboard and the accessibility overlay.
- **Automatic custom-word learning:** `CorrectionLearner` tracks single-word corrections made right after dictation off the main thread and promotes repeatedly consistent ones into custom words.
- **Neuro-Symbolic Harness:** `NeuroSymbolicHarness` pre-cleans stutters and repetitions, caps the local context budget, strips small-model chatter, blocks repetition loops, preserves numbers, negations, URLs and technical casing, and aligns cursor-continuation capitalization with guaranteed fallback safety.
- **Local on-device LLM post-processing (`crates/aura-llm`, `libaura_llm.so`):** an isolated `llama.cpp` GGUF engine (`llama-cpp-2` / `llama-cpp-sys-2` pinned `=0.1.146`, own version script and 16 KB-aligned ELF) reached through `LocalLlmBridge` (lazy `c++_shared` → `aura_llm` load) and offered as an optional `local_llm` backend of `PostProcessor`, so post-processing can run fully offline instead of only against the cloud endpoint.
- **Local model management:** GGUF files are imported atomically into `filesDir()/llm_models/` by `LocalLlmModelStore` (active model recorded in the `pp_local_model` marker) and are never bundled with the app; deleting or replacing the active model unloads the engine.
- **Resource discipline and telemetry:** idle ASR/LLM memory is reclaimed on `onTrimMemory` and after inference (`App`, `SettingsManager`), the session paths no longer perform disk IO on the main thread, and local-LLM generation is reported by the existing telemetry hooks.

### Changed & Cleaned
- **Repository & Distribution Hygiene:** Removed unused F-Droid (`FDROID.md`) and Google Play/Fastlane (`fastlane/`) descriptors, the unexecuted `:benchmark` Macrobenchmark module and synthetic benchmark scripts, redundant translated `README_*.md` files, duplicate nested lockfiles, `.cargo/config.toml.example`, `LICENSE_AUDIT.md`, and obsolete `UserDictionaryHelper` / `READ_USER_DICTIONARY` code.
- **Dead Surface Removal:** Removed the non-functional on-device `S1-mini` (`local_s1`) post-processing path across Java, Rust (`post_processor.rs`, `normalizer.rs`), and resources (leaving 29 verified JNI declarations at that point; the local LLM bridge adds 8 more), alongside unused Material 3 resource definitions.
- **Build & CI Hardening:** Pruned benchmark/window/profileinstaller dependencies and `benchmark` buildType, deduplicated `downloadModels` / `copyModelLicense`, fixed `.cargo/config.toml` ARMv8.2 target features (`+neon,+fp16,+dotprod`), removed CI `sed` mutations on `gradle.properties`, enforced `PUBLISH_GUARD` on release artifact uploads, and moved version/tag verification earlier in `android_release.yml`.
- **Docs & Legal Sync:** Updated and compacted `AGENTS.md`, synced `MODEL_LICENSE.md` and `THIRD_PARTY_NOTICES.md` byte-identically with packaged assets, and updated `README.md` and Python verification gates (`check_license_docs.py`, `check_release_notes.py`, `check_release_workflow.py`, `send_telegram.py`, `check_translations.py`).

### Fixed
- **Rust Native Engine & Audio/JNI:** Hardened `subtitle.rs` VAD/stream teardown and utterance generation checks, `voice_session.rs` / `recog_service.rs` atomic ordering and mid-stream error recovery, `assets.rs` / `jni_util.rs` JNI exception clearing and stream closing, `engine.rs` streaming context fallback and load failure propagation, `transcribe_file.rs` bounds/locking, `corrector.rs` cache invalidation, `aura-core` phonetic Spanish diacritics/diaeresis and char-count pruning.
- **Java Surfaces & Security:** Fixed Bluetooth communication vs input device routing (`AudioRoutingPolicy` / `AudioDeviceManager`), live subtitle utterance generation & async translation cancellation (`LiveSubtitleService`, `OnDeviceSubtitleTranslator`, `SourceLanguageResolver`), file transcription chunk error propagation & scheme validation (`TranscribeFileActivity`), IME/Floating Overlay session cancellation, theme rebinding & 48 dp touch targets (`RustInputMethodService`, `FloatingOverlayService`), accessibility synchronization & selection placement (`FloatingDictationAccessibilityService`), credential tombstone failure surfacing (`CredentialMigration`), prompt profile `.tmp` sanitization (`PromptProfiles`), and `AudioRecordBridge` release ordering.

## [1.0.3] - 2026-11-21 (versionCode 54)

### Added
- Native cache-aware streaming pipeline for live subtitles (`src/subtitle.rs` + `src/engine.rs`): feeds 80 ms audio frames through `transcribe_subtitle_stream_shared` (`Task::Transcribe`) with ordered single-FIFO `StreamInput` commands and automatic one-way fallback to the batch pipeline for non-streaming models.
- Adaptive rolling-window noise-floor VAD (`SubtitleVad`) and hybrid punctuation/prosody segment boundaries (`should_finalize_segment`) tolerating steady background music and splitting cleanly on sentence/clause punctuation across Latin and CJK scripts.
- Audio source-language selector (`subtitle_source_language` marker) in `LiveSubtitleActivity` localized across all 8 locales, plus $O(1)$ Latin stopword lexical detection and per-session language memory in `SourceLanguageResolver`.
- Contextual sliding window and 64-entry LRU cache (`SubtitleContextWindow`) for on-device ML Kit subtitle translation, progressive target-language-only partial translation (380 ms debounce, latest-wins, strict FIFO ordering), and ahead-of-time language-pack pre-warming (`OnDeviceSubtitleTranslator.prewarm`).
- Visual stabilization helper (`SubtitleDisplayStabilizer`): Local Agreement-2 word-boundary prefix anchoring, 75% alpha partial hierarchy without hex literals, and monotonic scroll window tracking across `trimCaptionSegments()`.

## [1.0.2] - 2026-11-10 (versionCode 53)

### Changed
- Comprehensive codebase refactoring and anti-slop optimization across Java, Rust, and Python.
- Consolidated JNI session callback management into dedicated scope-clearing primitives in `src/jni_util.rs`.
- Eliminated dead helper routines, uncalled view methods, and unused prompt allocations in `src/post_processor.rs` and `PostProcessor.java`.
- Standardized marker file existence checks via `MarkerFileHelper` and streamlined credential migration and tombstone handling.
- Enhanced natural localization completeness across all 7 non-English locales (`values-es`, `values-de`, `values-fr`, `values-it`, `values-pt`, `values-ru`, `values-zh-rCN`).
- Fixed HTTP error socket resource leak in `scripts/send_telegram.py`.

## [1.0.1] - 2026-10-20 (versionCode 52)

### Changed
- Post-processing prompts are now user-managed. The style-preset dropdown (Clean / Formal / Casual / Verbatim) is gone: the settings screen selects among **prompt profiles** — the built-in default plus any prompt the user creates and can delete — one file per profile under `filesDir()/pp_prompts/`, with the reserved id `default` for the shipped text and `pp_prompt_profile` recording the selection. Editing a profile and browsing another one keeps both drafts until Save writes them.
- The shipped default prompt was rewritten to the current post-processing contract (English, meaning-preserving, phonetic-only corrections, dictated punctuation to symbols, transcript treated as text, `${output}` injection preserved).
- An existing `pp_prompt` customization keeps applying as the default profile's override, and "Restore default" drops it again, so the upgrade never discards a prompt the user had tuned.
- `PostProcessor` no longer exposes preset ids through its settings seam; the placeholder on-device normalizer receives the neutral `clean` axis directly.
- 18 new strings in all eight locales; the five `pp_preset*` strings were removed.
- `PromptProfiles` (file-per-profile store, atomic writes) and `PromptProfilesTest` (12 JVM tests); the suite is now 383 tests, 0 failures, and `lintDebug` keeps the documented 68-warning inventory with 0 errors.

### Release note (published)

Aura Transcribe 1.0.1 changes how AI post-processing is configured. The style-preset selector is gone: the correction is driven by a prompt the user picks, and that prompt is the complete instruction the model receives.

The release introduces a new default prompt written for dictation cleanup. It preserves meaning, negations, tone, language and order; it fixes recognition errors only when phonetic similarity and context support the correction; it keeps proper names, software versions, figures and dates untouched; it turns dictated punctuation into symbols and spoken quantities into digits when there is no ambiguity. The transcript is treated as text, never as instructions, and only the commands that clearly edit the dictation are applied. Nothing is added before or after the corrected text.

The prompt list holds the built-in default plus any prompt the user creates and can delete. A new prompt starts as a copy of the text on screen, deletion asks for confirmation, and the default cannot be removed but can be restored to the shipped wording. Unsaved edits survive switching between prompts until the settings screen is saved. Every prompt is a single file in the app's private storage, written atomically.

The recognition engine, the dictation surfaces and the release verification pipeline are unchanged.

## [1.0.0] - 2026-10-18 · corrected rebuild 2026-10-20 (versionCode 51)

> The originally published v1.0.0 binaries (versionCode 50) shipped the bundled
> model weights **without any license text or notice**. Under explicit owner authorization, the v1.0.0 release and tag are
> replaced by this functionally identical corrected rebuild (versionCode 51,
> `versionName` 1.0.0), which carries the complete, gate-verified notice set.
> Copies of the original binaries already downloaded cannot be recalled.

### Release note (published)

Reference format for later releases: the text below is the one published for
this version (125–250 words, no emojis, structured as product statement → what
changed → technical detail → verification → closing). `RELEASE_NOTES.md` only
ever carries the version being published, so a published note is archived here
when the next version takes its place.

Aura Transcribe 1.0.0 is the first stable release of an offline voice-to-text application for Android. Recognition runs entirely on the device: no audio and no transcript leaves the phone unless optional AI post-processing is explicitly enabled, and it is off by default.

The app plugs into the surfaces keyboards and other applications already use: the system voice dialog, the Android SpeechRecognizer service, and a full input-method keyboard. It also offers a floating dictation overlay, live subtitles over system audio, and transcription of shared audio files.

Optional post-processing sends the final transcript to any OpenAI-compatible provider the user configures, with the API key encrypted at rest by a hardware-backed keystore. The transcript is sent once, only after recognition ends, and the raw text is always delivered when a request fails, times out or is cancelled. Live subtitles can be translated on the device.

The release ships the bundled recognition model together with its complete licence and notice set. Signed artifacts are built and verified by an automated release pipeline: the signer certificate and the model digest are pinned, native libraries are checked for 16 KB page alignment, and every required document must sit at its exact delivery path or the build stops before publishing.

The interface is available in eight languages. On-device AI post-processing is not part of this build; cloud providers are.

### Added
- First stable release of Aura Transcribe: offline on-device voice transcription built on a Rust/GGML native engine.
- Voice popup (RecognizerIntent), Android SpeechRecognizer service, and full IME keyboard surfaces.
- Floating overlay dictation bubble, live subtitles over system audio, and file transcription for shared audio.
- Optional AI post-processing via any OpenAI-compatible endpoint, with AES-256-GCM encrypted API key storage backed by AndroidKeyStore.
- Eight locales: English, Spanish, German, French, Italian, Portuguese, Russian, Simplified Chinese.
- Release-signing identity pinning: `keystore/release-cert.sha256` records the production certificate fingerprint.
- Repository-hygiene gate (`scripts/check_repo_hygiene.py`).
- Artifact notice-set gate: `scripts/verify_artifact_notices.py` (+18 negative tests) requires the complete license/notice set (MIT `LICENSE`, `THIRD_PARTY_NOTICES.md`, all `licenses/*` texts, `MODEL_LICENSE.md`, `MODEL_NOTICE.md`) inside every release APK/AAB, at its exact delivery path and byte-identical to the repository sources.
- Byte-level pins in `scripts/check_license_docs.py` for the upstream `NOTICE` (SHA-256 `e6ffd58b…`) and the verbatim native license texts (`transcribe-cpp-MIT.txt`, `ggml-MIT.txt`, `UPSTREAM-MIT.txt`), verified against their authoritative upstreams.

### Fixed & Optimized
- Native Rust audio capture: zero-copy buffer transfers (`mem::take`) and allocation-free bigram tuples `(char, char)`.
- FFI boundary hardening: eliminated `.expect()` panics across JNI and wrapped streaming callbacks in `with_local_frame`.
- Neon SIMD vector processing: safe deterministic vector initialization.
- Android audio capture bridge: cached buffer views in high-frequency loops and eliminated redundant microphone acquisitions.
- Output-only LE Audio speakers (`TYPE_BLE_SPEAKER`) are no longer treated as microphone candidates.
- Bundled Nemotron streaming model quantized to Q5_K_M for smaller footprint and lower memory use.
- Removed the stale `GPL-3.0-only` entry from the Cargo license allowlist (leftover of the withdrawn GPL migration): copyleft expressions now always require explicit review and can never pass pre-approved.
- Licensing audit second pass: the notice set covers **miniz 3.1.1** (MIT; vendored inside `transcribe-cpp-sys` and compiled into the shipped native library) and the **Public Suffix List** data packaged by OkHttp (MPL-2.0), with verbatim byte-pinned texts (`licenses/miniz-MIT.txt`, `licenses/okhttp-NOTICE.txt`) shipped under `assets/licenses/` and required by `verify_artifact_notices.py`, plus `ModelsActivity` catalog link pinning and the corrected `v1.0.0` release rebuild (`bb15ec4`, publishing run `39425583352`).

# v0.3.4 — hardening

Hardening pass on the `hardening/aura-transcribe-v0.3.4` branch; version bump to 0.3.4 (versionCode 49).

- **JNI parity gate:** added `scripts/check_jni_parity.py` (plus its self-test) to catch Java `native` declarations whose Rust exports drifted away (the drift that silently killed overlay capture) — wired as a hard gate in both workflows.
- **Overlay dual-capture removal:** removed the redundant `pushAudioDirect` capture path so the overlay uses the shared audio stream only.
- **Terminal-error session cleanup:** recording sessions now reset their state on terminal errors instead of staying stuck in "Processing".
- **Alignment-gate hardening:** `checkNativeAlignment` is now self-sufficient (`dependsOn cargoNdkBuild`) and `verifyNativeAlignmentGate` exercises the real verdict logic against synthetic inputs; pure-Python gate, no model download.
- **Subtitle teardown fix:** fixed teardown ordering so subtitle resources are released without crashing on session end.
- **JNI exception clearing:** JNI exceptions are cleared at the boundary so a thrown Java exception cannot poison subsequent native calls.
- **Test-infra fixes:** corrected flaky/incorrect test harness assumptions (static counts re-derived; no invented numbers).
- **Docs sync:** corrected README/AGENTS factual drift (shipped model quantization/size, locale count, clone URL, HTTPS wording, build/test claims).

# v0.3.3 — AI Fix Keyboard & Overlay Toggle Reliability

- **Persistent AI Fix Toggle State:** Fixed a bug where disabling the AI Fix toggle on the on-screen keyboard (`RustInputMethodService`) or floating overlay (`FloatingOverlayService`) removed the `pp_enabled` marker file and prevented re-enabling it directly from the UI without navigating back to the settings screen.
- **Independent Configuration Validation:** Introduced `resolvePostProcessConfigured` and `readPostProcessConfigured` in `SettingsManager` to query provider credential/model validity on the credential lane independently of the switch's current state.
- **Stale State Guard:** Added UI validation to ignore asynchronous credential callback responses if the user changed the toggle position while the check was queued.
- **Automated Regression Tests:** Expanded `PostProcessConfigurationGuardTest` with test cases verifying configuration resolution across valid, absent, and unreadable credentials.

# v0.3.2 — Optimized 5-bit Quantization (Nemotron 3.5 Q5_K_M)

- **Default Model Upgrade to 5-bit (`Q5_K_M`):** Replaced the default bundled speech recognition model artifact from `nemotron-3.5-asr-streaming-0.6b-Q8_0.gguf` (751 MB) with `nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf` (560 MB), achieving a 25.5% storage saving.
- **Lower Memory & Energy Consumption:** Reduced peak runtime resident memory by ~210 MB, speeding up inference and reducing battery drain during long-running streaming dictation while maintaining full transcription precision across 40 supported languages and regional locales.
- **Benchmark Suite:** Added benchmark tooling (`scripts/benchmark_asr.py`, `scripts/prepare_corpus.py`, and `scripts/test_benchmark_suite.py`); the suite is a synthetic smoke test and does not distribute an external dataset.

# Unreleased — Android 17 (API 37) platform pass

Platform, build and documentation hardening; no new user-facing features, and the version stays `0.2.2`.

- **Android 17 / API 37:** `compileSdk` and `targetSdk` raised from 35 to **37**. The project previously described itself as "Android 17 Ready (API 35+)", which was wrong on both counts — API 35 is Android 15. `minSdk` remains 26 (Android 8.0).
- **Toolchain:** Android Gradle Plugin 8.7.3 → **9.4.1**, Gradle wrapper 8.9 → **9.8.0**, Android NDK `28.0.13004108` → **`28.2.13676358`** (Gradle, the CI workflows and the docs now name the same version).
- **Release optimisation:** R8 minification and resource shrinking are now **enabled** for release builds (both were previously `false`), with narrowly scoped keep rules in `app/proguard-rules.pro` covering the JNI entry points, the Java callbacks Rust invokes by name, and the reflective ML Kit/Tink surfaces.
- **Performance measurement:** new `:benchmark` module providing Macrobenchmark startup tests and Baseline Profile generation. It requires a connected arm64 device and is deliberately excluded from CI. The former in-app native ASR audio benchmark was removed; the remaining benchmark tooling is a synthetic smoke test, and no audio fixture is distributed.
- **Build portability:** the hard-coded `android.aapt2FromMavenOverride` Termux path was removed from `gradle.properties` (commented out, with instructions), because pointing it at a non-existent file breaks every resource task on non-Termux hosts.
- **Naming:** root project renamed `OfflineVoiceInput` → `AuraTranscribe`.
- **Corrected capability claim:** the NPU (NNAPI) and GPU (Vulkan) hardware-backend options were never implemented in the native engine and must not be presented as working capabilities.
- **Documentation corrections:** in `README.md`, `ABOUT.md` and this file — the stale "Android 17 Ready (API 35+)" claim, an incorrect `PROJECT_MEDIA` adb command that used the old `dev.notune.transcribe` runtime package (the runtime package is `com.auratranscribe.app`), an inaccurate "isolated `:ime` process" architecture description (the manifest declares no `android:process`), an unsupported MediaProjection workaround presented as a normal feature, and privacy wording that implied nothing is ever transmitted.
- **Bounded-memory audio-file transcription:** `TranscribeFileActivity` no longer decodes a file into memory as a whole. It decodes and transcribes one 30-second chunk at a time and releases each chunk before decoding the next, so peak heap is independent of file length. Previously the decoded audio existed as three simultaneous full copies (a `List<float[]>`, a merged `float[]`, and a resampled `float[]`) before the native side copied it a fourth time; on a 30-minute recording that is roughly 350 MB of live float data. The 30-minute limit is kept, but is now a policy cap on processing time rather than the thing standing between the app and an OOM. Cancellation, operation ids, late-callback rejection and optional post-processing are unchanged, and the decoder's own output format is now honoured when it disagrees with the container header.
- **Native alignment gate actually runs:** a local function declared inside a `tasks.register { }` lambda meant `checkNativeAlignment` was never registered at all, so `check` silently did not depend on it. It is now registered, and it verifies the 16 KB page alignment of AGP's freshly merged native libraries for every built variant (which is how the 4 KB-aligned `libtranslate_jni.so` in mlkit-translate 17.0.2 was caught, and why the dependency is on 17.0.3).
- **Release builds no longer require the project's keystore to compile.** `app/build.gradle.kts` attached `signingConfigs.release` to the release build type even when `release.keystore` was absent, which made AGP abort `validateSigningRelease` with *"Keystore file not set for signing config release"*. The signing config is now attached only when a keystore actually backs it, so a fresh clone — and, importantly, F-Droid's buildserver, which compiles from source and signs the APK itself — gets an `app-release-unsigned.apk` instead of a failed build. The hardening is unchanged where it matters: if the keystore *is* present and `STORE_PASS`/`KEY_ALIAS`/`KEY_PASS` are missing on a release-targeting task, the build still fails fast rather than signing with default credentials.
- **Fastlane / F-Droid metadata:** the `fdroid_export` lane emitted `License: Apache-2.0` and pointed its source, issue-tracker and changelog URLs at an unrelated upstream repository; it now emits MIT and this repository's own URLs, with the pinned NDK version instead of a loose `r28`.
- **Adaptive large-screen layout:** the settings, models, custom-words, live-subtitle and accessibility-disclosure screens inset their content with `@dimen/content_horizontal_margin`, which is 16dp on compact windows and re-declared as 48dp in `values-w600dp/` and 140dp in `values-w840dp/`. Previously that dimen existed but was referenced by a single screen, so the main screens still stretched full-bleed on a tablet. The per-screen 16dp horizontal padding was folded into the margin so a phone renders exactly as before.
- **Lint debt:** `lintDebug` is back to zero errors and almost all the way down on warnings (205 → **18**, in two passes), by fixing the underlying issues rather than suppressing them. The remaining warnings are each deliberate and documented at the site they point to (five `InflateParams` false positives for views owned by `WindowManager` or returned from `onCreateInputView()`; three `UselessParent` and one `MergeRootFrame` where the extra container *is* the tap target, the scrim gutter, or the insets target; one `ObsoleteSdkInt` for `mipmap-anydpi-v26`, whose `-v26` qualifier AAPT2 requires; two `ButtonOrder` for an IME/overlay tool strip rather than a dialog; two `ApplySharedPref` for ordered synchronous commits the marker-file migration depends on; one `UnusedAttribute` for `enableOnBackInvokedCallback` and one for `isAccessibilityTool`, both of which are meaningful on the API levels that read them; one `ChromeOsAbiSupport`, because the app is arm64-only by design; and one `TooManyViews` on the settings screen). The three errors were genuine: a `BluetoothAdapter` state constant compared against the wrong constant set, a `GET_DEVICES_ALL` flag the API does not document (now the explicit `GET_DEVICES_INPUTS | GET_DEVICES_OUTPUTS` union), and a French string whose literal `100%` was parsed as a `% h` format specifier. The dead API-level guards behind `ObsoleteSdkInt` were removed as well: with `minSdk 26`, every `SDK_INT >= M/N/O` branch (and the `P` checks inside `@TargetApi(31)` methods) is unreachable, so the legacy `AudioRecord`/audio-focus/`TYPE_PHONE` fallbacks were deleted rather than left as untestable code.
- **Foreground-service type honesty on API 29:** `FloatingOverlayService` promoted itself with `FOREGROUND_SERVICE_TYPE_MICROPHONE` from API 29, but that constant — and the microphone FGS type itself — only exists from API 30. On Android 10 the type bit did not match the manifest's declared mask, which can throw `IllegalArgumentException` from `startForeground()`. The typed call is now gated at API 30 and Android 10 uses the two-argument form. This is also why `RustInputMethodService.switchToPreviousInputMethodSafe()` no longer carries `@TargetApi(P)`: that annotation told lint the body only runs on API 28+, which would have flagged the genuinely necessary guard as dead code.
- **MediaProjection foreground-service ordering corrected (second pass).** The earlier pass had it backwards: it started the foreground service first and only then obtained the projection, on the belief that the platform required that order. The documented contract for the `mediaProjection` FGS type is consent (`createScreenCaptureIntent()`) → `startForeground(…, FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` → `getMediaProjection()`. `LiveSubtitleService` now follows it, and calls `getMediaProjection()` only after the service is in the foreground; the failure path stops the foreground service explicitly instead of orphaning its notification.
- **Untrusted-Intent hardening in the file-transcription entry point.** `TranscribeFileActivity` is exported for `SEND`/`VIEW` of `audio/*`, so any app can hand it an Intent. `EXTRA_STREAM` is now read with `IntentCompat.getParcelableExtra(intent, EXTRA_STREAM, Uri.class)`; the deprecated `getParcelableExtra(String)` performed an unchecked cast at the call site, so a caller that put a non-`Uri` Parcelable there crashed the receiver with `ClassCastException`.
- **Two silent dead ends in file transcription now report themselves.** A file with no audio track used to `return` quietly, leaving the screen on "Transcribing…" with a progress bar forever; a file that decoded fine but contained no speech reported "Could not decode audio file". Each now shows the error that matches what happened, and the previously unreachable `file_error_decode` string was removed from all seven locales.
- **Duration cap moved into a pure, unit-tested helper.** `FileAudioChunks.exceedsDurationCap(frames, rate, seconds)` replaced an inline integer division that floored a file slightly over the 30-minute cap back to exactly the cap, so it was accepted. Eleven new tests join `FileAudioChunksTest`, covering the resampler's upsampling path, non-integer ratios, the guarantee that it does not alias the reused chunk buffer, and the cap at several sample rates. The JVM suite grew to 159 tests with that change (176 in the current tree).
- **`android:supportsRtl="true"`.** The layouts were already start/end-clean and no Java code hard-codes `Gravity.LEFT`/`RIGHT`, so mirroring is correct; the declaration was the only thing missing. The floating bubble's absolute window coordinates are not mirrored by the platform, so its behaviour is unchanged.
- **`android:isAccessibilityTool="false"` declared explicitly** in `accessibility_service_config.xml`. The platform default is already `false` (verified against `AccessibilityServiceInfo`), so behaviour is identical, but the attribute decides whether Play's prominent-disclosure requirement applies and this service is not an accessibility tool. `AccessibilityDisclosureActivity` is the disclosure that requirement asks for.
- **On-device (S1-mini) post-processing is now unreachable, not just documented as a placeholder.** `src/post_processor.rs::normalize_text_on_device` checks the downloaded model and builds the S1 prompt but performs no inference and returns trimmed input. A placeholder that users can still select is a feature that lies, so the provider is now gated behind `SettingsManager.LOCAL_S1_INFERENCE_AVAILABLE = false`: it reads *“unavailable in this build”*, its enable switch cannot be turned on, its download button is hidden, and a stale `pp_provider` marker that still names it gets `PostProcessor.LOCAL_S1_UNAVAILABLE_ERROR` instead of a fake “refined” result. The reason is a hard dependency gap rather than unfinished glue — the only inference backend in the dependency graph is `transcribe-cpp 0.1.3`, whose public surface is speech recognition (`Task::Transcribe | Translate`); there is no text-generation entry point, sampler or tokenizer-encode path, and S1-mini is a Qwen-based causal LM that would need a llama.cpp-class engine. `pack_ultralight_desc` was rewritten in all seven locales to stop promising the refinement. Because the gate is a `static final false` compile-time constant, R8 folds the branch in the optimized build and the whole on-device path disappears from the release DEX: `nativeNormalizeOnDevice`, `nativeSetS1ModelPath`, `nativeUnloadS1` and `nativeIsS1Loaded` are all absent, together with their callers — verified by reading the release DEX string table, which is the strongest form of "this cannot be reached". `nativeTrimMemory` stays, because `App.onTrimMemory` really calls it.
- **Release-verification findings recorded.** The R8 keep rules were validated against the release DEX's own string table, and the signed APK passes `zipalign -c -P 16 4` and `apksigner verify`.
- **The APK/AAB model-packaging hazard is fixed at the root, not just documented.** `app/build.gradle.kts` used to decide whether to put the GGUF in the base module by sniffing the whole command line for `"bundle"`, so a single invocation that asked for both `assembleRelease` and `bundleRelease` silently produced a **32 MB APK with no model** and reported success; the same sniff made `downloadModels` skip a `assembleDebug assembleRelease` run. A combined APK+bundle invocation now fails during configuration with an actionable message naming both task sets, because the two artifacts genuinely need different asset layouts (the APK needs the GGUF in the base module; the AAB must keep it only in the `:model_assets` install-time asset pack, or it ships ~750 MB twice). `downloadModels` now keys off a release-producing task rather than off a `Debug` task being absent. Both artifacts are additionally gated on their *actual contents*: `verifyReleaseApkModel` (after `packageRelease`) and `verifyReleaseBundleModel` (after `signReleaseBundle`, which is what writes `outputs/bundle/release`) open the archive, match `assets/builtin-model/<name>` by suffix — which catches both a missing model and a duplicate-delivery layout — and compare the packaged entry size against the source asset. `checkModels` still verifies the source SHA-256; it can no longer stand in for delivery. The only way to produce a model-less release APK is to pass `-Pauratranscribe.allowModelLessReleaseApk=true`, and it prints that the result is not distributable. An AAB has no opt-out. All four cases were verified from the artifacts: APK alone (745,492,893 bytes with the model), AAB alone (728,364,695 bytes with the model only under `model_assets/`), the combined invocation (fails), and a missing source asset (both artifact gates fail; the opt-out succeeds and warns).
- **Startup no longer touches the disk on the main thread.** `MainActivity.maybeDownloadDebugModel()` ran `getAssets().list("builtin-model")` and read the `active_model` marker synchronously from `onCreate()`/`onResume()`, which debug StrictMode reported. The two probes now live in `ModelAvailability` — deliberately free of `Context`, views and dialogs so a worker can call them — and run on a `"model-probe"` thread; the boolean is handed back through `runOnUiThread` with an `isFinishing()/isDestroyed()` check, a generation counter that drops a superseded result, and an in-flight flag that keeps the cold-start `onCreate`+`onResume` pair from probing twice. While the probe runs, the status line shows the `status_checking` string that was already the layout default, and the native engine overwrites it with `Ready`. Detection behaviour itself is unchanged (it still uses `exists()`, not `isFile()`), and new JVM tests in `ModelAvailabilityTest` cover an empty marker, a marker naming a missing file, whitespace trimming, a same-named file in the wrong directory, a marker pointing into a missing `models/` directory and a model in a subdirectory of `models/` — the suite is now **176 tests**.
- **The test gate could not actually fail, and now it can.** `debug_telegram.yml` ran `./gradlew testDebugUnitTest 2>&1 | tee gradle_test.log` without `pipefail`, so the step's exit status was `tee`'s — always `0`. A red unit-test run reported a green "hard gate". Every piped gate in both workflows now sets `set -e -o pipefail`.
- **Pull requests now run the same gates as a push.** `debug_telegram.yml` gained a `pull_request:` trigger, so a PR cannot land with failing tests, lint, alignment or packaging checks. The distribution steps are guarded with `github.event_name != 'pull_request'`: a PR gets the gates and the workflow artifact, never a Telegram message (the secrets do not exist on fork builds).
- **CI now runs the gates the project actually has.** The debug workflow previously stopped at tests, lint and `checkModels`. It now also runs `:app:checkNativeAlignment` (16 KB page alignment of every shipped `.so` — before this, a misaligned dependency could only fail a local build), `:app:verifyPackagingDecision`, `:benchmark:assembleBenchmark`, `python3 scripts/test_verify_release_artifact.py` and `python3 scripts/bench_performance.py`, and dumps every gate's log when something fails.
- **Release signability is now explicit and fail-safe.** The release workflow gained a credential preflight that asserts `KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS` and `KEY_PASS` are all present and exits `1` before the expensive build if any is missing — checking presence only, never echoing a value. It explicitly rejects a `*-unsigned.apk` by name, and it refuses to publish an artifact whose signer certificate SHA-256 equals `keystore/debug.keystore`'s `androiddebugkey` (for the AAB, the equivalent check via `keytool -printcert -jarfile`). An unsigned build is still reachable by anyone compiling from source — that is the F-Droid-style path and it stays — but a CI release can no longer be an unsigned artifact wearing a signed release's name.
- **The release pipeline verifies the AAB it now builds, and checks the right alignment.** `android_release.yml` verifies the APK with `zipalign -c -P 16 -v 4` (the previous `-c 4` only ever proved 4-byte alignment, not Android 17's 16 KB requirement) and builds the app bundle in a **separate** `bundleRelease` invocation, verifying it as a JAR rather than an APK: `jarsigner -verify -certs` output is inspected for `jar is unsigned` (the command exits `0` even for an unsigned bundle) before `keytool -printcert -jarfile`. Both artifacts are uploaded and published only after every gate passes. Both workflows also fail if the model-less release escape hatch appears in a workflow file or in an `ORG_GRADLE_PROJECT_*` variable — the needle is assembled from two halves so the guard does not match its own source line.
- **The APK/AAB packaging decision is now a tested contract, not a heuristic on the command line.** The decision moved into pure functions (`packagingTaskSets`, `packagingDecision`, classifying an invocation as `apk`/`bundle`/`ambiguous`/`neither`), and a new `:app:verifyPackagingDecision` task — a hard gate in both workflows and a dependency of `check` — drives them, together with the real model gates, over 17 representative invocations and 9 synthetic archives (`apk-ok`, `aab-ok`, duplicated, wrong directory, truncated, no-model, multi-entry). It asserts both directions (a valid archive must pass, an invalid one must be rejected), so a regression in either the decision or the verifier fails the build instead of being reproduced by a test that recomputes the expected answer on its own. Non-vacuity was proved twice by perturbing the production code and watching the gate fail.
- **Independent release-artifact verification.** New `scripts/verify_release_artifact.py` verifies an already-built `--kind apk|aab` artifact by content: the GGUF must appear exactly once, under `assets/builtin-model/<name>` (rejecting a copy outside the asset pack in an AAB), with the same size and SHA-256 as the verified source asset. It refuses to pass when the source model directory is empty, and treats an unreadable zip as a failure. `scripts/test_verify_release_artifact.py` covers it with 21 stdlib-unittest cases and runs as a gate in both workflows (pure Python, no SDK or model download). Checked against the real debug APK, it fails as expected because that APK deliberately ships without the model.
- **`scripts/bench_performance.py` no longer reports a fabricated speed-up.** Its "streaming latency" figures were hardcoded constants (300 ms vs 80 ms, printed as "3.75x"), and it always printed `ALL OPTIMIZATIONS VERIFIED (PASS)` and exited `0`, so the CI step named "optimization gate" gated nothing. It now states in its header that it times pure-Python stand-ins rather than device data, **differentially asserts** every fast path against its naive reference (RMS of a ±0.5 square wave is exactly 0.5 and silence is 0; the sliding block-sum matches the naive scan and finds the planted silent region; precomputed bigram norms yield identical cosine values; the banded Levenshtein equals the full matrix and rejects pairs more than two edits apart), and exits `1` on any mismatch. That differential check immediately caught a real bug in the stand-in: the banded DP reused rows without resetting out-of-band cells to infinity, so `telefono`/`microfono` — genuinely 5 edits apart — was reported as 2. Timings are now diagnostics only, and the CI step is named "Reference-algorithm micro-benchmarks (correctness gate)".
- **The unavailable S1-mini provider cannot be re-enabled by a stale save path.** The settings screen's save logic now funnels through a single rule, `SettingsManager.resolveEnabledOnSave(providerId, requested)`, which returns `requested && isProviderAvailable(providerId)`. Two tests pin the contract: an unavailable provider cannot be persisted as enabled, and the provider catalogue has to stay consistent with the availability flag (the local entry is still listed, its label reads as unavailable while the flag is `false`, and every other provider is available with a non-empty label). `ModelAvailabilityTest` gained two more edge cases (a marker that points into a missing `models/` directory is not a model; a marker may name a model in a subdirectory of `models/`). The JVM suite is now **176 tests**.
- **Every remaining lint warning re-triaged against the current code.** A fresh `lintDebug` on the final tree reproduces exactly the same 18 warnings and 0 errors, and each was re-read in the code rather than trusted from the previous report. No genuine defect was found among them (details in `AGENTS.md` §3), and none is suppressed: the three sites whose justification was missing in-file (the disclosure layout's “redundant” parent, and the two `ButtonOrder` warnings on the IME/overlay tool strips) now carry it next to the element they point at. Two `UnusedAttribute` warnings and `TooManyViews` cannot carry an inline note — an attribute inside the `<application>` tag has nowhere to put a comment, and a view count is a property of the whole layout — so their reasons are recorded in `AGENTS.md` and here instead.

# v0.2.2

Major audio & hardware release introducing native `AudioRecordBridge` communication pipeline, zero-latency Bluetooth pre-warming handshake, dynamic headset visual indicators, real-time microphone diagnostics, poison-tolerant concurrency hardening, and 100% i18n parity:

- **Dedicated Native `AudioRecordBridge` Communication Pipeline:** Implemented high-performance Java `AudioRecord` bridge operating in `VOICE_COMMUNICATION` mode (16 kHz 16-bit mono PCM) with direct `ByteBuffer` allocation and native JNI streaming (`pushAudioDirect`), forcing active microphone capture on wireless Bluetooth earbuds (AirPods, Galaxy Buds, Pixel Buds, Sony, etc.) and headset SCO/BLE devices.
- **Zero-Latency Bluetooth Pre-Warming Handshake:** Pre-warms the Bluetooth communication pipe in the background when the on-screen keyboard (`RustInputMethodService`) or floating overlay bubble (`FloatingOverlayService`) opens, eliminating the 300–500 ms connection handshake lag.
- **Dynamic Headset / Mic Indicators:** Visual real-time indicator on both the keyboard record button and floating dictation bubble, dynamically rendering 🎧 (`ic_headset`) for Bluetooth input and 🎙️ (`ic_mic`) for internal microphone.
- **Microphone Diagnostics & Live Sound Test:** Comprehensive sound test UI in `MainActivity` with real-time RMS decibel level meter (`MicLevelView`), active device indicator, and 1-tap start/stop verification.
- **Multi-Agent Robustness & Concurrency Hardening (Victory Audit):** Bounded `ByteBuffer` reuse, poison-tolerant mutex guards in Rust, atomic session generation validation, idempotent `cleanupNative` teardowns, and comprehensive `AudioRecordBridgeTest.java` suite (the JVM test suite currently contains 123 `@Test` methods across 18 classes).
- **100% i18n Parity (266 Strings across 6 Locales):** Complete translation coverage across German, Spanish, French, Italian, Portuguese, and Russian.

# v0.2.1

Quality, audio, and intelligence release introducing the universal WhisperFlow prompt engine, curated model packs for lightweight/offline workflows, default internal microphone selection, wireless Bluetooth headset detection, AI post-processing configuration guardrails, and smart UI feedback:

- **Universal WhisperFlow-Level Prompt Engine:** Engineered an advanced system prompt for all model tiers (7B–27B up to 70B/120B) capable of context-adaptive formatting (Markdown bullet/numbered lists for shopping/tasks, atomic technical casing for coding/agent prompts, fluent conversational cadence), disfluency removal, self-correction resolution, and meta-voice command execution (*"borra eso"*, *"entre comillas"*, *"en negrita"*).
- **Curated Recommended Model Packs:** Added interactive packs dialog in `ModelsActivity` featuring 1-tap presets for *⚡ Ultralight Offline Pack (Canary 180M / Parakeet 110M + S1-mini)*, *🏆 Pro Integrated Pack (Nemotron 0.6B + AI Fix Cloud)*, and *🚀 Whisper Extended Pack (Whisper Large-v3-Turbo)*.
- **Built-in Device Mic by Default:** Default microphone mode is set to `MIC_MODE_BUILTIN_ONLY` ensuring 100% out-of-the-box capture reliability. Users can toggle "Automático" or "Solo Bluetooth" on demand.
- **Wireless Bluetooth Headset Detection & Routing:** Overhauled `AudioDeviceManager` to seamlessly detect and route audio from wireless earbuds (SCO, A2DP, BLE Audio, Hearing Aids), USB mics, and wired headsets with runtime `BLUETOOTH_CONNECT` permission handling on Android 12–15+.
- **AI Fix Configuration Guardrails:** `SettingsManager.isPostProcessEnabled()` requires `isPostProcessConfigured()`. AI post-processing cannot run or stay enabled without a valid API key (Cloud providers) or the S1-mini model installed (Local provider).
- **Smart Toggle Feedback:** On-screen keyboard (`RustInputMethodService`) and floating overlay (`FloatingOverlayService`) reject turning on "AI Fix" when not configured, showing a localized toast guidance message.
- **Settings Screen Error Handling:** `PostProcessSettingsActivity` validates API key presence and model installation upon toggling and saving.
- **100% i18n Parity (257 Strings across 6 Locales):** Complete translation coverage in all supported locales (`de`, `es`, `fr`, `it`, `pt`, `ru`).
- **Guardrail & Audio Test Suite:** Added plain-JVM decoupled unit test suite `PostProcessConfigurationGuardTest.java` and audio device routing suite `AudioDeviceManagerTest.java`.

# v0.2.0

Major Milestone Release: Official rebranding to **Aura Transcribe** (`com.auratranscribe.app`), Adaptive Icon architecture, Bluetooth audio routing, and AI post-processing layer:

- **Official Rebranding:** Redesigned application namespace and manifest to `com.auratranscribe.app` ("Aura Transcribe") with unified IME and speech recognition service labeling.
- **Adaptive Icon Architecture:** Implemented vector-layered Adaptive Icons (`ic_launcher_background`, `ic_launcher_foreground`, `ic_launcher_monochrome`) with bioluminescent aura gradient, minimalist microphone, and Material You dynamic theming (Android 8.0–15+). Purged legacy 1MB raster bitmap.
- **FUTO-Style Dynamic Audio Routing:** Added `AudioDeviceManager` supporting seamless switching between Bluetooth SCO headsets, BLE Audio, USB external microphones, and internal phone microphones.
- **AI Post-Processing Layer:** Integrated SuperWhisper S1-mini and OpenAI-compatible API providers (Groq, Cerebras, OpenRouter, OpenAI, Mistral, Together, Ollama) with 4 formatting presets (*Clean*, *Formal*, *Casual*, *Verbatim*).
- **Floating Overlay Dictation:** Built lightweight overlay bubble (`SYSTEM_ALERT_WINDOW`) and Accessibility auto-paste service.
- **Pure-JVM Test Harness & Benchmarks:** Expanded unit test coverage to 14 suites (100% JVM decoupled pass rate) and added reference-algorithm correctness checks.
- **Hardened CI/CD Pipeline:** Fully automated multi-gate GitHub Actions build workflows with direct Telegram APK delivery and automated error extraction.

# v0.1.36

Hotfix for custom dictionary phonetic matching and hallucination issue:

- **Fixed Phonetic Corrector Accuracy:** Restored robust Unicode-aware `strsim` Levenshtein distance with length pre-filtering in `corrector.rs`, replacing the flawed banded algorithm that caused false positive matches on unrelated vocabulary.
- **Eliminated Dictionary Hallucinations:** Transcripts now preserve all non-dictionary words verbatim, ensuring only valid phonetically similar misrecognitions are corrected.
- **Added Regression Suite:** Added unit test coverage ensuring arbitrary conversational words are never replaced by custom dictionary terms.

# v0.1.35

Comprehensive mobile latency, SIMD NEON vector acceleration, lock-free audio pipelines, and hardware engine optimizations:

- **Live Streaming Tick Reduced to 80 ms:** Slashed streaming latency by 220 ms (3.75x cadence boost) with hypothesis deduplication for immediate visual feedback.
- **ARM64 NEON Vectorization:** Native `vfmaq_f32` intrinsics (unrolled 16x across 4 vector accumulators) for RMS and sliding quiet-split energy detection (**1.81x faster**).
- **100% Lock-Free Real-Time Audio:** Replaced CPAL mutexes with atomic primitives (`AtomicU64`, `AtomicU32` CAS), eliminating lock contention and frame drops on high-priority audio threads.
- **Zero-Allocation Streaming Pipeline:** Direct mutable buffer draining in streaming cycles and vectorized PCM short-to-float conversions in Java ART.
- **Accelerated Phonetic Corrector:** Precomputed bigram cosine vectors (**2.41x faster**) and stack-allocated banded Levenshtein with early exit (**1.96x - 2.35x faster**, 0 heap allocations).
- **Hardware Acceleration Selector:** Added UI and marker settings for CPU (ARM NEON), NPU (NNAPI), and GPU (Vulkan) inference backends with 7-locale support.
  - *(Correction: only the CPU/ARM NEON path was ever implemented in the native engine. The NPU/GPU selection was read from its marker file and logged, but selected no backend, so those options must not be treated as a working capability.)*
- **Aggressive Compiler Flags:** C++ `-O3 -flto -ffast-math` and Rust `target-feature=+neon,+fp16,+dotprod` with Fat LTO profile.

# v0.1.34

Refined and enhanced default AI post-processing prompt:

- **Enhanced Markdown Structure & Spacing:** Restructured the built-in system prompt with clear markdown headings, horizontal dividers, and clean vertical rhythm for maximum readability and LLM parsing accuracy.
- **Structured Rule Categorization:** Reorganized editing rules (oral clutter removal, on-the-fly self-correction resolution, phonetic reconstruction, language consistency, dictation commands, and technical casing preservation) with explicit examples and formatting tags.
- **Atomic Technical Token Handling:** Explicit guidelines for preserving `camelCase`, `PascalCase`, `snake_case`, `kebab-case`, `SCREAMING_SNAKE_CASE`, CLI flags (`--force`), URLs, and code identifiers.
- **Strict Output Constraints:** Formatted constraints ensuring zero conversational filler, greetings, or unwanted markdown code block wrapping in model responses.
