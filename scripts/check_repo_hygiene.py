#!/usr/bin/env python3
"""Repository hygiene gate (2026-10 corrective audit, Phase 4).

Prevents recurrence of the confirmed hygiene defect: transient agent/session
state (``.opencode/``, ``.omg/``, …) was tracked even though ``.gitignore``
declares those directories local-only — ``.gitignore`` does not untrack
already-tracked files, so an explicit gate over ``git ls-files`` is required.

Checks (all cheap, no network, no SDK):
  1. No tracked file under a forbidden local-only path (agent context dirs,
     build outputs, downloaded artifacts, ``local.properties``, the release
     keystore, GGUF models, packaged binaries).
  2. Keystore policy: only ``keystore/debug.keystore`` may be tracked. Any
     other *.keystore/*.jks/*.p12/*.pem tracked file fails the gate.
  3. Oversized tracked files: any tracked file above the size cap fails
     (the legitimate largest asset is < 1 MiB; the cap is 2 MiB).
  4. High-signal secret patterns (GitHub/AWS/Slack/OpenAI/GitLab tokens,
     private key blocks) anywhere in tracked text files. A line carrying the
     inline marker ``hygiene-ignore:fake-token`` is skipped — the sanctioned
     escape hatch for test fixtures that must contain a token-shaped literal.
  5. Single-process invariant: ``app/src/main/AndroidManifest.xml`` must not
     declare ``android:process`` on any component. Every surface shares one
     process, one microphone stream and one engine instance; a split process
     would silently break that contract, so the manifest itself is gated.
  6. Frozen files: files pinned by SHA-256 in ``FROZEN_FILE_HASHES``
     below fail the gate when changed or missing; updating the pin in
     the same change is the explicit, reviewable act of unfreezing.
     The registry is currently empty: the five IME pins of AGENTS.md
     §11.5 were retired entry by entry in the 1.3.0 Compose migration,
     when the maintainer expressly unfroze the IME (2026-12-17).
  7. NDK version sync: the ``ndkVersion`` in ``app/build.gradle.kts`` and
     the ``ndk;<version>`` installs in both CI workflows must agree.
  8. Backup posture: the manifest must declare
     ``android:allowBackup="false"`` and both backup-rule files must
     exclude every domain (root, file, database, sharedpref, external).
  9. No new Java sources: Kotlin is the standard since the 1.3.0 pass 0.
     Tracked ``*.kt`` files are allowed anywhere; a tracked ``*.java``
     file under ``app/src/`` that is not in the frozen baseline inventory
     (``BASELINE_JAVA_FILES`` below) fails — existing Java files may be
     edited or deleted, but new code is born in Kotlin.

Checks 6–9 anchor on the real app repository: they run only when
``app/build.gradle.kts`` is tracked, so synthetic fixture repositories in
the gate's own tests are unaffected.

Exit status: 0 when clean, 1 on any violation.
"""

import argparse
import hashlib
import os
import re
import subprocess
import sys

# Directories/paths that must never be tracked.
FORBIDDEN_PREFIXES = (
    ".opencode/",
    ".omg/",
    ".ai_context/",
    ".agents/",
    ".freebuff/",
    ".pytest_cache/",
    ".gradle/",
    "build/",
    "target/",
    "app/build/",
    "app/src/main/jniLibs/",
    "app/src/main/assets/builtin-model/",
)

FORBIDDEN_EXACT = (
    "local.properties",
    "release.keystore",
    ".DS_Store",
)

FORBIDDEN_SUFFIXES = (
    ".gguf",
    ".apk",
    ".aab",
    ".idsig",
    ".jks",
    ".p12",
)

# Keystore policy: exactly one tracked keystore is legitimate (debug key,
# versioned on purpose — the release workflow compares against it).
ALLOWED_KEYSTORES = frozenset({"keystore/debug.keystore"})

# Tracked files allowed over the size cap, by exact path. Each entry is
# a pinned upstream source file inside a vendored tree whose provenance
# is documented in that tree's VENDORED.md — the cap exists to keep
# accidental blobs, models and build outputs out, not to amputate a
# vendored dependency. Add to this list only with the same standard:
# upstream source, exact path, provenance written down.
ALLOWED_OVERSIZE_FILES = frozenset({
    # miniaudio.h — single-header audio library (4.0 MB) vendored by
    # llama.cpp itself under llama.cpp/vendor/; the vendored
    # llama-cpp-sys-2 tree keeps the upstream vendor set intact
    # (crates/vendor/llama-cpp-sys-2/VENDORED.md).
    "crates/vendor/llama-cpp-sys-2/llama.cpp/vendor/miniaudio/miniaudio.h",
})
KEYSTORE_SUFFIXES = (".keystore", ".jks", ".p12", ".pem")

SIZE_CAP_BYTES = 2 * 1024 * 1024

SECRET_PATTERNS = (
    re.compile(r"ghp_[A-Za-z0-9]{30,}"),
    re.compile(r"github_pat_[A-Za-z0-9_]{30,}"),
    re.compile(r"AKIA[0-9A-Z]{16}"),
    re.compile(r"sk-[A-Za-z0-9]{32,}"),
    re.compile(r"xox[baprs]-"),
    re.compile(r"glpat-[A-Za-z0-9_-]{20,}"),
    re.compile(r"-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----"),
)

SUPPRESSION_MARKER = "hygiene-ignore:fake-token"


def git_ls_files(repo_root):
    """Returns the repository's tracked files (relative paths)."""
    output = subprocess.run(
        ["git", "ls-files", "-z"],
        cwd=repo_root,
        capture_output=True,
        check=True,
    ).stdout
    return [p.decode("utf-8", "surrogateescape") for p in output.split(b"\0") if p]


FORBIDDEN_COMPONENTS = frozenset({
    ".opencode",
    ".omg",
    ".ai_context",
    ".agents",
    ".freebuff",
    ".pytest_cache",
    ".gradle",
    "target",
    "jniLibs",
    "__pycache__",
})


def is_forbidden_path(path):
    """Returns a human-readable violation reason, or None when allowed."""
    normalized = path.replace("\\", "/")
    if normalized in FORBIDDEN_EXACT:
        return "matches a forbidden exact path"
    for prefix in FORBIDDEN_PREFIXES:
        if normalized == prefix.rstrip("/") or normalized.startswith(prefix):
            return "is under the forbidden local-only path '%s'" % prefix
    # Component matching catches nested copies (e.g. crates/aura-core/target/…).
    for component in normalized.split("/")[:-1]:
        if component in FORBIDDEN_COMPONENTS:
            return "contains the forbidden path component '%s'" % component
    for suffix in FORBIDDEN_SUFFIXES:
        if normalized.endswith(suffix):
            return "has the forbidden suffix '%s'" % suffix
    return None


def is_keystore_violation(path):
    """True when a tracked keystore-like file is not the allowed debug keystore."""
    normalized = path.replace("\\", "/")
    if not normalized.endswith(KEYSTORE_SUFFIXES):
        return False
    return normalized not in ALLOWED_KEYSTORES


def find_secret(text):
    """Returns the first secret-pattern description found in text, or None."""
    for lineno, line in enumerate(text.splitlines(), start=1):
        if SUPPRESSION_MARKER in line:
            continue
        for pattern in SECRET_PATTERNS:
            if pattern.search(line):
                return "line %d matches %s" % (lineno, pattern.pattern)
    return None


MANIFEST_PATH = "app/src/main/AndroidManifest.xml"

PROCESS_ATTRIBUTE = re.compile(r"android:process\s*=")


def find_manifest_violations(text):
    """Returns single-process violations found in the app manifest text.

    The app is single-process by design (see AGENTS.md): no component may
    declare ``android:process``. Returns human-readable violation strings.
    """
    violations = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        if PROCESS_ATTRIBUTE.search(line):
            violations.append(
                "tracked file '%s' line %d declares android:process; the app "
                "is single-process and no component may split into its own "
                "process" % (MANIFEST_PATH, lineno)
            )
    return violations


GRADLE_KTS_PATH = "app/build.gradle.kts"
WORKFLOW_PATHS = (
    ".github/workflows/debug_telegram.yml",
    ".github/workflows/android_release.yml",
)
EXTRACTION_RULES_PATH = "app/src/main/res/xml/data_extraction_rules.xml"
BACKUP_RULES_PATH = "app/src/main/res/xml/backup_rules.xml"
BACKUP_DOMAINS = ("root", "file", "database", "sharedpref", "external")

# SHA-256 pins for frozen files (AGENTS.md §11.5 carried the IME's).
# Changing a pinned file without updating its pin here fails CI, and
# updating the pin is the explicit, reviewable act of unfreezing. The
# registry is empty since the 1.3.0 IME migration retired the five
# §11.5 pins entry by entry — the maintainer expressly unfroze the IME
# on 2026-12-17 — and the machinery stays for any future freeze.
FROZEN_FILE_HASHES = {}

NDK_VERSION_RE = re.compile(r'ndkVersion\s*=\s*"([^"]+)"')
NDK_INSTALL_RE = re.compile(r'"ndk;([^"]+)"')
ALLOW_BACKUP_FALSE_RE = re.compile(r'android:allowBackup\s*=\s*"false"')


# Check 9 baseline: every ``*.java`` file tracked under ``app/src/`` when
# Kotlin 2.5.0 entered the build (1.3.0 pass 0, 2026-12-17). Java is
# legacy: these files may be edited or deleted (deletion is the migration
# working), but no new ``.java`` file may be born — new code is Kotlin.
# Removing an entry is only ever needed when its file is renamed to a
# path that is itself new Java, which the gate exists to forbid.
BASELINE_JAVA_FILES = frozenset({
    "app/src/androidTest/java/com/marodriguezd/auratranscribe/AndroidCredentialKeyProviderTest.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AccessibilityDisclosureActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AndroidCredentialKeyProvider.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ApiKeyRead.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/App.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AppCategoryClassifier.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AppProfileRules.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AsrEngineBridge.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AudioDeviceManager.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AudioFocusPauser.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AudioRecordBridge.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/AudioRoutingPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/BackupArchive.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/BoundedSourceCopy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ByokKeySharing.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CaptionSegmentBuffer.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CaptionWindow.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CloudAsrClient.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CloudAsrConfig.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CloudAsrProviders.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CloudAsrRequests.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CloudRefinementStage.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CommittedTranscript.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CorrectionLearner.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CredentialMigration.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CredentialOperations.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CredentialRead.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CredentialRedaction.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/CustomWordsActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/DeviceMemoryPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/DeviceStorage.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/DictationContext.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/DictationHistory.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/DictationSessionLimit.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/DictionaryTerms.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/FileAudioChunks.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/FileSha256.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/FloatingDictationAccessibilityService.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/HttpErrorText.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/InputFieldHeuristic.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/InsightsActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/InsightsChartView.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/InsightsStats.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LanEndpointPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LatestValue.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LiveSubtitleActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LiveSubtitleService.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LlmDownloadCatalog.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LocalLlmBridge.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LocalLlmModelStore.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LocalLlmRefinementStage.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LocalModelSettings.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LocalePrefs.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/LocalizedRefinementPrompts.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MainActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MainDestinations.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MarkerFileHelper.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MarkerIo.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MarkerStore.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MicLevelView.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/MlKitTranslationBackend.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelAvailability.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadCatalog.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadProgress.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadService.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelImportHelper.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelLanguageGrades.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelPacks.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelRecommendation.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelStatusText.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelSurfaceRecommendation.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ModelsActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NativeLibraries.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NativeSessionPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NeuroSymbolicHarness.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NoRefinementStage.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NotesActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NotesStore.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/NotificationPermissionFlow.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/Notifications.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OnDeviceSubtitleTranslator.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OrphanPartSweep.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayBubbleMode.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayBubblePosition.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayDelivery.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayDismissTarget.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayGestures.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayNotifications.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayPillPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayScopeController.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayScopePolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlaySessionController.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlaySnoozeController.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayTheming.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/OverlayWindowGeometry.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/PostProcessSettingsActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/PostProcessor.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/PromptProfiles.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/PromptTemplate.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ProviderEndpoint.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ReasoningOutput.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RecognitionSessionPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RecognizeActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RefinementActivation.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RefinementStage.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RefinementStages.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RestrictedSettingsGuide.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/RustInputMethodService.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ScratchDeletion.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SecureCredentialStore.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SettingsManager.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SnippetExpander.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SnippetStore.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SnippetsActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SourceLanguageResolver.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SrtFormatter.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/StyleChips.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/StyleContexts.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleAudioLoop.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleContextWindow.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleCueLog.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleDisplayStabilizer.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitlePartialPolicy.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitlePrefs.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleSrtStore.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleTextMetrics.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleTranslationQueue.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleTranslationTargets.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SubtitleTranslator.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/SystemBars.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/TextFieldSelection.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/ThemePrefs.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/TranscribeFileActivity.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/UiNotify.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/VerifiedInstalls.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/VoiceRecognitionService.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/WavEncoder.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/WaveformEnvelope.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/WaveformView.java",
    "app/src/main/java/com/marodriguezd/auratranscribe/WindowStateFocusPolicy.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AccessibilityInsertionTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AppCategoryClassifierTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AppProfileRulesTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AsrEngineBridgeTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AudioDeviceManagerTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AudioRecordBridgeTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AudioRoutingPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/AuraTranscribeBrandingTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/BackupArchiveTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/BoundedSourceCopyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ByokKeySharingTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CallRegistryTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CaptionSegmentBufferTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CaptionWindowTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CloudAsrClientTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CloudAsrProvidersTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CloudAsrRequestsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CommittedTranscriptTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CorrectionLearnerTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CredentialMigrationTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CredentialOperationsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CredentialReadTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/CredentialRedactionTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/DeviceMemoryPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/DictationContextTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/DictationHistoryTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/DictationSessionLimitTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/DictionaryTermsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/FileAudioChunksTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/FileSha256Test.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/FloatingOverlayTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/HttpErrorTextTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ImeComposeOwnerAnchorTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/InputFieldHeuristicTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/InsightsStatsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LanEndpointPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LatestValueTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LiveSubtitleSessionLifecycleTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LlmDownloadCatalogTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LocalLlmBridgeTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LocalLlmModelStoreTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LocalModelSettingsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/LocalizedRefinementPromptsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/MainDestinationsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/MarkerFileHelperTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/MarkerStoreTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelAvailabilityTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelDownloadCatalogTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelDownloadProgressTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelImportHelperTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelLanguageGradesTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelPacksTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelRecommendationTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelStatusTextTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ModelSurfaceRecommendationTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/NativeSessionPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/NeuroSymbolicHarnessTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/NotesStoreTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/NotificationPermissionFlowTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OnDeviceSubtitleTranslatorTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OrphanPartSweepTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayBubbleModeTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayBubblePositionTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayDeliveryTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayDismissTargetTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayGesturesTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayNotificationsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayPillPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayScopePolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlaySessionControllerTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlaySnoozeControllerTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayThemingTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/OverlayWindowGeometryTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/PackActivationParityTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/PostProcessConfigurationGuardTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/PostProcessorTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/PromptProfilesTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/PromptResolutionTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/PromptTemplateTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ProviderEndpointTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ReasoningOutputTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/RecogServiceCallbackSafetyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/RecognitionSessionPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/RefinementActivationTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/RefinementStagesTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/RepoSource.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/ScratchDeletionTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SecureCredentialStoreTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SessionIdVisibilityTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SnippetExpanderTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SnippetStoreTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SourceLanguageResolverTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SrtFormatterTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/StartupMigrationOrderingTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/StyleChipsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/StyleContextsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleAudioLoopTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleCueLogTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleDisplayStabilizerTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitlePartialPolicyTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitlePrefsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleTextMetricsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleTranslationPipelineTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleTranslationQueueTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/SubtitleTranslationTargetsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/TextFieldSelectionTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/VerifiedInstallsTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/WavEncoderTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/WaveformEnvelopeTest.java",
    "app/src/test/java/com/marodriguezd/auratranscribe/WindowStateFocusPolicyTest.java",
})


def find_new_java_violations(tracked_paths):
    """Java files under app/src/ outside the frozen baseline (check 9).

    ``tracked_paths`` is the repository's tracked-file list. Returns
    human-readable violation strings, one per new ``.java`` file.
    """
    violations = []
    for path in tracked_paths:
        normalized = path.replace("\\", "/")
        if (
            normalized.startswith("app/src/")
            and normalized.endswith(".java")
            and normalized not in BASELINE_JAVA_FILES
        ):
            violations.append(
                "tracked Java source '%s' is not in the frozen baseline; "
                "Java is legacy since the 1.3.0 pass 0 — write new code "
                "in Kotlin" % normalized
            )
    return violations


def find_frozen_violations(hashes):
    """Compares frozen-file digests against their pins.

    ``hashes`` maps path -> sha256 hex digest for the frozen files found
    on disk. A frozen file whose digest differs from its pin is a
    violation; so is a frozen file missing from the map when the caller
    knows the app repo is present (see run_checks).
    """
    violations = []
    for path, pinned in FROZEN_FILE_HASHES.items():
        actual = hashes.get(path)
        if actual is None:
            violations.append(
                "frozen file '%s' is not tracked; it is pinned by hash "
                "in scripts/check_repo_hygiene.py" % path
            )
        elif actual != pinned:
            violations.append(
                "frozen file '%s' changed (sha256 %s != pinned %s); "
                "update the pin in scripts/check_repo_hygiene.py in "
                "the same change to unfreeze it deliberately"
                % (path, actual, pinned)
            )
    return violations


def find_ndk_violations(gradle_text, workflow_texts):
    """The NDK version must agree across build.gradle.kts and workflows.

    ``workflow_texts`` maps workflow path -> file text. Returns violation
    strings for a missing declaration or any disagreeing install.
    """
    violations = []
    match = NDK_VERSION_RE.search(gradle_text or "")
    if not match:
        violations.append(
            "no ndkVersion declaration found in '%s'" % GRADLE_KTS_PATH
        )
        return violations
    pinned = match.group(1)
    for workflow_path in WORKFLOW_PATHS:
        text = workflow_texts.get(workflow_path)
        if text is None:
            violations.append("workflow '%s' is not tracked" % workflow_path)
            continue
        installs = NDK_INSTALL_RE.findall(text)
        if not installs:
            violations.append(
                "workflow '%s' installs no NDK; it must install "
                "'ndk;%s' to match %s" % (workflow_path, pinned, GRADLE_KTS_PATH)
            )
        for found in installs:
            if found != pinned:
                violations.append(
                    "workflow '%s' installs 'ndk;%s' but %s pins "
                    "ndkVersion \"%s\"" % (workflow_path, found, GRADLE_KTS_PATH, pinned)
                )
    return violations


def find_backup_violations(manifest_text, extraction_text, backup_text):
    """Backup must stay off and every domain excluded in both rule files."""
    violations = []
    if not ALLOW_BACKUP_FALSE_RE.search(manifest_text or ""):
        violations.append(
            "manifest '%s' does not declare android:allowBackup=\"false\""
            % MANIFEST_PATH
        )
    for label, text, minimum in (
        (EXTRACTION_RULES_PATH, extraction_text, 2),
        (BACKUP_RULES_PATH, backup_text, 1),
    ):
        if text is None:
            violations.append("backup rules file '%s' is not tracked" % label)
            continue
        for domain in BACKUP_DOMAINS:
            needle = '<exclude domain="%s" path="." />' % domain
            if text.count(needle) < minimum:
                violations.append(
                    "backup rules file '%s' must exclude domain \"%s\" "
                    "(path \".\") in %d section(s); found %d"
                    % (label, domain, minimum, text.count(needle))
                )
    return violations


def is_binary(path):
    """Best-effort binary detection: NUL byte in the first 8 KiB."""
    try:
        with open(path, "rb") as handle:
            return b"\0" in handle.read(8192)
    except OSError:
        return True  # unreadable: treat as binary (skipped by caller anyway)


def run_checks(repo_root):
    """Runs every hygiene check; returns a list of violation strings."""
    violations = []
    tracked = git_ls_files(repo_root)
    texts = {}
    frozen_hashes = {}
    wanted_texts = {
        MANIFEST_PATH,
        GRADLE_KTS_PATH,
        EXTRACTION_RULES_PATH,
        BACKUP_RULES_PATH,
        *WORKFLOW_PATHS,
    }
    for path in tracked:
        full = os.path.join(repo_root, path)

        if path in FROZEN_FILE_HASHES and os.path.isfile(full):
            with open(full, "rb") as handle:
                frozen_hashes[path] = hashlib.sha256(handle.read()).hexdigest()

        reason = is_forbidden_path(path)
        if reason:
            violations.append("tracked file '%s' %s" % (path, reason))
            continue

        if is_keystore_violation(path):
            violations.append(
                "tracked keystore '%s' violates the keystore policy (only "
                "keystore/debug.keystore may be versioned)" % path
            )
            continue

        if os.path.isfile(full):
            size = os.path.getsize(full)
            if size > SIZE_CAP_BYTES and path.replace("\\", "/") not in ALLOWED_OVERSIZE_FILES:
                violations.append(
                    "tracked file '%s' is %d bytes, over the %d-byte cap"
                    % (path, size, SIZE_CAP_BYTES)
                )
                continue

            if not is_binary(full):
                try:
                    with open(full, "r", encoding="utf-8", errors="replace") as handle:
                        text = handle.read()
                except OSError as exc:
                    violations.append("cannot read tracked file '%s': %s" % (path, exc))
                    continue
                secret = find_secret(text)
                if secret:
                    violations.append(
                        "tracked file '%s' %s (possible committed secret)" % (path, secret)
                    )
                if path == MANIFEST_PATH:
                    violations.extend(find_manifest_violations(text))
                if path in wanted_texts:
                    texts[path] = text
    if GRADLE_KTS_PATH in tracked:
        violations.extend(find_new_java_violations(tracked))
        violations.extend(find_frozen_violations(frozen_hashes))
        violations.extend(
            find_ndk_violations(
                texts.get(GRADLE_KTS_PATH, ""),
                {p: texts.get(p) for p in WORKFLOW_PATHS},
            )
        )
        violations.extend(
            find_backup_violations(
                texts.get(MANIFEST_PATH, ""),
                texts.get(EXTRACTION_RULES_PATH),
                texts.get(BACKUP_RULES_PATH),
            )
        )
    return violations


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--repo-root",
        default=os.getcwd(),
        help="repository root (default: current directory)",
    )
    args = parser.parse_args(argv)

    violations = run_checks(args.repo_root)
    if violations:
        for violation in violations:
            print("VIOLATION: %s" % violation)
        print(
            "::error::repository hygiene gate FAILED with %d violation(s). "
            "Untrack local-only files with 'git rm --cached <path>'; never "
            "commit agent session state, build outputs, models or keystores."
            % len(violations)
        )
        return 1
    print("OK: repository hygiene checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
