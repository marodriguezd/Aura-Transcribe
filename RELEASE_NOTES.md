# Aura Transcribe v1.0.7

1.0.7 turns the pill into a push-to-talk control that follows the caret. Press and hold the bubble to dictate, release to submit; a quick tap opens the card for a hands-free session. The hold arms after a short delay and drops once the gesture becomes a drag.

The pill slides to the focused field's caret and keeps following it while you type, instead of sitting at a fixed spot: it glides above the cursor's line, moves under it when the field sits at the top of the screen, and stays inside the system bars. It works with the text-field scope on and off — that switch only decides whether the pill is visible — and slides back to your spot when no field is focused. TextView fields report the caret's rectangle; WebView and Compose fields fall back to the field's edge, not a guessed column. The compact pill rests in place instead of docking to an edge, so it never leaves its field. Closing the card takes the pill back to the caret, not to an edge.

The pill steps out of password fields, dictation is capped at five minutes with a warning one minute before, and dragging it onto the hide target snoozes it — remembered across a restart, so a kill does not bring it back. Delivery stays honest: ✓ Inserted only when the text landed, ✓ Copied when it went to the clipboard.

The single-process architecture, JNI surface and permissions stay unchanged.
