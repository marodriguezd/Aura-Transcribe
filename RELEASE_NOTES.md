# Aura Transcribe v1.3.10

Aura Transcribe 1.3.10 changes the engine room. The default speech model is now the Cohere Transcribe 2 Nano, running on a second native runtime, CrispASR, alongside the existing one. Measured on the maintainer's own phone and voice, it mishears less Spanish and English than the model it replaces and works at roughly twice the speed. The Parakeet models stay in the catalogue for anyone who prefers them, and an installation still pointing at one moves to the Nano by itself when the Nano is already downloaded — history, dictionary and settings untouched.

What happens to your words after recognition now follows Handy, the desktop tool this pipeline is modelled on. Your dictionary's corrections are applied by Handy's deterministic proximity matching before any AI cleanup runs, and the cleanup stage drops filler sounds and repeated stutters the way Handy does. The history keeps each dictation's original wording next to its final text, marks the words the dictionary replaced, and records a dictation that failed instead of letting it vanish without a trace.

The model packs are rebuilt — Super Lite, Basic, Standard, Keyboard & Subtitles and Maximum, one speech model each. The bubble offers a copy button for a few seconds after each delivery, the dictionary's term chips turn tonal, and discarding a learned suggestion asks first.
