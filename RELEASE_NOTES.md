# Aura Transcribe v1.0.4

Aura Transcribe 1.0.4 introduces context-aware dictation, per-app prompt routing, selection-aware Voice Edit Mode, automatic custom word learning, and an isolated on-device GGUF post-processing engine designed for universal 4 GB RAM smartphones.

Dictation surfaces now capture bounded screen and cursor context to feed high-signal technical terms and proper nouns into an ephemeral per-session phonetic vocabulary in the native Rust engine without polluting persistent custom words. Per-app prompt rules map package names to dedicated prompt profiles, while Voice Edit Mode transforms selected text cleanly through spoken commands across the voice keyboard and accessibility overlay. Manual single-word edits made right after dictation are tracked off the main thread and automatically promoted into custom words after repeated consistent corrections.

For fully offline refinement, an isolated native inference library runs quantized GGUF models with strict symbol hiding, lazy loading, memory-mapped weights, quantized KV cache fallback, and idle auto-unloading. A deterministic Neuro-Symbolic Harness pre-cleans stutters, caps local context budgets, strips small-model chatter, blocks repetition loops, preserves numbers, negations, URLs, and technical casing, and aligns cursor-continuation capitalization with guaranteed fallback safety.
