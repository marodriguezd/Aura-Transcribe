#!/usr/bin/env python3
"""Negative tests for ``scripts/check_license_docs.py``.

Each test builds a throw-away copy of the repository's licensing surface, then
introduces exactly one defect and asserts that the gate fails with the
defect-specific message. The baseline test asserts the unmodified copy passes,
so a gate that simply always failed would not survive this suite.

Run with ``python3 scripts/test_check_license_docs.py`` (also part of CI).
"""
from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
GATE = REPO / "scripts" / "check_license_docs.py"

# The licensing surface the gate reads: documents, manifests and the files whose
# copies must stay byte-identical.
FILES = [
    "LICENSE",
    "README.md",
    "ABOUT.md",
    "Cargo.toml",
    "crates/aura-core/Cargo.toml",
    "crates/aura-llm/Cargo.toml",
    "THIRD_PARTY_NOTICES.md",
    "MODEL_LICENSE.md",
    "MODEL_NOTICE.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadCatalog.java",
    "app/src/main/assets/LICENSE",
    "app/src/main/assets/THIRD_PARTY_NOTICES.md",
    "app/src/main/assets/MODEL_LICENSE.md",
    "app/src/main/assets/MODEL_NOTICE.md",
]
DIRS = ["licenses", "app/src/main/assets/licenses"]
PIN = "53ce288f69326b415aeef030cfcb02a08a8096dd"
PARAKEET_PIN = "d8d8c32cb2017c57e5307767343e97870f8a7f53"
MODEL_SHA = "41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd"


def build_fixture(target: Path) -> Path:
    for rel in FILES:
        src = REPO / rel
        if not src.is_file():
            raise SystemExit(f"fixture source missing: {rel}")
        dst = target / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
    for rel in DIRS:
        shutil.copytree(REPO / rel, target / rel)
    return target


class GateTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = build_fixture(Path(self._tmp.name) / "repo")

    def tearDown(self) -> None:
        self._tmp.cleanup()

    # -- helpers ---------------------------------------------------------
    def run_gate(self) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [sys.executable, str(GATE), "--root", str(self.root)],
            capture_output=True,
            text=True,
        )

    def rewrite(self, rel: str, old: str, new: str) -> None:
        path = self.root / rel
        text = path.read_text(encoding="utf-8")
        self.assertIn(old, text, f"{rel} does not contain the expected fragment")
        path.write_text(text.replace(old, new), encoding="utf-8")

    def assert_rejected(self, expected: str) -> None:
        result = self.run_gate()
        self.assertEqual(
            result.returncode,
            1,
            f"gate should have failed but did not.\nstdout={result.stdout}",
        )
        self.assertIn(expected, result.stderr)

    def sync_copy(self, rel: str) -> None:
        source = {
            "app/src/main/assets/THIRD_PARTY_NOTICES.md": "THIRD_PARTY_NOTICES.md",
            "app/src/main/assets/LICENSE": "LICENSE",
            "app/src/main/assets/MODEL_LICENSE.md": "MODEL_LICENSE.md",
            "app/src/main/assets/MODEL_NOTICE.md": "MODEL_NOTICE.md",
        }[rel]
        shutil.copyfile(self.root / source, self.root / rel)

    # -- baseline --------------------------------------------------------
    def test_unmodified_tree_passes(self) -> None:
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("consistent", result.stdout)

    # -- application license --------------------------------------------
    def test_mit_root_license_rejected(self) -> None:
        (self.root / "LICENSE").write_text(
            "MIT License\n\nCopyright (c) 2025 Noah Mühl\n",
            encoding="utf-8",
        )
        self.sync_copy("app/src/main/assets/LICENSE")
        self.assert_rejected("LICENSE is missing 'GNU GENERAL PUBLIC LICENSE'")

    def test_missing_upstream_copyright_rejected(self) -> None:
        self.rewrite(
            "THIRD_PARTY_NOTICES.md",
            "Copyright (c) 2025 Noah Mühl",
            "Copyright (c) Someone Else",
        )
        self.sync_copy("app/src/main/assets/THIRD_PARTY_NOTICES.md")
        self.assert_rejected("THIRD_PARTY_NOTICES.md is missing 'Copyright (c) 2025 Noah")

    def test_cargo_license_mismatch_rejected(self) -> None:
        self.rewrite("Cargo.toml", 'license = "GPL-3.0-only"', 'license = "MIT"')
        self.assert_rejected("Cargo.toml must declare license = \"GPL-3.0-only\"")

    def test_core_cargo_license_mismatch_rejected(self) -> None:
        self.rewrite(
            "crates/aura-core/Cargo.toml", 'license = "GPL-3.0-only"', 'license = "Apache-2.0"'
        )
        self.assert_rejected("crates/aura-core/Cargo.toml must declare license")

    # -- publication surfaces -------------------------------------------
    def test_stale_badge_in_readme_rejected(self) -> None:
        self.rewrite(
            "README.md",
            "[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)",
            "[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)",
        )
        self.assert_rejected("README.md is missing '[![License: GPL v3]")

    def test_cc_by_claim_rejected(self) -> None:
        path = self.root / "README.md"
        path.write_text(
            path.read_text(encoding="utf-8") + "\nModel licensed under CC-BY 4.0.\n",
            encoding="utf-8",
        )
        self.assert_rejected("still declares 'CC-BY 4.0'")

    def test_about_without_gpl_rejected(self) -> None:
        self.rewrite("ABOUT.md", "GPL-3.0", "proprietary terms")
        self.assert_rejected("ABOUT.md is missing 'GPL-3.0'")

    # -- model documents -------------------------------------------------
    def test_model_claimed_as_mit_rejected(self) -> None:
        self.rewrite(
            "MODEL_LICENSE.md",
            "The model weights are not MIT-licensed.",
            "The model weights are MIT-licensed.",
        )
        self.sync_copy("app/src/main/assets/MODEL_LICENSE.md")
        self.assert_rejected("The model weights are not MIT-licensed")

    def test_model_license_without_pinned_revision_rejected(self) -> None:
        self.rewrite("MODEL_LICENSE.md", PIN, "main")
        self.sync_copy("app/src/main/assets/MODEL_LICENSE.md")
        self.assert_rejected("MODEL_LICENSE.md is missing '53ce288f")

    def test_model_notice_without_upstream_text_rejected(self) -> None:
        self.rewrite(
            "MODEL_NOTICE.md",
            "Modifications: handy-computer converted",
            "Modified by somebody",
        )
        self.sync_copy("app/src/main/assets/MODEL_NOTICE.md")
        self.assert_rejected("MODEL_NOTICE.md is missing 'Modifications: handy-computer")

    def test_drifted_model_notice_copy_rejected(self) -> None:
        with (self.root / "app/src/main/assets/MODEL_NOTICE.md").open(
            "a", encoding="utf-8"
        ) as handle:
            handle.write("\nlocal edit\n")
        self.assert_rejected("license/notices copy differs")

    def test_missing_model_notice_rejected(self) -> None:
        (self.root / "MODEL_NOTICE.md").unlink()
        self.assert_rejected("required file is missing: MODEL_NOTICE.md")

    def test_notices_without_license_texts_rejected(self) -> None:
        self.rewrite(
            "THIRD_PARTY_NOTICES.md", "libc++-NOTICE.txt", "some other file"
        )
        self.sync_copy("app/src/main/assets/THIRD_PARTY_NOTICES.md")
        self.assert_rejected("THIRD_PARTY_NOTICES.md is missing 'libc++-NOTICE.txt'")

    def test_notices_without_separate_model_scope_rejected(self) -> None:
        self.rewrite(
            "THIRD_PARTY_NOTICES.md",
            "separately licensed data asset",
            "ordinary component",
        )
        self.sync_copy("app/src/main/assets/THIRD_PARTY_NOTICES.md")
        self.assert_rejected("separately licensed data asset")

    def test_altered_openmdw_agreement_rejected(self) -> None:
        path = self.root / "licenses/OpenMDW-1.1.txt"
        path.write_text(
            path.read_text(encoding="utf-8").replace(
                "permission is hereby granted", "permission is NOT granted"
            ),
            encoding="utf-8",
        )
        shutil.copyfile(path, self.root / "app/src/main/assets/licenses/OpenMDW-1.1.txt")
        self.assert_rejected("is not the verbatim upstream agreement")

    def test_altered_upstream_notice_block_rejected(self) -> None:
        # The reproduced upstream NOTICE must be byte-identical to the file
        # published with the model; a subtle rewording must not slip through.
        # Mutate wording the phrase checks do not look at, so the rejection
        # must come from the byte-for-byte comparison of the fenced block.
        self.rewrite(
            "MODEL_NOTICE.md",
            "renaming and re-laying-out tensors",
            "renaming and rearranging the tensors",
        )
        self.sync_copy("app/src/main/assets/MODEL_NOTICE.md")
        self.assert_rejected("is not the verbatim upstream file")

    def test_altered_transcribe_cpp_license_rejected(self) -> None:
        path = self.root / "licenses/transcribe-cpp-MIT.txt"
        path.write_text(
            path.read_text(encoding="utf-8").replace(
                "Copyright (c) 2026 The transcribe.cpp authors",
                "Copyright (c) 2026 Someone Else",
            ),
            encoding="utf-8",
        )
        shutil.copyfile(path, self.root / "app/src/main/assets/licenses/transcribe-cpp-MIT.txt")
        self.assert_rejected("licenses/transcribe-cpp-MIT.txt is not the verbatim upstream")

    def test_altered_ggml_license_rejected(self) -> None:
        path = self.root / "licenses/ggml-MIT.txt"
        path.write_text(
            path.read_text(encoding="utf-8").replace(
                "Copyright (c) 2023-2026 The ggml authors",
                "Copyright (c) 2023-2026 The ggml contributors",
            ),
            encoding="utf-8",
        )
        shutil.copyfile(path, self.root / "app/src/main/assets/licenses/ggml-MIT.txt")
        self.assert_rejected("licenses/ggml-MIT.txt is not the verbatim upstream")

    def test_altered_miniz_license_rejected(self) -> None:
        # miniz is vendored inside transcribe-cpp-sys and compiled into the
        # shipped native library; its MIT notice must travel unmodified.
        path = self.root / "licenses/miniz-MIT.txt"
        path.write_text(
            path.read_text(encoding="utf-8").replace(
                "Copyright 2013-2014 RAD Game Tools and Valve Software",
                "Copyright 2013-2014 Someone Else",
            ),
            encoding="utf-8",
        )
        shutil.copyfile(path, self.root / "app/src/main/assets/licenses/miniz-MIT.txt")
        self.assert_rejected("licenses/miniz-MIT.txt is not the verbatim upstream")

    def test_altered_okhttp_notice_rejected(self) -> None:
        # The OkHttp NOTICE is the MPL-2.0 attribution for the Public Suffix
        # List data packaged in the APK; rewording it must fail closed.
        path = self.root / "licenses/okhttp-NOTICE.txt"
        path.write_text(
            path.read_text(encoding="utf-8").replace(
                "The Public Suffix List", "a public suffix list"
            ),
            encoding="utf-8",
        )
        shutil.copyfile(
            path, self.root / "app/src/main/assets/licenses/okhttp-NOTICE.txt"
        )
        self.assert_rejected("licenses/okhttp-NOTICE.txt is not the verbatim upstream")

    def test_upstream_notice_removed_rejected(self) -> None:
        self.rewrite(
            "licenses/UPSTREAM-MIT.txt", "Copyright (c) 2025 Noah Mühl", "Copyright"
        )
        shutil.copyfile(
            self.root / "licenses/UPSTREAM-MIT.txt",
            self.root / "app/src/main/assets/licenses/UPSTREAM-MIT.txt",
        )
        self.assert_rejected("licenses/UPSTREAM-MIT.txt is missing")

    # -- supply chain ----------------------------------------------------
    def test_rebundled_model_in_build_rejected(self) -> None:
        # Reintroducing the install-time model pack would put the GGUF back
        # inside the artifact, which is exactly what the license rework
        # removed.
        with (self.root / "app/build.gradle.kts").open("a", encoding="utf-8") as fh:
            fh.write('\n    assetPacks += listOf(":model_assets")\n')
        self.assert_rejected("packages a bundled model again")

    def test_unpinned_runtime_url_rejected(self) -> None:
        self.rewrite(
            "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadCatalog.java",
            f"/resolve/{PIN}/",
            "/resolve/main/",
        )
        self.assert_rejected("ModelDownloadCatalog.java still downloads the bundled model")

    def test_model_hash_change_rejected(self) -> None:
        self.rewrite(
            "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadCatalog.java",
            MODEL_SHA,
            "0" * 64,
        )
        self.assert_rejected("ModelDownloadCatalog.java is missing '41c99fa5")

    def test_unpinned_parakeet_url_rejected(self) -> None:
        self.rewrite(
            "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadCatalog.java",
            f"/resolve/{PARAKEET_PIN}/",
            "/resolve/main/",
        )
        self.assert_rejected(
            f"ModelDownloadCatalog.java is missing '/resolve/{PARAKEET_PIN}'"
        )

    # -- removed material ------------------------------------------------
    def test_bundled_audio_fixture_rejected(self) -> None:
        (self.root / "app/src/main/assets/bench.wav").write_bytes(b"RIFF")
        self.assert_rejected("bench.wav must not be distributed")

    def test_other_bundled_audio_rejected(self) -> None:
        (self.root / "app/src/main/assets/sample.mp3").write_bytes(b"ID3")
        self.assert_rejected("audio fixture(s) must not be bundled")

    def test_json_runtime_dependency_rejected(self) -> None:
        self.rewrite(
            "app/build.gradle.kts",
            "testImplementation(libs.json)",
            "implementation(libs.json)",
        )
        self.assert_rejected("test dependency declaration changed")


if __name__ == "__main__":
    unittest.main()
