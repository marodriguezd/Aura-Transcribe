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
  6. Frozen IME files: the five files of AGENTS.md §11.5 are pinned by
     SHA-256 below. Changing one changes its hash and fails the gate;
     updating the pin in the same change is the explicit, reviewable act
     of unfreezing.
  7. NDK version sync: the ``ndkVersion`` in ``app/build.gradle.kts`` and
     the ``ndk;<version>`` installs in both CI workflows must agree.
  8. Backup posture: the manifest must declare
     ``android:allowBackup="false"`` and both backup-rule files must
     exclude every domain (root, file, database, sharedpref, external).
  9. No Kotlin sources: no tracked ``*.kt`` file under ``app/src/`` (the
     project is Java 17 only; Gradle's own ``*.kts`` build scripts live
     outside ``app/src/`` and are not sources).

Checks 6–8 anchor on the real app repository: they run only when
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

# AGENTS.md §11.5: the IME is frozen. These SHA-256 pins are the gate;
# changing a file without updating its pin here fails CI, and updating
# the pin is the explicit, reviewable act of unfreezing.
FROZEN_FILE_HASHES = {
    "app/src/main/java/com/marodriguezd/auratranscribe/RustInputMethodService.java":
        "6c5014eaf39194fc8dd40c02689b9a518dbd61f8fcb7cf89ee7290a5750f8c11",
    "app/src/main/res/layout/ime_layout.xml":
        "1aba8414dd174d869ce4c609f4c29451b64299faba522ea5cd6af4f40df7605e",
    "app/src/main/res/drawable/bg_ime_key.xml":
        "f50af576f4b25db5c1a6f74487850f2f15184f78e0d8c415c1078b03f8baf709",
    "app/src/main/res/drawable/bg_ime_record.xml":
        "63759e79a47ba014a83ed2a2e4f2d56cccca3e67a400fb40701275be205fecfd",
    "app/src/main/res/drawable/bg_dictation_card.xml":
        "3d3c49a8140d5f42aaac3d86d727472eb6174086d1de52c84fc2f93222b8a0c5",
}

NDK_VERSION_RE = re.compile(r'ndkVersion\s*=\s*"([^"]+)"')
NDK_INSTALL_RE = re.compile(r'"ndk;([^"]+)"')
ALLOW_BACKUP_FALSE_RE = re.compile(r'android:allowBackup\s*=\s*"false"')


def is_kotlin_source(path):
    """Kotlin source files are forbidden under app/src/ (Java 17 only)."""
    return path.startswith("app/src/") and path.endswith(".kt")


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
                "frozen IME file '%s' is not tracked; the IME freeze "
                "(AGENTS.md §11.5) pins it by hash" % path
            )
        elif actual != pinned:
            violations.append(
                "frozen IME file '%s' changed (sha256 %s != pinned %s); "
                "the IME is frozen (AGENTS.md §11.5) — update the pin in "
                "scripts/check_repo_hygiene.py in the same change to "
                "unfreeze it deliberately" % (path, actual, pinned)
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

        if is_kotlin_source(path):
            violations.append(
                "tracked Kotlin source '%s'; the project is Java 17 only "
                "(no Kotlin sources under app/src/)" % path
            )
            continue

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
            if size > SIZE_CAP_BYTES:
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
