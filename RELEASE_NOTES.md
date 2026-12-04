# Aura Transcribe v1.0.7

Aura Transcribe 1.0.7 turns the floating pill into a push-to-talk control and makes it follow the caret. Press and hold the bubble to dictate and release to submit; a quick tap still opens the card for a hands-free session, and the card hint teaches both. The hold arms after a short delay and is dropped once the gesture becomes a drag, so repositioning never records.

With the text-field scope on, the pill now appears next to the caret of the field in focus instead of at a fixed spot: it hangs above the cursor's line, moves under it when the field sits at the top of the screen, and stays inside the system bars. TextView-based fields report the caret's own rectangle; WebView and Compose fields fall back to the field's edge instead of a guessed column. The compact pill then rests where it is rather than docking to an edge, so the control never leaves the field it serves.

The pill steps out of password fields, every dictation is capped at five minutes with a warning one minute before, and dragging it onto the hide target snoozes it — now remembered across a restart, so the control does not come back over the screen the user just cleared. Delivery stays honest: ✓ Inserted only when the text really landed, ✓ Copied when it went to the clipboard.

1.0.7 keeps the same single-process architecture, the same JNI surface and no new permissions.
