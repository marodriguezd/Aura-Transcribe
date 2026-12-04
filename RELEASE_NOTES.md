# Aura Transcribe v1.0.7

Aura Transcribe 1.0.7 turns the floating pill into a push-to-talk control. Press and hold the bubble to dictate and release to submit; a quick tap still opens the card for a hands-free session, and the card hint now teaches both. The hold is only armed after a short delay and is dropped as soon as the gesture becomes a drag, so repositioning the pill never starts a recording, and the card stays closed during push-to-talk.

The pill also steps out of password fields: the accessibility check now refuses an editable password box instead of offering dictation into it. Every dictation is capped at five minutes: the header warns one minute before the cap, then the session is submitted through the normal stop path, so nothing already said is dropped and the microphone never stays open behind a forgotten pill.

Dragging the pill onto the hide target now means "not now" instead of stopping the overlay: the service keeps running, the next text field (or the notification's Show action) brings the pill back, and the notification says where it went. Delivery is honest: the card shows ✓ Inserted only when the text really landed in the field, and ✓ Copied when the field refused it and the transcript went to the clipboard.

Push-to-talk, the field heuristic, the cap and the snooze rule ship with JVM tests of their own. The 1.0.7 tree keeps the same single-process architecture, the same JNI surface and no new permissions.
