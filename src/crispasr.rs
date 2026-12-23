//! CrispASR — the second ASR runtime behind [`crate::engine::Engine`]
//! (migration piece M1).
//!
//! CrispASR is a C++ ASR library (CrispStrobe/CrispASR, MIT) consumed
//! through its session C ABI (`third_party/crispasr/include/
//! crispasr_session.h`, vendored from the pinned v0.8.61 release). It
//! exists in this build for exactly one reason: the Cohere Transcribe
//! 2 Nano GGUF only behaves on CrispASR — on transcribe-cpp it loops
//! hallucinated text over pure silence, on CrispASR it emits nothing
//! (measured on desktop and on the A059 in the model spike). The
//! libraries are compiled from the pinned source by
//! `scripts/build_crispasr.sh` during the native build; the official
//! prebuilt libraries are 4 KB-aligned and cannot pass the project's
//! 16 KB alignment gate.
//!
//! Dispatch is by capability, never by file name (the Handy study's
//! CapabilityProbe pattern): the engine asks the GGUF which backend
//! serves it — through CrispASR's own
//! `crispasr_detect_backend_from_gguf`, which reads the GGUF's
//! `general.architecture` and returns the *backend name* the library
//! maps it to — and routes exactly the backends in [`CRISP_BACKENDS`]
//! here. Everything else stays on
//! transcribe-cpp, including the `parakeet` files: CrispASR claims
//! that architecture but cannot load the transcribe.cpp-schema GGUFs
//! this app ships (production Parakeet v3 and the 110M tier both
//! refuse with "transcribe.cpp schema is not supported"), so the
//! allowlist is explicit and starts with the one backend this piece
//! adds.
//!
//! Failure isolation (Handy study B.2: the engine must never kill the
//! app): a failed transcription destroys and recreates the whole
//! session before a single retry, and a second consecutive failure
//! latches [`degraded`] for the process — the engine then falls back
//! to the installed Parakeet model on the next load instead of
//! re-entering a runtime that just failed twice. A native *crash*
//! inside the library cannot be caught in-process (the app is one
//! process by contract, AGENTS §2); the session discipline above is
//! the seam that keeps every *reported* failure recoverable.

use std::os::raw::c_void;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};

/// The CrispASR *backend names* this build serves through CrispASR,
/// exactly as `crispasr_detect_backend_from_gguf` returns them: the
/// library reads the GGUF's `general.architecture` and maps it to a
/// backend name through its own table (pinned source, CrispASR
/// v0.8.61 commit `1c8cfaab`: `src/core/arch_backend_map.h` —
/// `"cohere-transcribe-v2"` maps to `"cohere_v2"`). These are backend
/// names, NOT architecture strings: the first version of this list
/// held the architecture string, the detector's answer never matched,
/// and the Nano fell through to transcribe-cpp, which cannot load it
/// (device finding, 2026-12-23). A CrispASR bump must re-check the
/// map before this list is trusted again. Starts with the Cohere
/// Transcribe v2 family (the Nano); extending it is a deliberate
/// change, gated on the new backend's GGUF schema actually loading in
/// CrispASR (see the module docs).
pub const CRISP_BACKENDS: &[&str] = &["cohere_v2"];

/// Which runtime serves a model.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Runtime {
    TranscribeCpp,
    CrispAsr,
}

/// Route one announced backend name. Pure, so the allowlist contract
/// is testable without a model or the native library.
pub fn route_for_backend(backend: &str) -> Runtime {
    if CRISP_BACKENDS.contains(&backend) {
        Runtime::CrispAsr
    } else {
        Runtime::TranscribeCpp
    }
}

/// Route the model at `path` by the backend its GGUF announces. An
/// unreadable or unannounced file stays on transcribe-cpp, the
/// runtime every model shipped with before this piece.
pub fn route_for_model(path: &Path) -> Runtime {
    match native::detect_backend(path) {
        Some(name) => route_for_backend(&name),
        None => Runtime::TranscribeCpp,
    }
}

/// One-way latch: set when a CrispASR session fails twice in a row.
/// The engine consults it at load time and falls back to the
/// installed Parakeet model rather than re-entering CrispASR —
/// one-way for the process, like the Vulkan degradation latch in
/// `backend.rs`.
static DEGRADED: AtomicBool = AtomicBool::new(false);

/// Whether CrispASR has degraded in this process (see [`DEGRADED`]).
pub fn degraded() -> bool {
    DEGRADED.load(Ordering::Relaxed)
}

fn latch_degraded() {
    if !DEGRADED.swap(true, Ordering::Relaxed) {
        log::error!(
            "crispasr: two consecutive native failures; degrading to the \
             transcribe-cpp runtime for this process"
        );
    }
}

/// What to do after one native transcription failure.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum FailureAction {
    /// Destroy and recreate the session, then retry the run once.
    RecreateAndRetry,
    /// Second consecutive failure: latch the degradation and report.
    Degrade,
}

/// The consecutive-failure policy of one session, split from the FFI
/// so it is testable without the native library. A success clears the
/// count: only *consecutive* failures degrade.
#[derive(Default)]
pub struct FailurePolicy {
    consecutive: u32,
}

impl FailurePolicy {
    pub fn on_success(&mut self) {
        self.consecutive = 0;
    }

    pub fn on_failure(&mut self) -> FailureAction {
        self.consecutive += 1;
        if self.consecutive >= 2 {
            FailureAction::Degrade
        } else {
            FailureAction::RecreateAndRetry
        }
    }
}

const DEGRADED_ERROR: &str = "the Cohere engine failed twice in a row; \
     restart the app to retry it (dictation continues on the Parakeet \
     engine when it is installed)";

/// One open CrispASR session. Used only under the engine's mutex, like
/// the transcribe-cpp session it sits beside.
pub struct Session {
    raw: *mut c_void,
    model_path: PathBuf,
    threads: i32,
    policy: FailurePolicy,
}

// SAFETY: the raw session pointer never leaves this module, and the
// session is only ever used while holding the engine's global mutex
// (the same discipline as the transcribe-cpp session in `Engine`).
unsafe impl Send for Session {}

impl Session {
    pub fn open(model_path: &Path, threads: i32) -> Result<Session, String> {
        let raw = native::open(model_path, threads)?;
        Ok(Session {
            raw,
            model_path: model_path.to_path_buf(),
            threads,
            policy: FailurePolicy::default(),
        })
    }

    /// Transcribe one batch piece. `language` is the engine's
    /// resolved hint (a pinned or forced tag); `None` lets the model
    /// auto-detect, which the Cohere engine does natively. A native
    /// failure (NULL result) destroys and recreates the session and
    /// retries the piece exactly once; a second consecutive failure
    /// latches the process degradation and reports an error.
    pub fn transcribe(
        &mut self,
        samples: &[f32],
        language: Option<&str>,
    ) -> Result<String, String> {
        if samples.is_empty() {
            return Ok(String::new());
        }
        if let Some(text) = native::transcribe(self.raw, samples, language) {
            self.policy.on_success();
            return Ok(text);
        }
        match self.policy.on_failure() {
            FailureAction::RecreateAndRetry => {
                log::warn!(
                    "crispasr: transcription failed; recreating the session and retrying once"
                );
                self.reopen()?;
                match native::transcribe(self.raw, samples, language) {
                    Some(text) => {
                        self.policy.on_success();
                        Ok(text)
                    }
                    None => {
                        self.policy.on_failure();
                        latch_degraded();
                        Err(DEGRADED_ERROR.to_string())
                    }
                }
            }
            FailureAction::Degrade => {
                latch_degraded();
                Err(DEGRADED_ERROR.to_string())
            }
        }
    }

    /// Destroy the current session and open a fresh one on the same
    /// model — the recovery half of the failure policy.
    fn reopen(&mut self) -> Result<(), String> {
        if !self.raw.is_null() {
            native::close(self.raw);
            self.raw = std::ptr::null_mut();
        }
        self.raw = native::open(&self.model_path, self.threads)?;
        Ok(())
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        if !self.raw.is_null() {
            native::close(self.raw);
        }
    }
}

#[cfg(target_os = "android")]
mod native {
    use super::{Path, c_void};
    use std::ffi::{CStr, CString};
    use std::os::raw::{c_char, c_float, c_int};

    // The session ABI subset this piece consumes, transcribed from the
    // vendored `crispasr_session.h` (v0.8.61). The opaque types are
    // erased to `c_void`: the pointers never leave this module.
    unsafe extern "C" {
        fn crispasr_session_open(model_path: *const c_char, n_threads: c_int) -> *mut c_void;
        fn crispasr_session_close(session: *mut c_void);
        fn crispasr_session_transcribe(
            session: *mut c_void,
            pcm: *const c_float,
            n_samples: c_int,
        ) -> *mut c_void;
        fn crispasr_session_transcribe_lang(
            session: *mut c_void,
            pcm: *const c_float,
            n_samples: c_int,
            language: *const c_char,
        ) -> *mut c_void;
        fn crispasr_session_result_n_segments(result: *mut c_void) -> c_int;
        fn crispasr_session_result_segment_text(result: *mut c_void, index: c_int)
        -> *const c_char;
        fn crispasr_session_result_free(result: *mut c_void);
        fn crispasr_detect_backend_from_gguf(
            path: *const c_char,
            out_name: *mut c_char,
            out_cap: c_int,
        ) -> c_int;
    }

    fn path_cstring(path: &Path) -> Result<CString, String> {
        CString::new(path.as_os_str().to_string_lossy().into_owned())
            .map_err(|_| format!("model path is not a valid C string: {}", path.display()))
    }

    pub fn open(model_path: &Path, threads: i32) -> Result<*mut c_void, String> {
        let c_path = path_cstring(model_path)?;
        // SAFETY: `c_path` outlives the call; the session owns its own
        // copy of the path. A NULL return is the library's load error.
        let raw = unsafe { crispasr_session_open(c_path.as_ptr(), threads) };
        if raw.is_null() {
            return Err(format!(
                "CrispASR could not load the model: {}",
                model_path.display()
            ));
        }
        Ok(raw)
    }

    pub fn close(raw: *mut c_void) {
        // SAFETY: `raw` came from `crispasr_session_open` and is closed
        // exactly once (the wrapper nulls its pointer after closing).
        unsafe { crispasr_session_close(raw) }
    }

    /// One transcription attempt. `None` is the library's failure
    /// channel (NULL result); the caller owns the retry policy.
    pub fn transcribe(raw: *mut c_void, samples: &[f32], language: Option<&str>) -> Option<String> {
        let n = c_int::try_from(samples.len()).ok()?;
        let lang = match language {
            Some(tag) => Some(CString::new(tag).ok()?),
            None => None,
        };
        // SAFETY: `raw` is a live session (the wrapper guarantees it),
        // `samples` is a valid slice for the call, and the language
        // string outlives it. The result is ours to free exactly once.
        let result = unsafe {
            match &lang {
                Some(tag) => {
                    crispasr_session_transcribe_lang(raw, samples.as_ptr(), n, tag.as_ptr())
                }
                None => crispasr_session_transcribe(raw, samples.as_ptr(), n),
            }
        };
        if result.is_null() {
            return None;
        }
        // Segment texts concatenate verbatim, exactly as the session
        // API's own consumers (and the spike's device runner) join
        // them; spacing cleanup is the pipeline's later stages' job.
        let mut text = String::new();
        // SAFETY: `result` is a live result handle until freed below.
        let segments = unsafe { crispasr_session_result_n_segments(result) };
        for i in 0..segments {
            // SAFETY: `i` is in range per the count just read; the
            // returned pointer is valid until the result is freed.
            let ptr = unsafe { crispasr_session_result_segment_text(result, i) };
            if !ptr.is_null() {
                // SAFETY: the library returns NUL-terminated UTF-8.
                let segment = unsafe { CStr::from_ptr(ptr) };
                text.push_str(&segment.to_string_lossy());
            }
        }
        // SAFETY: `result` was produced by this session and is freed
        // exactly once, here.
        unsafe { crispasr_session_result_free(result) };
        Some(text)
    }

    /// The backend name the GGUF at `path` announces, via the
    /// library's own probe. `None` on any probe error (unreadable
    /// GGUF, no architecture key, non-string value).
    pub fn detect_backend(path: &Path) -> Option<String> {
        let c_path = path_cstring(path).ok()?;
        let mut buf = [0u8; 128];
        // SAFETY: the buffer is writable for its full length and the
        // library NUL-terminates within it or fails with a negative
        // code (a too-small buffer is an error, never a truncation).
        let written = unsafe {
            crispasr_detect_backend_from_gguf(
                c_path.as_ptr(),
                buf.as_mut_ptr() as *mut c_char,
                buf.len() as c_int,
            )
        };
        if written < 0 {
            return None;
        }
        let end = buf.iter().position(|&b| b == 0).unwrap_or(buf.len());
        Some(String::from_utf8_lossy(&buf[..end]).into_owned())
    }
}

#[cfg(not(target_os = "android"))]
mod native {
    use super::{Path, c_void};

    pub fn open(model_path: &Path, _threads: i32) -> Result<*mut c_void, String> {
        Err(format!(
            "the CrispASR runtime is only linked into Android builds: {}",
            model_path.display()
        ))
    }

    pub fn close(_raw: *mut c_void) {}

    pub fn transcribe(
        _raw: *mut c_void,
        _samples: &[f32],
        _language: Option<&str>,
    ) -> Option<String> {
        None
    }

    pub fn detect_backend(_path: &Path) -> Option<String> {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_the_cohere_v2_backend_routes_to_crispasr() {
        // The detector's real outputs, per the pinned CrispASR source
        // (v0.8.61, commit 1c8cfaab, src/core/arch_backend_map.h): the
        // Nano's GGUF announces architecture "cohere-transcribe-v2"
        // and the detector returns the backend name "cohere_v2".
        assert_eq!(route_for_backend("cohere_v2"), Runtime::CrispAsr);
        // The architecture string itself is NOT a backend name: if it
        // ever reaches the router, the route must miss — this is the
        // exact mismatch that kept the Nano off CrispASR until the
        // 2026-12-23 device finding.
        assert_eq!(
            route_for_backend("cohere-transcribe-v2"),
            Runtime::TranscribeCpp
        );
        // The v1 Cohere backend name stays unadmitted on purpose: the
        // catalogue's only Cohere artifact is the v2 Nano, and the
        // allowlist grows deliberately (see CRISP_BACKENDS).
        assert_eq!(route_for_backend("cohere"), Runtime::TranscribeCpp);
        // CrispASR claims `parakeet` but cannot load the
        // transcribe.cpp-schema GGUFs this app ships — it must stay on
        // transcribe-cpp (the D-M1 = B dispatch contract).
        assert_eq!(route_for_backend("parakeet"), Runtime::TranscribeCpp);
        assert_eq!(route_for_backend("whisper"), Runtime::TranscribeCpp);
        assert_eq!(route_for_backend("nemotron"), Runtime::TranscribeCpp);
        assert_eq!(route_for_backend(""), Runtime::TranscribeCpp);
        assert_eq!(route_for_backend("unknown"), Runtime::TranscribeCpp);
    }

    #[test]
    fn first_failure_recreates_the_second_consecutive_degrades() {
        let mut policy = FailurePolicy::default();
        assert_eq!(policy.on_failure(), FailureAction::RecreateAndRetry);
        assert_eq!(policy.on_failure(), FailureAction::Degrade);
        assert_eq!(policy.on_failure(), FailureAction::Degrade);
    }

    #[test]
    fn a_success_clears_the_consecutive_count() {
        let mut policy = FailurePolicy::default();
        assert_eq!(policy.on_failure(), FailureAction::RecreateAndRetry);
        policy.on_success();
        assert_eq!(policy.on_failure(), FailureAction::RecreateAndRetry);
        policy.on_success();
        assert_eq!(policy.on_failure(), FailureAction::RecreateAndRetry);
    }
}
