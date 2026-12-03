# Aura Transcribe v1.0.5

Aura Transcribe 1.0.5 rebuilds the floating dictation overlay around the transcript instead of around a toolbar. The collapsed control is now a 48 dp waveform pill that expands into a card, and after a moment of inactivity it shrinks in place to a compact 56 dp pill flush to the screen edge, still with a full-size touch target.

Live words stream straight into the card body, growing from one to six lines and then scrolling while staying pinned to the newest text. The finished transcript reuses that same body, so the card no longer empties and re-grows on every result. The 132 dp record area is gone: the record control and its hint share one compact row with the transcript, which removes the second growth and stops the card from changing height when the keyboard appears.

Handoff is quieter and safer. A successful insert confirms with a brief check before the card fades and collapses, the Insert action falls back to the clipboard when accessibility insertion is refused, long-press copies the transcript, and screen readers get the transcript once with no motion while touch exploration is on. On Android 12 and later the expanded card layers a 24 dp cross-window blur behind its surface, with a translucent scrim fallback, and the voice keyboard now shares the same surface and labels.
