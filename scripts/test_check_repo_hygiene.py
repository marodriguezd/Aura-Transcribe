#!/usr/bin/env python3
"""Tests for scripts/check_repo_hygiene.py (2026-10 corrective audit, Phase 4).

Uses synthetic files and a throwaway git repository in a temp directory.
No real project file, credential or network access is involved.
"""

import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import check_repo_hygiene as hyg  # noqa: E402


class ForbiddenPathTest(unittest.TestCase):
    def test_agent_state_paths_are_forbidden(self):
        for path in (
            ".opencode/goals/state.json.lock",
            ".omg/state/checkpoint.md",
            ".ai_context/context.md",
            ".agents/skills/x/SKILL.md",
            ".freebuff/session.json",
            ".pytest_cache/v/cache/nodeids",
        ):
            self.assertIsNotNone(hyg.is_forbidden_path(path), path)

    def test_build_outputs_are_forbidden(self):
        for path in (
            "build/foo",
            "app/build/outputs/apk/x.apk",
            ".gradle/8.11/cache.bin",
            "target/release/libfoo.rlib",
            "crates/aura-core/target/debug/deps/foo",
            "app/src/main/jniLibs/arm64-v8a/lib.so",
        ):
            self.assertIsNotNone(hyg.is_forbidden_path(path), path)

    def test_artifacts_and_models_are_forbidden(self):
        for path in (
            "model.gguf",
            "app-release.apk",
            "app-release.aab",
            "app-release.apk.idsig",
            "local.properties",
            "release.keystore",
            "my.jks",
            "creds.p12",
            "app/src/main/assets/builtin-model/model.gguf",
        ):
            self.assertIsNotNone(hyg.is_forbidden_path(path), path)

    def test_legitimate_paths_are_allowed(self):
        for path in (
            "app/build.gradle.kts",
            "app/src/main/AndroidManifest.xml",
            "build.gradle.kts",
            "build.rs",
            "keystore/debug.keystore",
            "keystore/release-cert.sha256",
            "scripts/check_repo_hygiene.py",
            "app/src/main/res/values/strings.xml",
            "scripts/check_translations.py",
        ):
            self.assertIsNone(hyg.is_forbidden_path(path), path)


class KeystorePolicyTest(unittest.TestCase):
    def test_debug_keystore_allowed(self):
        self.assertFalse(hyg.is_keystore_violation("keystore/debug.keystore"))

    def test_other_keystores_forbidden(self):
        for path in (
            "release.keystore",
            "keystore/release.keystore",
            "other/my.jks",
            "signing.p12",
            "cert.pem",
        ):
            self.assertTrue(hyg.is_keystore_violation(path), path)

    def test_non_keystore_files_are_not_flagged(self):
        self.assertFalse(hyg.is_keystore_violation("app/build.gradle.kts"))
        self.assertFalse(hyg.is_keystore_violation("keystore/release-cert.sha256"))


class SecretScanTest(unittest.TestCase):
    def test_detects_github_token(self):
        self.assertIsNotNone(hyg.find_secret("token = ghp_" + "a" * 36))

    def test_detects_aws_key(self):
        self.assertIsNotNone(hyg.find_secret("aws_key = AKIA" + "B" * 16))

    def test_detects_private_key_block(self):
        # The literal is split so this test file does not itself contain the
        # contiguous private-key header the hygiene gate scans for (the gate
        # flagged exactly this fixture on its first CI run); the runtime string
        # still exercises the real detection path.
        fixture = "-----BEGIN " + "OPENSSH PRIVATE KEY-----"
        self.assertIsNotNone(hyg.find_secret(fixture))

    def test_allows_ordinary_source(self):
        self.assertIsNone(
            hyg.find_secret(
                "String apiKey = null; // never logged\nsettings.getApiKey();"
            )
        )

    def test_suppression_marker_allows_fixtures(self):
        line = 'String fake = "sk-%s"; // hygiene-ignore:fake-token' % ("a" * 40)
        self.assertIsNone(hyg.find_secret(line))

    def test_suppression_marker_is_scoped_to_its_line(self):
        text = 'String fake = "sk-%s"; // hygiene-ignore:fake-token\nval b = "sk-%s"\n' % (
            "a" * 40,
            "b" * 40,
        )
        self.assertIsNotNone(hyg.find_secret(text))


class RunChecksTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="hygiene-test-")
        self.addCleanup(shutil.rmtree, self.root, ignore_errors=True)
        subprocess.run(["git", "init", "-q"], cwd=self.root, check=True)

    def _track(self, relpath, content=b"hello\n"):
        full = os.path.join(self.root, relpath)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "wb") as handle:
            handle.write(content)
        subprocess.run(["git", "add", "-f", relpath], cwd=self.root, check=True)

    def test_clean_repo_passes(self):
        self._track("README.md", b"# title\n")
        self._track("app/src/main/java/Demo.java", b"class Demo {}\n")
        self.assertEqual(hyg.run_checks(self.root), [])

    def test_tracked_agent_state_is_reported(self):
        self._track(".opencode/goals/state.json", b'{"goals": []}\n')
        violations = hyg.run_checks(self.root)
        self.assertEqual(len(violations), 1)
        self.assertIn(".opencode", violations[0])

    def test_tracked_secret_is_reported(self):
        self._track("notes.md", ("leak ghp_%s\n" % ("c" * 36)).encode())
        violations = hyg.run_checks(self.root)
        self.assertEqual(len(violations), 1)
        self.assertIn("possible committed secret", violations[0])

    def test_oversized_file_is_reported(self):
        big = b"x" * (hyg.SIZE_CAP_BYTES + 1)
        self._track("big.bin", big)
        violations = hyg.run_checks(self.root)
        self.assertEqual(len(violations), 1)
        self.assertIn("over the", violations[0])

    def test_allowlisted_oversized_file_passes(self):
        big = b"x" * (hyg.SIZE_CAP_BYTES + 1)
        for path in hyg.ALLOWED_OVERSIZE_FILES:
            self._track(path, big)
        self.assertEqual(hyg.run_checks(self.root), [])

    def test_binary_files_skip_secret_scan_but_not_size(self):
        # PNG-like binary with a NUL byte must not be string-scanned.
        self._track("image.png", b"\x89PNG\x00\x01\x02binary")
        self.assertEqual(hyg.run_checks(self.root), [])

    def test_disallowed_keystore_is_reported(self):
        self._track("keystore/release.keystore", b"fake-keystore-bytes")
        violations = hyg.run_checks(self.root)
        self.assertEqual(len(violations), 1)
        self.assertIn("keystore policy", violations[0])

    def test_manifest_without_process_attribute_passes(self):
        self._track(
            "app/src/main/AndroidManifest.xml",
            b'<manifest><application><service android:name=".S" />'
            b"</application></manifest>\n",
        )
        self.assertEqual(hyg.run_checks(self.root), [])

    def test_manifest_with_process_attribute_is_reported(self):
        self._track(
            "app/src/main/AndroidManifest.xml",
            b'<manifest><application><service android:name=".S" '
            b'android:process=":remote" /></application></manifest>\n',
        )
        violations = hyg.run_checks(self.root)
        self.assertEqual(len(violations), 1)
        self.assertIn("android:process", violations[0])
        self.assertIn("single-process", violations[0])

    def test_new_java_passes_in_fixture_repo(self):
        # Check 9 anchors on the real app repository (app/build.gradle.kts
        # tracked), so a bare fixture is unaffected.
        self._track("app/src/main/java/com/x/New.java", b"class New {}\n")
        self.assertEqual(hyg.run_checks(self.root), [])

    def test_new_java_is_reported_in_app_repo(self):
        # Tracking app/build.gradle.kts anchors checks 6-9; the frozen,
        # NDK and backup checks also fire on this bare fixture, so assert
        # on the new-Java violation specifically.
        self._track("app/build.gradle.kts", b"plugins {}\n")
        self._track("app/src/main/java/com/x/New.java", b"class New {}\n")
        violations = hyg.run_checks(self.root)
        self.assertTrue(any("New.java" in v for v in violations), violations)

    def test_kotlin_source_is_allowed_in_app_repo(self):
        self._track("app/build.gradle.kts", b"plugins {}\n")
        self._track("app/src/main/java/com/x/New.kt", b"class New\n")
        violations = hyg.run_checks(self.root)
        self.assertFalse(any("New.kt" in v for v in violations), violations)

    def test_multiple_violations_all_reported(self):
        self._track(".omg/state.json", b"{}\n")
        self._track("local.properties", b"sdk.dir=/tmp\n")
        violations = hyg.run_checks(self.root)
        self.assertEqual(len(violations), 2)


class NewJavaSourceTest(unittest.TestCase):
    def test_baseline_files_pass(self):
        sample = sorted(hyg.BASELINE_JAVA_FILES)[:5]
        self.assertEqual(hyg.find_new_java_violations(sample), [])

    def test_full_baseline_passes(self):
        self.assertEqual(
            hyg.find_new_java_violations(sorted(hyg.BASELINE_JAVA_FILES)), []
        )

    def test_new_java_under_app_src_is_flagged(self):
        violations = hyg.find_new_java_violations(
            ["app/src/main/java/com/x/New.java"]
        )
        self.assertEqual(len(violations), 1)
        self.assertIn("New.java", violations[0])
        self.assertIn("Kotlin", violations[0])

    def test_kotlin_and_non_app_java_are_allowed(self):
        self.assertEqual(
            hyg.find_new_java_violations(
                [
                    "app/src/main/java/com/x/New.kt",
                    "app/src/test/java/com/x/NewTest.kt",
                    "app/build.gradle.kts",
                    "build.gradle.kts",
                    "tools/Foo.java",
                ]
            ),
            [],
        )

    def test_deleted_baseline_file_is_not_flagged(self):
        # Absence is fine: deleting a baseline file is the migration working.
        subset = sorted(hyg.BASELINE_JAVA_FILES)[1:]
        self.assertEqual(hyg.find_new_java_violations(subset), [])


class FrozenFilesTest(unittest.TestCase):
    def test_matching_hashes_pass(self):
        self.assertEqual(hyg.find_frozen_violations(dict(hyg.FROZEN_FILE_HASHES)), [])

    def test_changed_file_is_reported(self):
        # The registry is empty since the §11.5 IME pins were retired
        # in the 1.3.0 Compose migration, so exercise the machinery
        # with a synthetic pin rather than a real file.
        path = "app/src/main/res/layout/ime_layout.xml"
        with mock.patch.dict(hyg.FROZEN_FILE_HASHES, {path: "f" * 64}):
            violations = hyg.find_frozen_violations({path: "0" * 64})
        self.assertEqual(len(violations), 1)
        self.assertIn("ime_layout.xml", violations[0])
        self.assertIn("frozen", violations[0])

    def test_missing_file_is_reported(self):
        violations = hyg.find_frozen_violations({})
        self.assertEqual(len(violations), len(hyg.FROZEN_FILE_HASHES))


class NdkSyncTest(unittest.TestCase):
    GRADLE = 'android {\n    ndkVersion = "28.2.13676358"\n}\n'
    WORKFLOW = 'run: "$SDKM" --install "ndk;28.2.13676358"\n'

    def _workflows(self, text):
        return {p: text for p in hyg.WORKFLOW_PATHS}

    def test_in_sync_passes(self):
        self.assertEqual(
            hyg.find_ndk_violations(self.GRADLE, self._workflows(self.WORKFLOW)), []
        )

    def test_workflow_mismatch_is_reported(self):
        bad = 'run: "$SDKM" --install "ndk;27.0.0"\n'
        violations = hyg.find_ndk_violations(self.GRADLE, self._workflows(bad))
        self.assertEqual(len(violations), len(hyg.WORKFLOW_PATHS))
        self.assertIn("ndk;27.0.0", violations[0])

    def test_missing_gradle_declaration_is_reported(self):
        violations = hyg.find_ndk_violations("android {}\n", self._workflows(self.WORKFLOW))
        self.assertEqual(len(violations), 1)
        self.assertIn("ndkVersion", violations[0])


class BackupPostureTest(unittest.TestCase):
    MANIFEST = '<application android:allowBackup="false" />\n'
    RULES = "".join(
        '<exclude domain="%s" path="." />\n' % d for d in hyg.BACKUP_DOMAINS
    )
    EXTRACTION = RULES + RULES  # cloud-backup + device-transfer sections

    def test_full_posture_passes(self):
        self.assertEqual(
            hyg.find_backup_violations(self.MANIFEST, self.EXTRACTION, self.RULES), []
        )

    def test_backup_enabled_is_reported(self):
        violations = hyg.find_backup_violations(
            '<application android:allowBackup="true" />\n', self.EXTRACTION, self.RULES
        )
        self.assertTrue(any("allowBackup" in v for v in violations))

    def test_missing_domain_exclude_is_reported(self):
        partial = self.RULES.replace('<exclude domain="file" path="." />\n', "")
        violations = hyg.find_backup_violations(self.MANIFEST, self.EXTRACTION, partial)
        self.assertTrue(any('"file"' in v for v in violations))

    def test_extraction_needs_both_sections(self):
        violations = hyg.find_backup_violations(self.MANIFEST, self.RULES, self.RULES)
        self.assertEqual(len(violations), len(hyg.BACKUP_DOMAINS))


if __name__ == "__main__":
    unittest.main()
