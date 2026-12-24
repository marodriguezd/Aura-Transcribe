//! Aura addition (vendored patch, see `VENDORED.md` in llama-cpp-sys-2):
//! access to the C++ boundary guard's captured foreign-exception
//! message.
//!
//! The guarded sys wrappers (`aura_llama_*`) convert a C++ exception
//! thrown inside llama.cpp/ggml into the error value the calling API
//! already propagates, and record the exception's type and `what()`
//! in a thread-local slot. Calls whose return value cannot carry the
//! failure (e.g. `llama_sampler_sample`) are covered by checking this
//! slot right after the call.

use std::ffi::CStr;

/// Take the last foreign exception captured by the boundary guard on
/// this thread, if any, clearing the slot.
///
/// Returns `None` when no guarded call caught an exception.
#[must_use]
pub fn take_last_error() -> Option<String> {
    unsafe {
        let ptr = llama_cpp_sys_2::aura_llama_last_error();
        if ptr.is_null() {
            return None;
        }
        let message = CStr::from_ptr(ptr).to_string_lossy().into_owned();
        llama_cpp_sys_2::aura_llama_clear_error();
        if message.is_empty() {
            None
        } else {
            Some(message)
        }
    }
}
