// Aura addition (vendored patch, see VENDORED.md): implementation of
// the exception guard declared in wrapper_guard.h.

#include "wrapper_guard.h"

#include <cxxabi.h>
#include <exception>
#include <string>
#include <typeinfo>

namespace {

thread_local std::string g_aura_last_error;

void aura_record_error(const std::exception & e) {
    const char * raw_name = typeid(e).name();
    char * demangled = abi::__cxa_demangle(raw_name, nullptr, nullptr, nullptr);
    g_aura_last_error = (demangled != nullptr ? demangled : raw_name);
    std::free(demangled);
    g_aura_last_error += ": ";
    g_aura_last_error += e.what();
}

void aura_record_unknown_error() {
    g_aura_last_error = "unknown foreign exception (not a std::exception)";
}

} // namespace

extern "C" {

struct llama_model * aura_llama_model_load_from_file(
        const char * path_model,
        struct llama_model_params params) {
    g_aura_last_error.clear();
    try {
        return llama_model_load_from_file(path_model, params);
    } catch (const std::exception & e) {
        aura_record_error(e);
        return nullptr;
    } catch (...) {
        aura_record_unknown_error();
        return nullptr;
    }
}

struct llama_context * aura_llama_init_from_model(
        struct llama_model * model,
        struct llama_context_params params) {
    g_aura_last_error.clear();
    try {
        return llama_init_from_model(model, params);
    } catch (const std::exception & e) {
        aura_record_error(e);
        return nullptr;
    } catch (...) {
        aura_record_unknown_error();
        return nullptr;
    }
}

int32_t aura_llama_decode(struct llama_context * ctx, struct llama_batch batch) {
    g_aura_last_error.clear();
    try {
        return llama_decode(ctx, batch);
    } catch (const std::exception & e) {
        aura_record_error(e);
        return -1;
    } catch (...) {
        aura_record_unknown_error();
        return -1;
    }
}

int32_t aura_llama_encode(struct llama_context * ctx, struct llama_batch batch) {
    g_aura_last_error.clear();
    try {
        return llama_encode(ctx, batch);
    } catch (const std::exception & e) {
        aura_record_error(e);
        return -1;
    } catch (...) {
        aura_record_unknown_error();
        return -1;
    }
}

llama_token aura_llama_sampler_sample(
        struct llama_sampler * smpl,
        struct llama_context * ctx,
        int32_t idx) {
    g_aura_last_error.clear();
    try {
        return llama_sampler_sample(smpl, ctx, idx);
    } catch (const std::exception & e) {
        aura_record_error(e);
        return -1;
    } catch (...) {
        aura_record_unknown_error();
        return -1;
    }
}

void aura_llama_free(struct llama_context * ctx) {
    try {
        llama_free(ctx);
    } catch (const std::exception & e) {
        aura_record_error(e);
    } catch (...) {
        aura_record_unknown_error();
    }
}

void aura_llama_model_free(struct llama_model * model) {
    try {
        llama_model_free(model);
    } catch (const std::exception & e) {
        aura_record_error(e);
    } catch (...) {
        aura_record_unknown_error();
    }
}

const char * aura_llama_last_error(void) {
    return g_aura_last_error.c_str();
}

void aura_llama_clear_error(void) {
    g_aura_last_error.clear();
}

} // extern "C"
