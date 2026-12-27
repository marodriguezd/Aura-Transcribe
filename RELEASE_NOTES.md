# Aura Transcribe v1.4.0

Aura Transcribe 1.4.0 changes the engine behind on-device AI refinement. The previous model — Qwen3-0.6B in GGUF format, served by the old llama.cpp bridge — is retired, and refinement moves to Qwen3.5-0.8B on LiteRT-LM, the same runtime Project Mountain already runs: a more capable model, under the house policy of GPU first with an automatic fallback to CPU, and no engine selector to babysit.

When you update, the Standard pack downloads the new model (486 MB) the first time the pack is completed; the speech models do not change. The old model's file (397 MB) is no longer used and no longer appears in the app. Aura never deletes a user's files, so if you want that space back, you can remove the .gguf file from the models folder by hand.

Everything else — dictation, the floating bubble, live subtitles, your history — works exactly as before. What changes is what refines your words: a newer model, on the engine the rest of the house already trusts.
