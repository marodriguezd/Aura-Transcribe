# Aura Transcribe v1.0.8

1.0.8 turns the collapsed floating dictation pill into a high-contrast capsule inspired by desktop dictation overlays, expands post-processing with built-in style presets, removes the bundled speech model from the app package, and delivers the 1.0.8 code-size programme.

The collapsed pill now sits on `colorSurfaceInverse` / `colorOnSurfaceInverse` for legibility across light and dark wallpapers, shows the live waveform while idle, keeps the 56 dp microphone glyph at rest, and widens during recording into a `[X] · waveform · [✓]` capsule (or a progress spinner between cancel and stop while transcribing). Both 48 dp actions derive from the session state and clamp inside the screen edges; the expanded card keeps its previous layout.

Post-processing adds three reserved style presets (`formal`, `casual`, and `very casual`) alongside the built-in default, adjusting capitalization, spacing, and punctuation only without rewriting wording. Presets support overrides, restore to shipped text, per-app routing, and translations across all eight UI locales.

The release APK and AAB no longer package a GGUF model or `:model_assets` pack: the app offers a verified Nemotron download on first run, imports local `.gguf` models, links alternative models, and ships OpenMDW notices. Production code drops by a quarter with unchanged single-process behaviour, JNI surface, and permissions.
