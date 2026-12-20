# Vendored CrispASR ABI reference (M1)

`include/crispasr_session.h` is the session C ABI header of
[CrispASR](https://github.com/CrispStrobe/CrispASR) **v0.8.61**
(tag `v0.8.61`, commit `1c8cfaab997d4bec962faa0079798219f3af62b8`),
copied verbatim from the official release asset
`crispasr-android-arm64-v8a.tar.gz` (67,755,205 bytes, SHA-256
`c997cbeda2c15a338dba0c6c6b107c20ccc872d2879cc86422a7f7aac43aa3e9`).
`LICENSE` is the licence file shipped in that same asset (MIT).

The header is vendored as the auditable reference for the hand-written
Rust FFI in `src/crispasr.rs`; it is not compiled. The libraries
themselves are **not** vendored: `scripts/build_crispasr.sh` compiles
them from the pinned source during the build (the official prebuilt
libraries are 4 KB-aligned and cannot pass this project's 16 KB
alignment gate — see the M1 report). CrispASR is MIT-licensed; the
adoption is recorded in `THIRD_PARTY_NOTICES.md` §4.
