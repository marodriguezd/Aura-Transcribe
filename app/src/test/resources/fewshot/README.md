# Few-shot TEST fixtures — per language (not production corpus)

**What this is.** Dictation-shaped probe fragments in the fleet
languages without a verified corpus — English, German, French,
Italian and Simplified Chinese — three per language, one per
register (Formal / Casual / Very casual). Each fragment pairs a
raw, ASR-shaped input (no punctuation, number words, a spoken
self-correction in the Formal one) with the output that register
must produce from it: the same words, register formatting,
number words resolved to digits, the self-correction resolved.
The maintainer ordered this set on 2026-12-20 as TEST material
for checking few-shot behaviour per language.

**What this is not.** The production few-shot corpus is the
maintainer's own verified dictations (today: Spanish only, the
Ronda-2 pairs wired into the prompts). Nothing in this folder is
a production example, and no fragment here may be promoted into
a prompt without the maintainer's word — synthetic or external
text never substitutes for his verified dictations.

**Provenance.** Every fragment was written for this suite
(synthetic everyday dictation scenes: a team notice, a shopping
reminder, a gaming note — the registers' real content), authored
in-repo on 2026-12-20. No third-party text is reproduced, so no
external licence applies; the files are part of this repository
under its GPL-3.0 licence. If a fragment is ever replaced by one
taken from an external source, record the source and its licence
here, per fragment, in the same change.

**What the JVM test proves** (`FewShotFixturesTest`). For every
fragment, the post-LLM guard (`NeuroSymbolicHarness`) must ACCEPT
the expected output against the raw input: a correct register
output must never trip the guard's invariants (numbers,
negations, order, length) in that language — a false positive
here is how a language's refinement silently falls back to raw.
And for the Formal fragment of each language, swapping the
expected digits for different ones must trip the numbers
invariant: the guard sees the numbers in that language at all.
The test asserts the verdict measured per language; a language
whose measured verdict differs carries its expectation in the
test with the reason, never a silent skip.

**What only the device can prove.** Whether the on-device LLM,
given a language's few-shot examples, actually produces the
expected register output. Protocol for a device pass: dictate
each fragment's input (or paste it as the raw transcript) with
AI Fix on and the matching register selected, in an app of the
register's category; compare the delivered text with `expected`.
Word differences are failures (the LLM never replaces words);
formatting differences are register failures; both are recorded
against the fragment, not fixed by editing `expected` to match.
