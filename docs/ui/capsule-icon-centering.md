# Capsule glyphs centred in their circles (branch doc)

> Branch: `feat/capsule-icon-centering` (from `main` `e591be3`). No push,
> no PR, no tag.
> Report: Miguel, 10 Dec 2026, using the capsule over a chat on his
> `A059`: «la X y el check no quedan bien centrados en sus circulitos».
> His capture (`~/workspace/user/files/1000007074_2_mgng.png`) shows both
> glyphs displaced toward the bottom-right corner of their discs.

## 1. The construction before

Each end piece of the three-piece capsule (`overlay_floating_dictation.xml`,
PR #42) is a 48×48 dp `FrameLayout` whose background ripple insets its
filled disc by 8 dp on every side, so the visible circle is a 32 dp disc
centred in the wrapper (centre at (24, 24) dp). The glyphs inside were
full-size `ImageView`s sized **by padding**, with no `layout_gravity`:

| Glyph | ImageView | Padding | Glyph box | Tint |
|---|---|---|---|---|
| `[X]` (`ic_close`) | 48×48 dp | 14 dp | 20×20 dp | `colorOnSurfaceVariant` |
| `[✓]` (`ic_check`) | 48×48 dp | 15 dp | 18×18 dp | `colorOnPrimary` |
| Spinner (`ProgressBar`) | 24×24 dp, `layout_gravity="center"`, no padding | — | — | `colorOnPrimary` |
| Paste badge (`ic_content_paste`) | `match_parent` in the 18 dp badge | 4 dp | 10×10 dp | `colorOnPrimary` |

The vectors themselves are not the problem:

- `ic_close`: path bounds [5, 19] × [5, 19] in the 24-unit viewport —
  centred exactly at (12, 12), symmetric under rotation.
- `ic_check`: path bounds [3.41, 21] × [5.59, 19]; its bounding-box
  centre is (12.21, 12.30), i.e. (+0.21, +0.30) units off the viewport
  centre — at the new 20 dp box that is (+0.17, +0.25) dp, under one
  pixel at the `A059` density (~2.0 px/dp). It is the stock Material
  glyph geometry, left as designed; `ic_close` is shared by six other
  layouts and `ic_check` stays untouched too — the fix is at view level.

## 2. Measured on device (Miguel's capture)

Pixel measurement of the capture (924×2048; scale ≈ 2.03 px/dp derived
from the discs themselves: 65 px = the 32 dp disc):

- Both discs measure 65×65 px and sit where the layout puts them: the
  visible gap between a disc and the centre pill is 35 px ≈ 16 dp
  (8 dp background inset + 8 dp piece gap) on both sides, so the discs
  are centred in their wrappers. The centre pill body measures 163×93 px
  (~84×48 dp), as designed.
- `[X]` ink: 22×23 px (~10.8×11.3 dp; the 20 dp box predicts 11.7 dp) —
  the size is right. Its centre is displaced **(+15.5, +16) px ≈
  (+7.6, +7.9) dp** from the disc centre (+0.24 disc diameters).
- `[✓]` ink: 24×18 px (~11.8×8.9 dp; the 18 dp box predicts 13.2×10.1) —
  again the right size. Its centre is displaced **(+16, +16) px ≈
  (+7.9, +7.9) dp** from the disc centre (+0.25 disc diameters).

So both glyph contents sit centred at (32, 32) dp of the 48 dp target
instead of (24, 24) dp: displaced by **(+8, +8) dp**, exactly the disc's
inset, in both axes, at the designed size. The displacement lives in the
padded full-size `ImageView` construction, not in the vectors, not in
the discs, and not in the service (nothing at runtime moves, pads or
replaces these views — only tints them).

## 3. The fix

The capsule circles were the only "glyph in a circle" in the app built
with the padding trick. The repo's proven construction — the dismiss
target (26 dp icon, `layout_gravity="center"`, no padding) and the
card's record-row mic (22 dp, gravity-centred, no padding) — renders
centred. The three padded glyphs now follow it, in
`overlay_floating_dictation.xml` only:

| Glyph | After |
|---|---|
| `[X]` | `ImageView` 20×20 dp, `layout_gravity="center"`, no padding |
| `[✓]` | `ImageView` 20×20 dp, `layout_gravity="center"`, no padding |
| Paste badge | `ImageView` 10×10 dp, `layout_gravity="center"`, no padding |

- The two capsule glyphs now share the same 20 dp box (before: 20 dp
  vs 18 dp — the pair read as unbalanced as well as displaced). The
  `[X]` ink keeps its exact previous size; the `[✓]` ink grows from
  13.2×10.1 dp to 14.7×11.2 dp with the unified box.
- The spinner needed no change: it was already an exact-size,
  gravity-centred view with no padding, so its centre already coincides
  with the disc centre by construction. Reviewed with the same
  criterion, left untouched.
- The paste badge's glyph had the same padded construction inside its
  18 dp disc, so it gets the same treatment at its existing 10 dp size.

## 4. What did not change

- Circle sizes (48 dp targets, 32 dp discs), the 8 dp gaps, the 6 dp
  elevation, all window geometry from PR #42, and every behaviour:
  only the three glyph views' sizing/placement changed.
- No drawables edited: `ic_close`, `ic_check`, `ic_content_paste` and
  the two `bg_pill_action_*` backgrounds are byte-identical, so the
  IME and every other surface keep their rendering.
- The expanded card's header icons (stop, more, close) are borderless
  buttons on a flat surface — there is no disc for them to be off-centre
  within, and the report was about the capsule; reviewed and left alone.
- No new strings, no Java changes, no JNI/engine changes. IME frozen
  files untouched (`RustInputMethodService.java`, `ime_layout.xml`,
  `bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml`).

## 5. Files changed

| File | Change |
|---|---|
| `app/src/main/res/layout/overlay_floating_dictation.xml` | `[X]`, `[✓]` and paste-badge glyphs: exact-size `ImageView`s centred by gravity, padding removed; explanatory comments. |
| `docs/ui/capsule-icon-centering.md` | This doc. |
| `progress.md` | §1 / §2.P / §6. |

## 6. Verification

Local (no Java/Rust toolchain on this host; the JUnit run is CI's):

- `python3 scripts/check_*.py` — 6/6.
- `python3 scripts/test_*.py` — 10/10.
- No new pure logic, so no new unit tests; the change is layout-only.

Pending (not done here): CI green on the branch, device smoke on `A059`:

1. Dictate over a chat (Nemotron): the `[X]` and `[✓]` sit centred in
   their discs, same size impression on both ends.
2. Stop with `[✓]`: the spinner that replaces it is centred in the
   primary disc while the result is in flight.
3. Copy path (no accessibility): the resting square's paste badge glyph
   sits centred in its small primary disc.
4. Rotate mid-session and switch theme: the glyphs stay centred, the
   three pieces keep their sizes, gaps and shadows.
