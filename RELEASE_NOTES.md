# Aura Transcribe v1.0.7

Aura Transcribe 1.0.7 turns the floating pill into a push-to-talk control and makes it follow the caret. Press and hold the bubble to dictate and release to submit; a quick tap still opens the card for a hands-free session. The hold arms after a short delay and drops once the gesture becomes a drag.

The pill now slides to the caret of the field in focus and keeps following it while you type, instead of sitting at a fixed spot: it glides above the cursor's line, moves under it when the field sits at the top of the screen, and stays inside the system bars. It works with the text-field scope on and off — that switch only decides whether the pill is visible — and slides back to your spot when no field is focused. TextView fields report the caret's rectangle; WebView and Compose fields fall back to the field's edge instead of a guessed column. The compact pill rests where it is rather than docking to an edge, so it never leaves its field.

The pill steps out of password fields, dictation is capped at five minutes with a warning one minute before, and dragging it onto the hide target snoozes it — remembered across a restart, so a kill does not bring it back. Delivery stays honest: ✓ Inserted only when the text really landed, ✓ Copied when it went to the clipboard.

1.0.7 keeps the single-process architecture, JNI surface and permissions unchanged.
