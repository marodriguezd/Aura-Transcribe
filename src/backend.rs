//! Hardware backend selection for the ASR engine (P7 GPU spike).
//!
//! The `hardware_backend` marker file predates this module, but until now
//! nothing consumed it: the Models screen normalizes it to `"cpu"` ("the
//! engine implements only the CPU backend") and the engine only logged it.
//! This module is the first consumer, and it keeps the contract the marker
//! implies:
//!
//! - `"cpu"` — or a missing/unrecognized value — is the default and always
//!   works. It loads with an explicit strict-CPU request (see
//!   [`load_cpu`] for why that is not `Model::load`'s Auto, and why the
//!   distinction changes nothing in today's CPU-only builds).
//! - `"vulkan"` is a *request*, never a promise. If the build has no Vulkan
//!   backend compiled in, no Vulkan device is available, the Vulkan load
//!   fails, or the model silently binds to a CPU device anyway, the engine
//!   degrades to CPU and says so in the log.
//! - Degradation is one-way and permanent for the process, mirroring the
//!   subtitle pipeline's stream degradation: once Vulkan has failed, later
//!   loads in the same process go straight to CPU instead of re-probing a
//!   driver that already failed once.
//!
//! The Vulkan backend itself is compiled in only with the root crate's
//! `vulkan` Cargo feature (which forwards to `transcribe-cpp/vulkan` ->
//! `TRANSCRIBE_VULKAN=ON`). Without the feature, `backend_available` is
//! false and a `"vulkan"` marker degrades on the first probe — so a build
//! without the feature behaves exactly like the CPU-only builds before it,
//! whatever the marker says.

use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};

/// The compute backend the engine was asked to use.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum AsrBackend {
    Cpu,
    Vulkan,
}

impl AsrBackend {
    /// Parse the `hardware_backend` marker value. Anything that is not an
    /// explicit `vulkan` (case-insensitive, surrounding whitespace ignored)
    /// is CPU: the marker is user-writable state, so unknown values must
    /// fall back to the safe default instead of failing the load.
    pub fn parse(raw: Option<&str>) -> AsrBackend {
        match raw.map(|s| s.trim().to_ascii_lowercase()).as_deref() {
            Some("vulkan") => AsrBackend::Vulkan,
            _ => AsrBackend::Cpu,
        }
    }

    pub fn name(self) -> &'static str {
        match self {
            AsrBackend::Cpu => "cpu",
            AsrBackend::Vulkan => "vulkan",
        }
    }
}

/// One-way latch: set the first time a Vulkan request cannot be honored.
static VULKAN_DEGRADED: AtomicBool = AtomicBool::new(false);

/// Whether a Vulkan request has already failed in this process. Once true,
/// [`load_model`] never probes Vulkan again (one-way degradation).
pub fn vulkan_degraded() -> bool {
    VULKAN_DEGRADED.load(Ordering::Relaxed)
}

fn degrade_vulkan(reason: &str) {
    if !VULKAN_DEGRADED.swap(true, Ordering::Relaxed) {
        log::warn!("engine: Vulkan backend degraded to CPU for this process: {reason}");
    }
}

/// A loaded model plus the backend it actually bound to, which can differ
/// from the request when a Vulkan request degraded.
pub struct LoadedModel {
    pub model: transcribe_cpp::Model,
    pub effective: AsrBackend,
}

/// Load `path` on the requested backend, degrading to CPU as described in
/// the module docs. Errors only when the CPU load itself fails — the same
/// failure the engine has always surfaced for a bad model file.
pub fn load_model(path: &Path, requested: AsrBackend) -> Result<LoadedModel, String> {
    match requested {
        AsrBackend::Cpu => Ok(LoadedModel {
            model: load_cpu(path)?,
            effective: AsrBackend::Cpu,
        }),
        AsrBackend::Vulkan => load_vulkan_or_cpu(path),
    }
}

fn load_cpu(path: &Path) -> Result<transcribe_cpp::Model, String> {
    // Explicit Cpu, not Model::load's Auto: in a build with the Vulkan
    // backend compiled in, Auto resolves to the Vulkan device (verified
    // on host during the spike), which would silently change what "cpu"
    // means the day the feature ships. Strict Cpu is the determinism
    // choice and resolves to the same device Auto picks in the CPU-only
    // builds that exist today, so pinning it changes no current behavior.
    let options = transcribe_cpp::ModelOptions {
        backend: transcribe_cpp::Backend::Cpu,
        ..Default::default()
    };
    transcribe_cpp::Model::load_with(path, &options).map_err(|e| e.to_string())
}

/// Whether a loaded model actually landed on a Vulkan device. Two
/// witnesses, either is enough: the compute device's kind, or the bound
/// backend's name — which is the ggml registration name ("Vulkan0"),
/// not the plain "vulkan" the C header's examples suggest, so a strict
/// equality check would report a false fallback (also verified during
/// the spike).
fn bound_to_vulkan(model: &transcribe_cpp::Model) -> bool {
    if let Ok(device) = model.device() {
        return device.kind.eq_ignore_ascii_case("vulkan");
    }
    model.backend().to_ascii_lowercase().starts_with("vulkan")
}

fn load_vulkan_or_cpu(path: &Path) -> Result<LoadedModel, String> {
    if vulkan_degraded() {
        return Ok(LoadedModel {
            model: load_cpu(path)?,
            effective: AsrBackend::Cpu,
        });
    }
    if !transcribe_cpp::backend_available(transcribe_cpp::Backend::Vulkan) {
        degrade_vulkan(
            "no Vulkan device is registered (backend not compiled in, or no Vulkan driver/device on this system)",
        );
        return Ok(LoadedModel {
            model: load_cpu(path)?,
            effective: AsrBackend::Cpu,
        });
    }
    let options = transcribe_cpp::ModelOptions {
        backend: transcribe_cpp::Backend::Vulkan,
        ..Default::default()
    };
    match transcribe_cpp::Model::load_with(path, &options) {
        Ok(model) => {
            if bound_to_vulkan(&model) {
                log::info!("engine: model bound to the Vulkan backend");
                Ok(LoadedModel {
                    model,
                    effective: AsrBackend::Vulkan,
                })
            } else {
                // The library accepted the request but placed the model on
                // another device: honor the outcome, latch the degradation
                // so later loads skip the probe, keep the loaded model.
                let bound = model.backend();
                degrade_vulkan(&format!("model bound to '{bound}' after a Vulkan request"));
                Ok(LoadedModel {
                    model,
                    effective: AsrBackend::Cpu,
                })
            }
        }
        Err(e) => {
            degrade_vulkan(&format!("Vulkan model load failed: {e}"));
            Ok(LoadedModel {
                model: load_cpu(path)?,
                effective: AsrBackend::Cpu,
            })
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_defaults_to_cpu() {
        assert_eq!(AsrBackend::parse(None), AsrBackend::Cpu);
        assert_eq!(AsrBackend::parse(Some("")), AsrBackend::Cpu);
        assert_eq!(AsrBackend::parse(Some("cpu")), AsrBackend::Cpu);
        assert_eq!(AsrBackend::parse(Some("npu")), AsrBackend::Cpu);
        assert_eq!(AsrBackend::parse(Some("vulkan2")), AsrBackend::Cpu);
    }

    #[test]
    fn parse_accepts_vulkan_case_and_whitespace_insensitively() {
        assert_eq!(AsrBackend::parse(Some("vulkan")), AsrBackend::Vulkan);
        assert_eq!(AsrBackend::parse(Some("Vulkan")), AsrBackend::Vulkan);
        assert_eq!(AsrBackend::parse(Some("  VULKAN \n")), AsrBackend::Vulkan);
    }

    #[test]
    fn cpu_load_of_a_missing_model_is_the_classic_error() {
        // The CPU path must fail exactly like Model::load always has: the
        // caller (Engine::load) checks the file exists first, so reaching
        // the loader with a missing path is a plain load error, never a
        // panic and never a silent success.
        let result = load_model(Path::new("/nonexistent/model.gguf"), AsrBackend::Cpu);
        assert!(result.is_err());
    }

    #[test]
    fn degradation_latch_is_one_way() {
        // Only this test touches the latch: it is process-global and tests
        // share the process, so no other test may depend on its state.
        assert!(!vulkan_degraded());
        degrade_vulkan("test");
        assert!(vulkan_degraded());
        degrade_vulkan("test again");
        assert!(vulkan_degraded());
    }
}
