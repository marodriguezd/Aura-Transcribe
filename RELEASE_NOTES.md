# Aura Transcribe v1.3.11

Aura Transcribe 1.3.11 fixes the one thing the last release got wrong, and polishes almost everything else. The Cohere Transcribe 2 Nano — the default speech model since that release — could fail to load on a fresh install, leaving the keyboard and the bubble with no working dictation. The fault was in the engine's dispatch, not in the model: the app asked its runtime probe for one name and listened for another. The Nano now loads and dictates as measured, and the Parakeet models are unaffected, as they were throughout.

The four main screens have been rearranged around their content. Home leads with your notes and dictation history instead of a decorative header, the Dictionary puts your terms before its housekeeping, and Settings groups its options under short explanations. A new About & licenses screen lists every library the app ships.

On top sits a Material 3 Expressive pass in the house style: buttons ease into a tighter corner when pressed, the Style screen's context selector is now the native segmented control, downloads in Models draw the wavy progress indicator, and chips and cards take their final squircle shapes. Nothing about how your audio is handled changes: everything still runs on this device.
