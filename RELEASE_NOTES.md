# Aura Transcribe v1.3.0

Aura Transcribe 1.3.0 is a ground-up rebuild of the app itself. Every screen — Home, Dictionary, Style, Settings, Notes and Models — is rebuilt in Kotlin and Jetpack Compose, and so are the voice keyboard, the floating bubble and the live subtitles. The interface wears Verdigris, the house theme: deep green surfaces with a soft mint accent. Nothing about how you dictate changes; everything under your fingers is new. There is a new icon, too.

The Standard pack now lets you choose your recognizer: Nemotron for live streaming on the keyboard, Parakeet for the bubble, or both side by side, and the size on the pack card matches what you pick. The history comparison is labelled honestly — "Before refinement" — the on-device cleanup model can rest sooner or stay loaded longer, as you prefer, and a new guardrail stops local refinement from shuffling your sentences out of order.

Under the hood, the Rust engine moves to a current edition, and the groundwork for GPU acceleration is in place, still CPU-only until it proves itself on real phones.

Your models, history, dictionary and settings carry over, and recognition stays entirely on your phone.
