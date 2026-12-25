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

- Boundary guard (Aura addition, 2026-12-24): the call sites on
  aura-llm's generation path invoke the sys crate's guarded
  `aura_llama_*` wrappers instead of the raw C API —
  `llama_model_load_from_file` (model.rs), `llama_init_from_model`
  (model.rs, three sites), `llama_decode` / `llama_encode`
  (context.rs), `llama_sampler_sample` (sampling.rs). A new
  `guard` module exposes `take_last_error()`, the captured C++
  exception message; aura-llm checks it after each sampling step
  and attaches it to decode errors. See the sys crate's
  `VENDORED.md` for the mechanism and the unwrapped remainder.
  Teardown extension (2026-12-25, Vulkan root fix): the `Drop`
  impls for `LlamaContext` (context.rs) and `LlamaModel`
  (model.rs) call the guarded `aura_llama_free` /
  `aura_llama_model_free`, because freeing synchronizes and
  destroys the backend — on the Vulkan path that submits and
  waits on the device and can throw after a device loss.
