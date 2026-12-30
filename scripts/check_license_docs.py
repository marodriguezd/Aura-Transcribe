#!/usr/bin/env python3
"""Check license metadata and distributable notice copies for Aura Transcribe.

Policy encoded here:

* the application source code is **GPL-3.0-only** (root ``LICENSE`` carries
  the GPL-3.0 text), and every publication surface says so; the fork's
  upstream-derived parts remain **MIT**, with the upstream license text and
  copyright preserved verbatim in ``licenses/UPSTREAM-MIT.txt``;
* the Nemotron GGUF the app downloads is **OpenMDW-1.1**, never described as
  MIT, and its agreement plus the upstream ``NOTICE`` ship with the app;
* the Parakeet GGUF the app can download is **CC-BY-4.0**, with its verbatim
  license text shipped and attribution recorded in the model documents;
* both GGUF downloads are pinned to verified immutable Hugging Face revisions
  and reviewed SHA-256 values rather than ``resolve/main``;
* neither model is ever described as MIT;
* no audio fixture is distributed.

The gate is fail-closed: a missing file, a stale license declaration, a
contradictory model notice or a drifting asset copy aborts with exit status 1.
It only inspects static repository data; the resolved dependency inventories are
produced separately by ``scripts/report_cargo_licenses.py`` and the Gradle
license report.

Passing this gate proves that the documents are present, consistent and pinned.
It is not a legal determination and does not certify compatibility.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path

# Verified 2026-10-19 against the Hugging Face API: the repository head is this
# commit and the pinned artifact's LFS object id equals MODEL_SHA256 (the
# Q4_K_M file then; the Q8_0 file since the maintainer's 2026-12-28
# quantization bench, whose download the bench verified against the same
# revision's LFS object id). Pinning the URL to a
# commit means a later upstream push cannot silently change what this build
# downloads; the SHA-256 check then proves the bytes.
PINNED_GGUF_REVISION = "53ce288f69326b415aeef030cfcb02a08a8096dd"
MODEL_SHA256 = "b94545b313b3223fda7b2857a52681da813935c2127643d1e9ff0c23d988089c"
MODEL_REPO = "handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf"
PARAKEET_REVISION = "d8d8c32cb2017c57e5307767343e97870f8a7f53"
PARAKEET_SHA256 = "b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181"
PARAKEET_REPO = "handy-computer/parakeet-tdt-0.6b-v3-gguf"
CC_BY_TEXT_SHA256 = "9ba9550ad48438d0836ddab3da480b3b69ffa0aac7b7878b5a0039e7ab429411"
# The OpenMDW-1.1 agreement exactly as published in the pinned GGUF repository
# (`LICENSE`, 2619 bytes). Pinning the digest means a well-meaning "cleanup"
# of this file cannot silently ship a modified agreement.
OPENMDW_TEXT_SHA256 = "2ab44b68365473c112f5092211a38f231cb23e50de68b75a13369adbd76a74df"
# The upstream `NOTICE` (411 bytes) exactly as published in the pinned GGUF
# repository. OpenMDW-1.1 requires notices of origin to be retained, so the
# fenced block in MODEL_NOTICE.md is checked byte-for-byte (2026-10 audit:
# phrase checks alone would accept a subtly reworded notice).
UPSTREAM_NOTICE_SHA256 = "e6ffd58bf2373a13db1f59ed9d96399e49b6c97a3e88aca340c054ed55fa4bac"
# License texts copied verbatim from authoritative upstream sources, pinned for
# the same reason as the OpenMDW agreement:
#   * transcribe-cpp-MIT.txt  == LICENSE of the `transcribe-cpp` 0.1.3 crate
#     published on crates.io (checksum 4c3c4d61…cded);
#   * ggml-MIT.txt            == LICENSE of github.com/ggml-org/ggml.
#   * miniz-MIT.txt           == LICENSE of the miniz 3.1.1 release snapshot
#     vendored into `transcribe-cpp-sys` 0.1.3 (src/third_party/miniz) and
#     compiled into the shipped native library. Byte-identical to the license
#     traveling with that snapshot; content-identical to upstream's
#     richgel999/miniz 3.1.1 LICENSE (upstream uses CRLF line endings).
#   * okhttp-NOTICE.txt       == okhttp3/internal/publicsuffix/NOTICE inside
#     the okhttp 4.12.0 jar (MPL-2.0 attribution for the Public Suffix List
#     data; okhttp 5.x no longer carries that NOTICE file, but the PSL data
#     still ships in the Android artifact as assets/PublicSuffixDatabase.list,
#     so the attribution text is retained verbatim).
# A drift here would mean the app ships a rewritten third-party license.
NATIVE_LICENSE_TEXTS = {
    "transcribe-cpp-MIT.txt": (
        "86a53633b56f6b029d3cb42158bcc7aac0cdff898aceb13e83b93e368bbc4ac6"
    ),
    # crispasr-MIT.txt == LICENSE of the CrispASR v0.8.61 release asset
    # (crispasr-android-arm64-v8a.tar.gz, SHA-256 c997cbed…43aa3e9):
    # the ggml MIT grant plus the Silero Team copyright line for the
    # timestamp post-processing. CrispASR is compiled from its pinned
    # source by scripts/build_crispasr.sh (migration piece M1).
    "crispasr-MIT.txt": (
        "aa918fb53ff1948e12cdae8136e045210fb6db222a1f6f0c14bad48e6de2100e"
    ),
    # handy-MIT.txt == LICENSE of github.com/cjpais/Handy (Handy
    # Computer), copied from the study clone at da0efb5e: the
    # proximity correction and the filler/stutter cleanup are ports
    # of its code (migration pieces M6 and M9).
    "handy-MIT.txt": (
        "3564e8ec14055ed54f896e8660a62627ea4fc3a1b64f72b798593df00e1f4edc"
    ),
    "ggml-MIT.txt": (
        "94f29bbed6a22c35b992c5c6ebf0e7c92f13b836b90f36f461c9cf2f0f1d010d"
    ),
    "miniz-MIT.txt": (
        "6f20fa7672b00e2e975c291df737cf227addf3ad32e36fef3fe0f416e4664d3d"
    ),
    "okhttp-NOTICE.txt": (
        "8a9c58fbded5ea3474315e4a9824ca8b1486098a1a03e897e0b19419d5e1876a"
    ),
}

READMES = ["README.md"]
LICENSE_TEXTS = [
    "UPSTREAM-MIT.txt", "transcribe-cpp-MIT.txt", "crispasr-MIT.txt",
    "handy-MIT.txt",
    "ggml-MIT.txt", "miniz-MIT.txt",
    "Apache-2.0.txt", "okhttp-NOTICE.txt",
    "LLVM-exception.txt", "libc++-NOTICE.txt",
    "OpenMDW-1.1.txt", "CC-BY-4.0.txt",
    "OFL-1.1.txt", "Inter-OFL-1.1.txt",
]
GPL_BADGE = (
    "[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)"
)
# Phrases that must never describe the application code. (Downloadable
# models may be CC-BY-4.0; the application code is GPL-3.0-only, never
# CC-BY.)
FORBIDDEN_CLAIMS = (
    "CC-BY 4.0",
    "CC BY 4.0",
    "CC-BY-4.0",
    "creativecommons.org/licenses/by/4.0",
)
# Model documents may name Parakeet's CC-BY-4.0 terms, but never a GPL claim.
MODEL_FORBIDDEN_CLAIMS = (
    "GPL-3.0",
    "GPLv3",
    "GNU General Public License",
)


class LicenseError(SystemExit):
    pass


def fail(message: str) -> None:
    print(f"LICENSE CHECK FAILED: {message}", file=sys.stderr)
    raise SystemExit(1)


def normalize(text: str) -> str:
    """Collapse whitespace so phrase checks survive re-wrapping."""
    return re.sub(r"\s+", " ", text)


def read(root: Path, rel: str) -> str:
    path = root / rel
    if not path.is_file():
        fail(f"required file is missing: {rel}")
    return path.read_text(encoding="utf-8")


def read_bytes(root: Path, rel: str) -> bytes:
    path = root / rel
    if not path.is_file():
        fail(f"required file is missing: {rel}")
    return path.read_bytes()


def same_file(root: Path, first: str, second: str) -> None:
    if read_bytes(root, first) != read_bytes(root, second):
        fail(f"license/notices copy differs: {first} != {second}")


def cargo_license(root: Path, rel: str) -> str:
    match = re.search(r'(?m)^license\s*=\s*"([^"]+)"\s*$', read(root, rel))
    if not match:
        fail(f"{rel} does not declare a license expression")
    return match.group(1)


def require_phrase(where: str, haystack: str, phrase: str) -> None:
    if phrase not in haystack:
        fail(f"{where} is missing {phrase!r}")


def reject_forbidden(where: str, text: str, extra: tuple[str, ...] = (),
                     claims: tuple[str, ...] = FORBIDDEN_CLAIMS) -> None:
    flat = normalize(text)
    for claim in claims + extra:
        if claim in flat:
            fail(f"{where} still declares {claim!r}")


def check_application_license(root: Path) -> None:
    license_text = read(root, "LICENSE")
    require_phrase("LICENSE", license_text, "GNU GENERAL PUBLIC LICENSE")
    require_phrase("LICENSE", license_text, "Version 3, 29 June 2007")
    reject_forbidden("LICENSE", license_text, claims=("MIT License",))

    for rel in READMES:
        content = read(root, rel)
        require_phrase(rel, content, GPL_BADGE)
        reject_forbidden(rel, content)
        for link in ("THIRD_PARTY_NOTICES.md", "MODEL_LICENSE.md"):
            require_phrase(rel, content, link)

    if cargo_license(root, "Cargo.toml") != "GPL-3.0-only":
        fail('Cargo.toml must declare license = "GPL-3.0-only"')
    if cargo_license(root, "crates/aura-core/Cargo.toml") != "GPL-3.0-only":
        fail('crates/aura-core/Cargo.toml must declare license = "GPL-3.0-only"')

    about = read(root, "ABOUT.md")
    require_phrase("ABOUT.md", about, "GPL-3.0")
    reject_forbidden("ABOUT.md", about)


def check_model_documents(root: Path) -> None:
    model_license = read(root, "MODEL_LICENSE.md")
    require_phrase("MODEL_LICENSE.md", model_license, "OpenMDW-1.1")
    require_phrase("MODEL_LICENSE.md", model_license, "Model Materials")
    require_phrase(
        "MODEL_LICENSE.md",
        normalize(model_license),
        "If you distribute any portion of the Model Materials",
    )
    require_phrase("MODEL_LICENSE.md", model_license, MODEL_SHA256)
    require_phrase("MODEL_LICENSE.md", model_license, PINNED_GGUF_REVISION)
    # The model must never be presented as MIT, and the gate must catch a
    # regression to the CC-BY-4.0 claim this repository used to publish.
    require_phrase(
        "MODEL_LICENSE.md",
        normalize(model_license),
        "The model weights are not MIT-licensed",
    )
    reject_forbidden("MODEL_LICENSE.md", model_license, claims=MODEL_FORBIDDEN_CLAIMS)
    for phrase in ("Parakeet", PARAKEET_SHA256, PARAKEET_REVISION, "CC-BY-4.0"):
        require_phrase("MODEL_LICENSE.md", model_license, phrase)

    notice = normalize(read(root, "MODEL_NOTICE.md"))
    require_phrase(
        "MODEL_NOTICE.md", notice, "Modifications: handy-computer converted"
    )
    require_phrase("MODEL_NOTICE.md", notice, "24b151a")
    require_phrase("MODEL_NOTICE.md", notice, "not retrained or fine-tuned")
    require_phrase("MODEL_NOTICE.md", notice, PINNED_GGUF_REVISION)
    for phrase in ("Parakeet", PARAKEET_SHA256, PARAKEET_REVISION, "CC-BY-4.0", "NVIDIA"):
        require_phrase("MODEL_NOTICE.md", notice, phrase)

    # The reproduced upstream NOTICE must stay byte-identical to the file
    # published with the model, not merely similar in wording.
    notice_raw = read(root, "MODEL_NOTICE.md")
    block = re.search(r"```text\n(.*?)```", notice_raw, re.S)
    if not block:
        fail("MODEL_NOTICE.md has no ```text block reproducing the upstream NOTICE")
    notice_digest = hashlib.sha256(block.group(1).encode("utf-8")).hexdigest()
    if notice_digest != UPSTREAM_NOTICE_SHA256:
        fail(
            "the upstream NOTICE reproduced in MODEL_NOTICE.md is not the verbatim "
            f"upstream file: sha256 {notice_digest} != {UPSTREAM_NOTICE_SHA256}"
        )

    notices = read(root, "THIRD_PARTY_NOTICES.md")
    flat = normalize(notices)
    for phrase in ("OpenMDW-1.1", "MODEL_NOTICE.md", "separately licensed data asset"):
        require_phrase("THIRD_PARTY_NOTICES.md", flat, phrase)
    for name in LICENSE_TEXTS:
        require_phrase("THIRD_PARTY_NOTICES.md", notices, name)
    # The notices carry the license scope itself: GPL-3.0 for the fork's
    # code and the combined work, the upstream MIT grant preserved for the
    # upstream-derived parts.
    for phrase in ("GPL-3.0", "Copyright (c) 2025 Noah Mühl", "UPSTREAM-MIT.txt"):
        require_phrase("THIRD_PARTY_NOTICES.md", flat, phrase)
    reject_forbidden("THIRD_PARTY_NOTICES.md", notices, extra=("bench.wav", "FLEURS"),
                     claims=())

    # The agreement must be the upstream file, not a retyped paraphrase.
    agreement = read_bytes(root, "licenses/OpenMDW-1.1.txt")
    actual = hashlib.sha256(agreement).hexdigest()
    if actual != OPENMDW_TEXT_SHA256:
        fail(
            "licenses/OpenMDW-1.1.txt is not the verbatim upstream agreement: "
            f"sha256 {actual} != {OPENMDW_TEXT_SHA256}"
        )
    agreement_text = agreement.decode("utf-8")
    require_phrase(
        "licenses/OpenMDW-1.1.txt",
        agreement_text,
        "OpenMDW License Agreement, version 1.1 (OpenMDW-1.1)",
    )

    cc_by = read_bytes(root, "licenses/CC-BY-4.0.txt")
    actual = hashlib.sha256(cc_by).hexdigest()
    if actual != CC_BY_TEXT_SHA256:
        fail(
            "licenses/CC-BY-4.0.txt is not the verbatim upstream license: "
            f"sha256 {actual} != {CC_BY_TEXT_SHA256}"
        )
    require_phrase(
        "licenses/CC-BY-4.0.txt",
        cc_by.decode("utf-8"),
        "Attribution 4.0 International",
    )

    upstream_mit = read(root, "licenses/UPSTREAM-MIT.txt")
    require_phrase("licenses/UPSTREAM-MIT.txt", upstream_mit, "Copyright (c) 2025 Noah Mühl")
    require_phrase("licenses/UPSTREAM-MIT.txt", upstream_mit, "Permission is hereby granted")

    for name, expected in NATIVE_LICENSE_TEXTS.items():
        actual = hashlib.sha256(read_bytes(root, f"licenses/{name}")).hexdigest()
        if actual != expected:
            fail(
                f"licenses/{name} is not the verbatim upstream license text: "
                f"sha256 {actual} != {expected}"
            )

    llvm_exception = read(root, "licenses/LLVM-exception.txt")
    for phrase in (
        "Apache License",
        "Apache License v2.0 with LLVM Exceptions",
        "LLVM Exceptions to the Apache 2.0 License",
        "Version 2.0, January 2004",
    ):
        require_phrase("licenses/LLVM-exception.txt", llvm_exception, phrase)

    libcxx_notice = read(root, "licenses/libc++-NOTICE.txt")
    for phrase in (
        "The libc++ library is dual licensed",
        "University of Illinois/NCSA",
        "Copyright (c) 2009-2019 by the contributors listed in CREDITS.TXT",
        "Permission is hereby granted",
    ):
        require_phrase("licenses/libc++-NOTICE.txt", libcxx_notice, phrase)


def check_packaged_copies(root: Path) -> None:
    same_file(root, "LICENSE", "app/src/main/assets/LICENSE")
    same_file(root, "THIRD_PARTY_NOTICES.md", "app/src/main/assets/THIRD_PARTY_NOTICES.md")
    for name in LICENSE_TEXTS:
        same_file(root, f"licenses/{name}", f"app/src/main/assets/licenses/{name}")
    same_file(root, "MODEL_LICENSE.md", "app/src/main/assets/MODEL_LICENSE.md")
    same_file(root, "MODEL_NOTICE.md", "app/src/main/assets/MODEL_NOTICE.md")


def check_model_pin(root: Path) -> None:
    """The runtime download must come from an immutable revision, by hash."""
    # The GGUF is a separately licensed data asset, never part of the app:
    # v1.0.6 and earlier packaged it in the base module and in a
    # :model_assets install-time asset pack. Re-adding either one would put
    # 560 MB of model inside the artifact again.
    gradle = read(root, "app/build.gradle.kts")
    for bundled in ("model_assets", "builtin-model"):
        if bundled in gradle:
            fail(
                f"app/build.gradle.kts packages a bundled model again ({bundled}); "
                "the GGUF is a separately licensed download, not part of the artifact"
            )

    # The pins live in exactly one place: ModelDownloadCatalog, which
    # every in-app download (first run included) resolves through. The
    # gate watches that single source; a second copy in a UI class is
    # what this check used to police and must not come back.
    catalog = read(
        root, "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadCatalog.kt"
    )
    if f"{MODEL_REPO}/resolve/main" in catalog:
        fail(
            "ModelDownloadCatalog.kt still downloads the bundled model from "
            "resolve/main; pin it to a verified commit"
        )
    for revision in (PINNED_GGUF_REVISION, PARAKEET_REVISION):
        require_phrase("ModelDownloadCatalog.kt", catalog, "/resolve/" + revision)
    for checksum in (MODEL_SHA256, PARAKEET_SHA256):
        require_phrase("ModelDownloadCatalog.kt", catalog, checksum)


def check_absent_audio(root: Path) -> None:
    assets = root / "app/src/main/assets"
    if (assets / "bench.wav").exists():
        fail("app/src/main/assets/bench.wav must not be distributed")
    for pattern in ("*.wav", "*.mp3", "*.ogg", "*.m4a", "*.flac"):
        found = sorted(p.name for p in assets.rglob(pattern)) if assets.is_dir() else []
        if found:
            fail(f"audio fixture(s) must not be bundled in app assets: {found}")

    gradle = read(root, "app/build.gradle.kts")
    if "testImplementation(libs.json)" not in gradle:
        fail("org.json test dependency declaration changed; re-audit its license")
    if re.search(r"(?m)^\s*implementation\(libs\.json\)", gradle):
        fail("org.json must not be moved into the shipped runtime without re-audit")
    require_phrase(
        "app/build.gradle.kts", gradle, "com.github.jk1.dependency-license-report"
    )
    require_phrase("app/build.gradle.kts", gradle, "releaseRuntimeClasspath")


def run(root: Path) -> None:
    check_application_license(root)
    check_model_documents(root)
    check_packaged_copies(root)
    check_model_pin(root)
    check_absent_audio(root)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="repository root (default: the root that contains this script)",
    )
    args = parser.parse_args(argv)

    run(args.root.resolve())
    print("License metadata and packaged notice copies are consistent.")
    print("Scope: GPL-3.0 application code (upstream parts MIT, preserved) + OpenMDW-1.1 and CC-BY-4.0 models, all documented.")
    print(
        "Reminder: this check does not replace a complete resolved-dependency "
        "SBOM/license scan or a legal review."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
