use std::env;
use std::fs;
use std::path::PathBuf;

fn main() {
    println!("cargo:rerun-if-changed=build.rs");
    println!("cargo:rerun-if-changed=exports.map");

    let target_os = env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    if target_os == "android" {
        let out = PathBuf::from(env::var("OUT_DIR").expect("OUT_DIR not set"));
        // Bionic includes pthreads in libc; provide an empty archive in case
        // any CMake-built static library requests -lpthread.
        fs::write(out.join("libpthread.a"), b"!<arch>\n")
            .expect("failed to write empty libpthread.a");
        println!("cargo:rustc-link-search=native={}", out.display());
        println!("cargo:rustc-link-lib=dylib=c++_shared");
        println!("cargo:rustc-link-lib=dylib=log");

        // Enforce 16 KB ELF page-size alignment (Android 15+ / 17).
        println!("cargo:rustc-cdylib-link-arg=-Wl,-z,max-page-size=16384");

        // Isolate all ggml/llama symbols inside libaura_llm.so so they can never
        // collide with transcribe-cpp's copy of ggml in libandroid_transcribe_app.so.
        let manifest_dir =
            PathBuf::from(env::var("CARGO_MANIFEST_DIR").expect("CARGO_MANIFEST_DIR not set"));
        let exports_map = manifest_dir.join("exports.map");
        println!(
            "cargo:rustc-cdylib-link-arg=-Wl,--version-script={}",
            exports_map.display()
        );
    }
}
