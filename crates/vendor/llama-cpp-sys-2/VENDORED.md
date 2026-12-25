# Vendored copy of llama-cpp-sys-2 0.1.161 with llama.cpp v1.2.0

This directory is the crates.io `llama-cpp-sys-2` 0.1.161 crate sources,
vendored into the Aura repository on 2026-12-23, with ONE change: the
`llama.cpp/` tree it vendors was replaced wholesale.

- Binding crate: llama-cpp-sys-2 0.1.161 (crates.io, 2026-11-03),
  whose own vendored snapshot was llama.cpp commit
  `d81235049384534c167caea52b85a694f6103d14` ("bump version to 0.6.0",
  2026-10-05) — verified against the submodule pointer at the
  binding repo's `0.1.161` tag.
- Adopted base: **llama.cpp v1.2.0**, upstream `ggml-org/llama.cpp`
  release of 2026-12-16, commit
  `7b923e60af99239b876f33c192b736623ab573cf`. The tree is pruned to the
  same include set the upstream crate packaging ships (ggml, include,
  common, src, vendor, cmake, pocs, tools/mtmd sources, top-level
  CMakeLists, LICENSE, convert_hf_to_gguf.py); models, docs, examples,
  tests and UIs are not part of the build and are not kept.
- The safe API layer (`llama-cpp-2` 0.1.161) is NOT vendored; it keeps
  coming from crates.io and resolves its sys dependency to this copy
  through the workspace `[patch.crates-io]` table.
- Drift fixes absorbed in this copy, each marked at the site:
  `wrapper_common.cpp` — llama.cpp 1.2.0's `common_fit_params` takes a
  vector of model paths (multi-model fit); the wrapper's contract is
  the single-model case, so it wraps its one path in a one-element
  vector.
- llama.cpp is MIT-licensed; its LICENSE travels inside `llama.cpp/`.

Why: Miguel's direction of 2026-12-23 — work on the latest llama.cpp
that exists and fix/improve on that base in-house, instead of waiting
for the binding's release cadence (its repo's unpublished 0.1.162 still
pins llama.cpp 1.1.1 of 2026-12-04). Any C-API drift between the
0.6.0-era wrapper and the 1.2.0 tree is absorbed in this copy, in the
open, rather than in a fork nobody here controls.

- Boundary guard (Aura addition, 2026-12-24): `wrapper_guard.h` /
  `wrapper_guard.cpp` add `aura_llama_*` try/catch wrappers around the
  llama C API calls on aura-llm's generation path (model load, context
  creation, decode, encode, sampler sample). A C++ exception thrown
  inside llama.cpp/ggml otherwise propagates into Rust frames and
  aborts the process ("Rust cannot catch foreign exceptions" —
  measured on device 2026-12-24: `std::out_of_range` from a
  `std::map::at` lookup on the Vulkan path); the wrappers convert it
  into the error value the binding already propagates and record
  type + `what()` in a thread-local slot (`aura_llama_last_error`).
  `build.rs` compiles the TU unconditionally (Aura's build does not
  enable the `common` feature that gates `wrapper_common.cpp`) and
  allowlists `aura_llama_.*` for bindgen; `wrapper.h` includes the
  header. The tokenize family is deliberately NOT wrapped: its
  negative-return size convention makes a silent conversion unsafe.
  Teardown wrappers added 2026-12-25 (Vulkan root fix):
  `aura_llama_free` / `aura_llama_model_free` guard the two frees,
  whose backend synchronize/destroy submits and waits on the device
  and therefore throws on the Vulkan path just like compute does;
  the vendored llama-cpp-2 `Drop` impls call the guarded versions.

- Vulkan backend boundary (Aura addition, 2026-12-25):
  `ggml/src/ggml-vulkan/ggml-vulkan.cpp` wraps every
  `ggml_backend_i` / `ggml_backend_buffer_i` implementation defined
  in that TU (the originals are renamed to `<name>_impl`) in a
  try/catch that converts an escaping C++ exception into the error
  value the ggml C interface already carries — `GGML_STATUS_FAILED`
  for `graph_compute` / `buffer_init_tensor`, `false` for the
  `cpy_tensor` entries, a logged swallow for the void entries
  (synchronize, free, tensor set/get), whose callers have no error
  channel. Why: ggml-vulkan reports Vulkan failures by throwing
  Vulkan-Hpp exceptions and deliberately rethrows
  `vk::DeviceLostError` after printing its diagnostics (VK_CHECK,
  the queue submit wrappers), expecting the embedder to catch it —
  and nothing above the backend did, so on 2026-12-25 a device loss
  mid-generation (`vk::Queue::submit: ErrorDeviceLost`) reached
  `std::terminate` and killed the app despite the llama-level guard
  above. Converting the whole backend to
  `VULKAN_HPP_NO_EXCEPTIONS` was assessed and rejected: every
  value-returning Vulkan-Hpp call changes its return type to
  `vk::ResultValue<T>` (106 create/allocate call sites in this TU
  alone), which is a rewrite of the vendored backend, not a patch.
  The boundary conversion gives the same outward contract — errors
  by code, never a throw across the backend interface — at patch
  size. `get_base` is deliberately not wrapped: it returns a stored
  pointer and makes no Vulkan call.
