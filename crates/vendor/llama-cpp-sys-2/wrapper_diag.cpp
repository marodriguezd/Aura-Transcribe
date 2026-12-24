// BENCH-ONLY diagnostic instrumentation — Aura Transcribe, piece
// "Vulkan crash diagnosis" (2026-12-24). NOT part of upstream
// llama-cpp-sys-2 and NOT meant to ship: it exists to name the C++
// exception that escapes llama.cpp/ggml into Rust, where the runtime
// aborts the process with "Rust cannot catch foreign exceptions".
//
// Two capture points, both Android-only:
//  1. An interposed __cxa_throw: every C++ throw inside this shared
//     library passes through here first. The exception's (demangled)
//     type name and, for std::exception-derived types, its what() are
//     stored with android_set_abort_message(), so the text lands in the
//     tombstone ("Abort message:") even though the process later dies
//     in the Rust runtime's foreign-exception path, which never calls
//     std::terminate. The hook is transparent: it records and forwards
//     to the real __cxa_throw, whether or not the exception is caught
//     afterwards (the last throw before a crash wins the message slot).
//  2. A std::terminate handler for the other escape route (an exception
//     crossing a noexcept C++ boundary): same capture, via a safe
//     rethrow-and-catch of the current exception.
//
// Everything is best-effort and allocation-light; a failure inside the
// capture must never change the program's behaviour beyond the message.

#ifdef __ANDROID__

#include <android/log.h>
#include <cxxabi.h>
#include <dlfcn.h>
#include <exception>
#include <typeinfo>
#include <cstdio>
#include <cstdlib>
#include <cstring>

// Declared by bionic (API 24+); declared here to avoid header hunting.
extern "C" void android_set_abort_message(const char * msg);

namespace {

char g_diag_buf[1024];

void diag_capture(const std::type_info * tinfo, const char * what) {
    char type_name[256] = "<unknown>";
    if (tinfo != nullptr) {
        int status = 0;
        char * demangled =
            abi::__cxa_demangle(tinfo->name(), nullptr, nullptr, &status);
        std::snprintf(type_name, sizeof(type_name), "%s",
                      status == 0 && demangled != nullptr ? demangled
                                                           : tinfo->name());
        std::free(demangled);
    }
    std::snprintf(g_diag_buf, sizeof(g_diag_buf),
                  "aura-diag foreign exception: type=%s what=%s", type_name,
                  what != nullptr ? what : "<none>");
    android_set_abort_message(g_diag_buf);
    __android_log_print(ANDROID_LOG_FATAL, "aura-diag", "%s", g_diag_buf);
}

// std::terminate route: the current exception can be rethrown and
// caught safely here, which is the sound way to reach what().
void diag_terminate_handler() {
    const char * what = nullptr;
    const std::type_info * tinfo = abi::__cxa_current_exception_type();
    try {
        throw;
    } catch (const std::exception & e) {
        what = e.what();
    } catch (...) {
        what = nullptr;
    }
    diag_capture(tinfo, what);
    std::abort();
}

struct DiagInstaller {
    DiagInstaller() { std::set_terminate(&diag_terminate_handler); }
};
DiagInstaller g_diag_installer;

} // namespace

// Force-link marker: aura-llm references this symbol from Rust, so
// the linker always pulls this translation unit into the final
// library (a dependency's -Wl,-u flag would not reach the final link).
extern "C" void aura_diag_force_link() {}

// Interposed throw entry point (Itanium C++ ABI). Records the throw,
// then forwards to the real implementation from libc++.
extern "C" void __cxa_throw(void * thrown_exception,
                            std::type_info * tinfo,
                            void (*dest)(void *)) {
    const char * what = nullptr;
    if (thrown_exception != nullptr) {
        // Every exception llama.cpp/ggml/Vulkan-Hpp throws derives from
        // std::exception, which is polymorphic, so this checked cast is
        // the standard tracer technique for reaching what() at throw
        // time; it yields nullptr for unrelated polymorphic types.
        const auto * as_exception =
            dynamic_cast<const std::exception *>(
                static_cast<const std::exception *>(thrown_exception));
        if (as_exception != nullptr) {
            what = as_exception->what();
        }
    }
    diag_capture(tinfo, what);

    using ThrowFn = void (*)(void *, std::type_info *, void (*)(void *));
    static ThrowFn real_throw = reinterpret_cast<ThrowFn>(
        dlsym(RTLD_NEXT, "__cxa_throw"));
    real_throw(thrown_exception, tinfo, dest);
    __builtin_unreachable();
}

#endif // __ANDROID__
