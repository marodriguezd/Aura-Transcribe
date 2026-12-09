# Aura Transcribe v1.0.10

1.0.10 completes the Wispr-Flow-inspired redesign of the whole interface, keeping everything on the device and free.

The home screen now shows real dictation statistics, a short guide to start dictating anywhere, and today's dictations with tap to copy. Custom words become a searchable dictionary with an honest empty state, and each context — Personal, Work, Email or Other — can carry its own style, shown with a real example. The floating bubble gains two modes: a compact pill with just the waveform, and an expanded card where the live transcript grows as you speak on the streaming model, while the non-streaming model keeps honest states and never fakes partial text.

The first-run dialog now lets you choose between the two recommended models, explaining which one streams live and which one suits the bubble best. Underneath, the speech engine moves to a newer transcribe-cpp release, the resting pill shows only a gently breathing waveform, and the remaining disk reads behind the interface move off the main thread.

The release is verified by the same automated gates as every version: unit tests, translation and licence checks, native alignment, and a signed release dry run. Recognition stays fully offline; the local model and the optional post-processing keep their existing behaviour.
