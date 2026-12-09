# Aura Transcribe v1.0.9

1.0.9 is the Wispr-Flow-style craft pass: the floating dictation bubble and the app's screens now share one calm, tactile visual language.

The collapsed pill's waveform is a living nine-bar shape with a per-bar envelope, fast attack and slow decay, drawn without allocations and frozen into a static envelope when animations are reduced or TalkBack is active. Cancel stays a quiet hairline ring while confirm becomes a filled primary circle with an on-primary check, both inside 48 dp targets, and the capsule gains a theme-aware hairline. A dedicated floating card surface, near-opaque when cross-window blur is unavailable, gives dictated text solid contrast, while a tighter header, a hint that can wrap to two lines and animated pill-to-card transitions make the expanded card feel like the same object opening.

The main screen and every secondary screen now share one card and toolbar chrome, a clearer title hierarchy and a deliberate split between filled start actions and tonal or outlined configuration actions. The marker reads and writes behind the microphone icon and the bubble position moved off the main thread, so the interface stays responsive.
