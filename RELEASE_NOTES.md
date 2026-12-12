# Aura Transcribe v1.1.2

Aura Transcribe 1.1.2 is a focused fix for the floating bubble when the accessibility service is off. On some phones the bubble could appear late or not at all, and once it was on screen it stayed there even after the keyboard closed or you went back to the home screen. The cause is now understood and fixed: those phones never deliver keyboard show and hide events to a floating window like Aura's, so the bubble was listening for a signal that never arrives.

The bubble now checks the keyboard state directly, several times a second, and follows it faithfully: it appears when a text field and its keyboard come up, and it leaves when the keyboard does. If your phone did deliver those events, nothing changes for you; the direct check and the events now agree, and the guard against flicker stays in place.

Nothing else changes in this build. Recognition is still fully on your device, your downloaded models, history and settings carry over, and the update installs in place over the previous release.
