//! Hardware backend for the ASR engine: CPU only.
//!
//! The `hardware_backend` marker file predates this module; the Models
//! screen normalizes it to `"cpu"` ("the engine implements only the CPU
//! backend"). A P7 spike once added a Vulkan request path here, but the
//! shipped build never compiled it in — `cargoNdkBuild`
//! (app/build.gradle.kts) does not pass `--features vulkan` for this
//! crate, only for the separate LLM library — so the branch could never
//! activate in the APK and was removed with the spike (escoba D3).
//! What remains is the strict-CPU load the spike's CPU arm used.

use std::path::Path;

/// Load `path` on the CPU backend. Errors only when the load itself
/// fails — the same failure the engine has always surfaced for a bad
/// model file.
pub fn load_model(path: &Path) -> Result<transcribe_cpp::Model, String> {
    // Explicit Cpu, not Model::load's Auto: the device choice is pinned
    // in code instead of delegated to the library's heuristic, so what
    // "cpu" means here cannot drift with a transcribe-cpp upgrade.
    let options = transcribe_cpp::ModelOptions {
        backend: transcribe_cpp::Backend::Cpu,
        ..Default::default()
    };
    transcribe_cpp::Model::load_with(path, &options).map_err(|e| e.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cpu_load_of_a_missing_model_is_the_classic_error() {
        // The caller (Engine::load) checks the file exists first, so
        // reaching the loader with a missing path is a plain load
        // error, never a panic and never a silent success.
        let result = load_model(Path::new("/nonexistent/model.gguf"));
        assert!(result.is_err());
    }
}
