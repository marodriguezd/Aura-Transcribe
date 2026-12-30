#!/usr/bin/env python3
"""Verify that a packaged APK or AAB carries the complete license & notice set.

Why this exists (2026-10 licensing audit): the published v1.0.0 artifacts
(Aura_Transcribe_v1.0.0.apk/.aab) shipped the GGUF and its
``MODEL_LICENSE.md`` but **no** ``MODEL_NOTICE.md``, no MIT ``LICENSE``, no
``THIRD_PARTY_NOTICES.md`` and none of the ``licenses/`` texts. This script
opens the produced archive and requires every license/notice document at its
exact delivery path, byte-identical to the repository source.

Delivery paths:

* APK: base-module assets, i.e. ``assets/…``.
* AAB: the base module's assets live under ``base/assets/…``.

Required set (identical for both artifacts): ``LICENSE`` (MIT),
``THIRD_PARTY_NOTICES.md``, every text in ``licenses/`` (the verbatim
upstream agreements and notices) and the model documents
(``MODEL_LICENSE.md`` and ``MODEL_NOTICE.md``) that describe the separately
licensed model the app downloads or imports at runtime. The GGUF itself is
never packaged into the app.

Exit codes: 0 = verified, 1 = verification failed, 2 = usage error.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import posixpath
import sys
import zipfile

CHUNK = 1024 * 1024

# The full set of third-party license texts that must travel with the app.
# Mirrors scripts/check_license_docs.py; kept explicit so deleting a text from
# BOTH the repository and the artifact is still a visible, reviewed change.
LICENSE_TEXTS = (
    "UPSTREAM-MIT.txt",
    "transcribe-cpp-MIT.txt",
    "ggml-MIT.txt",
    "crispasr-MIT.txt",
    "handy-MIT.txt",
    "miniz-MIT.txt",
    "Apache-2.0.txt",
    "okhttp-NOTICE.txt",
    "LLVM-exception.txt",
    "libc++-NOTICE.txt",
    "OpenMDW-1.1.txt",
    "CC-BY-4.0.txt",
    "OFL-1.1.txt",
    "Inter-OFL-1.1.txt",
)

APP_DOCUMENTS = ("LICENSE", "THIRD_PARTY_NOTICES.md")
MODEL_DOCUMENTS = ("MODEL_LICENSE.md", "MODEL_NOTICE.md")


class UsageError(SystemExit):
    pass


def fail(message: str) -> None:
    print(f"NOTICE CHECK FAILED: {message}", file=sys.stderr)
    raise SystemExit(1)


def read_bytes(root: str, rel: str) -> bytes:
    path = os.path.join(root, rel)
    if not os.path.isfile(path):
        fail(
            f"required source document is missing: {rel}. The gate cannot verify an "
            "archive without its source of truth."
        )
    with open(path, "rb") as handle:
        return handle.read()


def sha256_of(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def expected_entries(kind: str) -> list[tuple[str, str]]:
    """`(archive path, source path)` pairs the artifact must carry."""
    prefix = "assets/" if kind == "apk" else "base/assets/"

    pairs: list[tuple[str, str]] = []
    for rel in APP_DOCUMENTS + MODEL_DOCUMENTS:
        pairs.append((prefix + rel, rel))
    for name in LICENSE_TEXTS:
        pairs.append((prefix + "licenses/" + name, "licenses/" + name))
    return pairs


def check_license_dir_is_fully_listed(root: str) -> None:
    """The explicit LICENSE_TEXTS list must cover licenses/ exactly (drift guard)."""
    directory = os.path.join(root, "licenses")
    if not os.path.isdir(directory):
        fail("licenses/ directory is missing from the repository root")
    present = sorted(
        name
        for name in os.listdir(directory)
        if os.path.isfile(os.path.join(directory, name)) and not name.startswith(".")
    )
    missing = [name for name in present if name not in LICENSE_TEXTS]
    if missing:
        fail(
            f"licenses/ contains {missing} which the verifier does not require; add "
            "them to LICENSE_TEXTS (and THIRD_PARTY_NOTICES.md) in the same change"
        )
    absent = [name for name in LICENSE_TEXTS if name not in present]
    if absent:
        fail(f"LICENSE_TEXTS lists {absent} but licenses/ does not contain them")


def verify(kind: str, archive_path: str, root: str) -> int:
    if kind not in ("apk", "aab"):
        fail(f"unknown artifact kind {kind!r}")
    if not os.path.isfile(archive_path):
        print(f"FAIL: {archive_path} does not exist", file=sys.stderr)
        return 1

    check_license_dir_is_fully_listed(root)
    expected = expected_entries(kind)

    try:
        archive = zipfile.ZipFile(archive_path)
    except (zipfile.BadZipFile, OSError) as error:
        print(f"FAIL: {archive_path} is not a readable zip: {error}", file=sys.stderr)
        return 1

    failures: list[str] = []
    try:
        with archive:
            entries = [info for info in archive.infolist() if not info.is_dir()]
            names = {info.filename for info in entries}
            for entry_path, source_rel in expected:
                source = read_bytes(root, source_rel)
                if entry_path not in names:
                    # Same basename elsewhere in the archive is a misplaced copy,
                    # which is a delivery failure, not an absent document.
                    strays = [
                        info.filename
                        for info in entries
                        if posixpath.basename(info.filename) == posixpath.basename(entry_path)
                    ]
                    if strays:
                        failures.append(
                            f"{kind.upper()} places {source_rel} at "
                            f"{', '.join(strays)}, but the only valid delivery path is "
                            f"{entry_path}"
                        )
                    else:
                        failures.append(f"{kind.upper()} does not contain {entry_path}")
                    continue

                info = archive.getinfo(entry_path)
                if info.file_size != len(source):
                    failures.append(
                        f"{kind.upper()} packages {entry_path} at {info.file_size} bytes "
                        f"but the source document is {len(source)} bytes (truncated or stale)"
                    )
                    continue
                try:
                    packaged = archive.read(entry_path)
                except (
                    zipfile.BadZipFile,
                    zipfile.LargeZipFile,
                    OSError,
                    EOFError,
                    ValueError,
                    RuntimeError,
                ) as error:
                    # Fail closed with a diagnosis: a corrupt entry must not
                    # escape as an uncaught traceback or pass silently.
                    failures.append(
                        f"{kind.upper()} entry {entry_path} could not be read to "
                        f"completion: {type(error).__name__}: {error}"
                    )
                    continue
                if sha256_of(packaged) != sha256_of(source):
                    failures.append(
                        f"{kind.upper()} packages {entry_path} with content that is not "
                        f"byte-identical to {source_rel} (stale or edited copy)"
                    )
                    continue
                print(
                    f"  {kind.upper()} {os.path.basename(archive_path)}: OK {entry_path} "
                    f"({len(packaged)} bytes, exact copy of {source_rel})"
                )
    except (
        zipfile.BadZipFile,
        zipfile.LargeZipFile,
        OSError,
        EOFError,
        ValueError,
        RuntimeError,
    ) as error:
        print(
            f"FAIL: {archive_path} could not be read to completion: "
            f"{type(error).__name__}: {error}",
            file=sys.stderr,
        )
        return 1

    if failures:
        for failure in failures:
            print(f"FAIL: {failure}", file=sys.stderr)
        return 1
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--kind", choices=("apk", "aab"), required=True)
    parser.add_argument("--archive", required=True)
    parser.add_argument(
        "--root",
        default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
        help="repository root holding LICENSE, THIRD_PARTY_NOTICES.md, licenses/",
    )
    args = parser.parse_args()
    return verify(args.kind, args.archive, args.root)


if __name__ == "__main__":
    sys.exit(main())
