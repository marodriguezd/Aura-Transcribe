# Aura Transcribe v1.3.12

Aura Transcribe 1.3.12 is the robust release: the same on-device dictation, hardened where it was fragile and lighter where it was heavy.

The local AI refinement can no longer take the app down with it. A failure deep inside the native inference engine used to abort the whole process without a word; the boundary around that engine now catches those failures and returns them as ordinary errors, so a bad generation is a message on screen, not a vanished keyboard. The inference base underneath was also brought fully up to date.

The six surfaces take their final visual form: real frosted glass over the Verdigrís aurora, the exact squircle on everything you touch, the floating glass bar, and a dictation hero on Home whose call to dictate is back where your thumb expects it. Processing draws an organic glow instead of a generic spinner.

Downloads shrink where measurement said they safely could. The standard speech model now arrives in a leaner quantization — the standard pack drops from over nine hundred megabytes to six hundred and eighty-one — and the light pack's model nearly halves, with transcription quality held inside the margin the on-device bench verified. The pack ladder is now three: Light, Standard, and Streaming & subtitles.
