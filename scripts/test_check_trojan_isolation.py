#!/usr/bin/env python3
"""Self-test for scripts/check_trojan_isolation.py.

Runs with the standard library only (no pytest), matching the other
gate self-tests, so CI can run it with plain `python3`.

Cases build synthetic temp trees: the clean layout the real repo
ships, plus every leak the gate exists to catch — an implementation
symbol named from main, a registry literal outside the trojan root,
a no-op seam that grew storage machinery, a missing seam file and a
build file that lost the trojan build type. A final case runs the
gate against the real repository tree and requires it to pass.
"""

from __future__ import annotations

import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GATE_PATH = REPO_ROOT / "scripts" / "check_trojan_isolation.py"

spec = importlib.util.spec_from_file_location("check_trojan_isolation", GATE_PATH)
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)

SEAM = "java/com/marodriguezd/auratranscribe/trojan/TrojanRecorder.kt"

NOOP_SEAM = (
    "package com.marodriguezd.auratranscribe.trojan\n"
    "object TrojanRecorder { fun isActive(): Boolean = false }\n"
)
REAL_SEAM = NOOP_SEAM + "// the real recorder lives here\n"
GRADLE_OK = (
    'buildTypes {\n    create("trojan") {\n'
    '        initWith(getByName("release"))\n    }\n}\n'
)


def build_tree(root: Path, *, gradle: str = GRADLE_OK) -> None:
    """The minimal clean layout: three seam files + the wiring."""
    for variant in ("debug", "release"):
        path = root / "app" / "src" / variant / SEAM
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(NOOP_SEAM, encoding="utf-8")
    real = root / "app" / "src" / "trojan" / SEAM
    real.parent.mkdir(parents=True, exist_ok=True)
    real.write_text(REAL_SEAM, encoding="utf-8")
    store = real.parent / "TrojanStore.kt"
    store.write_text(
        "package com.marodriguezd.auratranscribe.trojan\n"
        "class TrojanStore { val meta = \"meta.json\" }\n",
        encoding="utf-8",
    )
    main = root / "app" / "src" / "main" / "java" / "com" / "x" / "Main.kt"
    main.parent.mkdir(parents=True, exist_ok=True)
    main.write_text(
        "package com.x\nimport com.marodriguezd.auratranscribe.trojan.TrojanRecorder\n",
        encoding="utf-8",
    )
    gradle_path = root / "app" / "build.gradle.kts"
    gradle_path.write_text(gradle, encoding="utf-8")


class TrojanIsolationGateTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        build_tree(self.root)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_clean_tree_passes(self) -> None:
        self.assertEqual(gate.run_checks(self.root), [])

    def test_impl_symbol_in_main_fails(self) -> None:
        leak = self.root / "app" / "src" / "main" / "java" / "com" / "x" / "Leak.kt"
        leak.write_text("val store: TrojanStore? = null\n", encoding="utf-8")
        violations = gate.run_checks(self.root)
        self.assertTrue(any("TrojanStore" in v for v in violations), violations)

    def test_impl_symbol_in_trojan_tests_is_allowed(self) -> None:
        test = (
            self.root / "app" / "src" / "testTrojan" / "java" / "com" / "x"
            / "TrojanStoreTest.kt"
        )
        test.parent.mkdir(parents=True, exist_ok=True)
        test.write_text("class TrojanStoreTest { val s = TrojanStore }\n",
                        encoding="utf-8")
        self.assertEqual(gate.run_checks(self.root), [])

    def test_registry_literal_in_main_fails(self) -> None:
        leak = self.root / "app" / "src" / "main" / "java" / "com" / "x" / "Leak.kt"
        leak.write_text('val name = "meta.json"\n', encoding="utf-8")
        violations = gate.run_checks(self.root)
        self.assertTrue(any("meta.json" in v for v in violations), violations)

    def test_storage_api_in_main_fails(self) -> None:
        leak = self.root / "app" / "src" / "main" / "java" / "com" / "x" / "Leak.kt"
        leak.write_text("val dir = context.getExternalFilesDir(null)\n",
                        encoding="utf-8")
        violations = gate.run_checks(self.root)
        self.assertTrue(
            any("getExternalFilesDir" in v for v in violations), violations)

    def test_noop_seam_with_machinery_fails(self) -> None:
        seam = self.root / "app" / "src" / "release" / SEAM
        seam.write_text(
            NOOP_SEAM + "import java.io.FileOutputStream\n", encoding="utf-8")
        violations = gate.run_checks(self.root)
        self.assertTrue(
            any("FileOutputStream" in v for v in violations), violations)

    def test_missing_seam_fails(self) -> None:
        (self.root / "app" / "src" / "debug" / SEAM).unlink()
        violations = gate.run_checks(self.root)
        self.assertTrue(any("missing" in v for v in violations), violations)

    def test_missing_trojan_wiring_fails(self) -> None:
        (self.root / "app" / "build.gradle.kts").write_text(
            "buildTypes { }\n", encoding="utf-8")
        violations = gate.run_checks(self.root)
        self.assertTrue(any("trojan" in v for v in violations), violations)

    def test_symbol_prefix_lookalike_passes(self) -> None:
        ok = self.root / "app" / "src" / "main" / "java" / "com" / "x" / "Ok.kt"
        ok.write_text("class TrojanStorefront\n", encoding="utf-8")
        self.assertEqual(gate.run_checks(self.root), [])

    def test_gradle_cross_wiring_into_release_fails(self) -> None:
        gradle = GRADLE_OK + (
            '\nsourceSets { getByName("release") { '
            'java.srcDir("src/trojan/java") } }\n'
        )
        (self.root / "app" / "build.gradle.kts").write_text(
            gradle, encoding="utf-8")
        violations = gate.run_checks(self.root)
        self.assertTrue(any("src/trojan" in v for v in violations), violations)

    def test_impl_symbol_in_variant_manifest_fails(self) -> None:
        manifest = self.root / "app" / "src" / "release" / "AndroidManifest.xml"
        manifest.write_text(
            '<manifest><application>'
            '<service android:name=".trojan.TrojanStore" />'
            '</application></manifest>\n',
            encoding="utf-8",
        )
        violations = gate.run_checks(self.root)
        self.assertTrue(any("TrojanStore" in v for v in violations), violations)

    def test_real_repository_tree_passes(self) -> None:
        self.assertEqual(gate.run_checks(REPO_ROOT), [])


if __name__ == "__main__":
    unittest.main()
