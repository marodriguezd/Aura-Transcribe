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
