# Aura Transcribe v1.0.6

Aura Transcribe 1.0.6 makes the floating bubble follow your text fields the way desktop dictation tools do. The pill now appears when you focus a text field in another app and steps aside when that field goes away, instead of hovering over every screen. A short grace period absorbs apps that rebuild their field as the keyboard opens, so it does not flicker; a running session, an open card or a transcript waiting for Insert always keep the control in place. The new "Show only in text fields" switch returns the always-visible pill, and without Accessibility access the bubble stays visible because focus cannot be observed at all.

The accessibility service also tells keyboard windows apart from text fields, so opening or typing on the keyboard no longer looks like leaving the field. Previously that also dropped the remembered insert target, which cost the paste path its fallback the moment the user started typing.

On the build side, the unit-test gate now reports the failing test and its assertion as a CI annotation and a job summary instead of a bare exit code, and the scope rules ship with JVM tests of their own. The 1.0.6 tree keeps the same single-process architecture, the same JNI surface and no new permissions.
