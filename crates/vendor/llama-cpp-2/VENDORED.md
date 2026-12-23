# Vendored copy of llama-cpp-2 0.1.161, adapted to llama.cpp 1.2.0

This directory is the crates.io `llama-cpp-2` 0.1.161 crate sources,
vendored into the Aura repository on 2026-12-23 alongside its sys
crate (see `../llama-cpp-sys-2/VENDORED.md` for the base swap: the
vendored llama.cpp went from the binding's own 0.6.0 snapshot of
2026-10-05 to the upstream v1.2.0 release of 2026-12-16).

Between those two llama.cpp versions the C API dropped or renamed the
deprecated entry points this binding still called, and two structs
changed shape. The adaptations in this copy are exactly those, each
marked at the site with a "Vendored-base drift fix" comment:

- Session/state: `llama_save_session_file` / `llama_load_session_file`
  / `llama_get_state_size` / `llama_copy_state_data` /
  `llama_set_state_data` were removed; the current names are the
  `llama_state_*_file` / `llama_state_get_size` / `llama_state_get_data`
  / `llama_state_set_data` family.
- Model queries: `llama_n_ctx_train` / `llama_n_embd` are now
  `llama_model_n_ctx_train` / `llama_model_n_embd`.
- Lifecycle: `llama_load_model_from_file` / `llama_new_context_with_model`
  / `llama_free_model` are now `llama_model_load_from_file` /
  `llama_init_from_model` / `llama_model_free`.
- `llama_context_params.defrag_thold` is gone (context defragmentation
  was removed upstream); the builder keeps accepting the value and no
  longer writes the field.
- `llama_perf_context_data` gained `n_reallocs_diff` / `n_reallocs_same`
  counters; the timing conversion initializes them.

Nothing else changes: the public Rust API is the 0.1.161 API, so
`aura-llm` consumes this copy exactly as it consumed crates.io.
