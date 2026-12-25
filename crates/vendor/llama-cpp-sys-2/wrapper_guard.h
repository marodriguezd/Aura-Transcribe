#pragma once

// Aura addition (vendored patch, see VENDORED.md): exception guard at the
// llama.cpp C API boundary.
//
// llama.cpp/ggml C++ code invoked through the C API can throw C++
// exceptions (e.g. std::out_of_range from a std::map::at lookup on the
// Vulkan context-creation path). A foreign exception that propagates
// into Rust frames cannot be caught there and the Rust runtime aborts
// the whole process ("Rust cannot catch foreign exceptions"). These
// wrappers run the call inside a C++ try/catch and convert a throw
// into the error value the Rust binding already propagates (nullptr
// for the pointer-returning calls, a non-zero code for decode/encode),
// recording the exception's type and what() in a thread-local slot
// readable through aura_llama_last_error().

#include "llama.cpp/include/llama.h"

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

struct llama_model * aura_llama_model_load_from_file(
        const char * path_model,
        struct llama_model_params params);

struct llama_context * aura_llama_init_from_model(
        struct llama_model * model,
        struct llama_context_params params);

int32_t aura_llama_decode(struct llama_context * ctx, struct llama_batch batch);
int32_t aura_llama_encode(struct llama_context * ctx, struct llama_batch batch);

// Returns -1 when an exception was caught; the caller must check
// aura_llama_last_error() to tell that apart from a real token id.
llama_token aura_llama_sampler_sample(
        struct llama_sampler * smpl,
        struct llama_context * ctx,
        int32_t idx);

// Teardown wrappers (added 2026-12-25, Vulkan root fix): freeing a
// context or model synchronizes and destroys the backend, and on the
// Vulkan path that submits and waits on the device — after a device
// loss those calls throw like the compute path does. The llama-level
// guard did not cover them, so a throw during teardown crossed the
// Rust Drop that called llama_free / llama_model_free and aborted
// the process. These wrappers swallow the exception (recording it in
// the same slot); teardown has no error channel and must never throw.
void aura_llama_free(struct llama_context * ctx);
void aura_llama_model_free(struct llama_model * model);

// The last foreign exception caught by one of the wrappers above on
// this thread, as "type: what()" (or "" when none). The pointer is
// owned by the thread-local slot and stays valid until the next
// guarded call or aura_llama_clear_error() on the same thread.
const char * aura_llama_last_error(void);
void aura_llama_clear_error(void);

#ifdef __cplusplus
}
#endif
