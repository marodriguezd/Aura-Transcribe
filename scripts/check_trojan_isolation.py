#!/usr/bin/env python3
"""Trojan isolation gate for Aura Transcribe.

The «Caballo de Troya» build (maintainer's grill, 2027-01-02) carries
a usage recorder that exists ONLY in the `trojan` build type's source
set (`app/src/trojan`). Every other variant compiles the same seam
(`com.marodriguezd.auratranscribe.trojan.TrojanRecorder`) from an
inert no-op source set (`app/src/debug`, `app/src/release`), so a
normal build contains no recorder at all. This gate is the machine
check behind that separation — it fails when:

* an implementation-only symbol (`TrojanStore`, `TrojanJournal`,
  `FileTrojanSession`) is named by any source file outside
  `app/src/trojan` (its unit tests in `app/src/testTrojan` excepted);
* a registry literal (`meta.json`, `getExternalFilesDir`) appears
  outside those same roots — the registry's file format and storage
  root are the recorder's own business;
* either inert seam file grows recording machinery (storage APIs or
  the implementation symbols): the no-op must stay a no-op;
* the seam file is missing from any of the three variant source
  sets (an unresolved seam would fail compilation, but a deleted
  trojan seam would silently unbuild the recorder);
* `app/build.gradle.kts` stops declaring the `trojan` build type
  on top of `release` (`initWith`), the wiring the whole design
  hangs on;
* `app/build.gradle.kts` cross-wires a source set into the trojan
  tree (a `srcDir`/`from(` pointing at `src/trojan`, or a
  `release`/`debug` source-set block that adds paths at all): the
  default AGP layout needs no added paths, so any added path into
  another variant is a way to compile the real recorder into a
  normal build without naming a single gated symbol;
* an `AndroidManifest.xml` under `app/src` names an implementation
  symbol or a registry literal (manifests are not source files,
  but a variant manifest could still wire a recorder component
  into a normal build).

The seam's own name (`TrojanRecorder`, `TrojanSession`,
`TrojanRefinement`) is deliberately NOT gated: main-source call
sites are supposed to reference it — what they must never reach is
the implementation behind the trojan variant's half of it.

`audio.wav` is deliberately NOT a gated literal: the name predates
the recorder as the cloud-ASR multipart filename in main sources.

Exit status: 0 = isolated, 1 = violation (CI red).
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

IMPL_SYMBOLS = ("TrojanStore", "TrojanJournal", "FileTrojanSession")
REGISTRY_LITERALS = ("meta.json", "getExternalFilesDir")
NOOP_FORBIDDEN = (
    "getExternalFilesDir",
    "FileOutputStream",
    "RandomAccessFile",
    "meta.json",
) + IMPL_SYMBOLS

SEAM_RELATIVE = Path(
    "java/com/marodriguezd/auratranscribe/trojan/TrojanRecorder.kt"
)
ALLOWED_ROOTS = ("app/src/trojan", "app/src/testTrojan")
SOURCE_SUFFIXES = (".kt", ".java")


def _word_re(token: str) -> re.Pattern:
    return re.compile(r"(?<![A-Za-z0-9_])" + re.escape(token) + r"(?![A-Za-z0-9_])")


def _is_allowed(path: Path, root: Path) -> bool:
    rel = path.relative_to(root).as_posix()
    return any(rel == base or rel.startswith(base + "/") for base in ALLOWED_ROOTS)


def find_containment_violations(root: Path) -> list[str]:
    """Impl symbols and registry literals outside the trojan roots."""
    violations: list[str] = []
    src = root / "app" / "src"
    if not src.is_dir():
        return [f"app/src not found under {root}"]
    symbol_res = {token: _word_re(token) for token in IMPL_SYMBOLS}
    for path in sorted(src.rglob("*")):
        if not path.is_file() or path.suffix not in SOURCE_SUFFIXES:
            continue
        if _is_allowed(path, root):
            continue
        text = path.read_text(encoding="utf-8", errors="replace")
        rel = path.relative_to(root).as_posix()
        for token, pattern in symbol_res.items():
            if pattern.search(text):
                violations.append(
                    f"{rel}: names the trojan implementation symbol "
                    f"'{token}' outside app/src/trojan"
                )
        for literal in REGISTRY_LITERALS:
            if literal in text:
                violations.append(
                    f"{rel}: uses the trojan registry literal "
                    f"'{literal}' outside app/src/trojan"
                )
    for path in sorted(src.rglob("AndroidManifest.xml")):
        if not path.is_file() or _is_allowed(path, root):
            continue
        text = path.read_text(encoding="utf-8", errors="replace")
        rel = path.relative_to(root).as_posix()
        for token, pattern in symbol_res.items():
            if pattern.search(text):
                violations.append(
                    f"{rel}: names the trojan implementation symbol "
                    f"'{token}' outside app/src/trojan"
                )
        for literal in REGISTRY_LITERALS:
            if literal in text:
                violations.append(
                    f"{rel}: uses the trojan registry literal "
                    f"'{literal}' outside app/src/trojan"
                )
    return violations


def find_noop_violations(root: Path) -> list[str]:
    """The inert seam files (debug/release) must stay inert."""
    violations: list[str] = []
    for variant in ("debug", "release"):
        seam = root / "app" / "src" / variant / SEAM_RELATIVE
        if not seam.is_file():
            violations.append(
                f"app/src/{variant}/{SEAM_RELATIVE.as_posix()}: "
                "the trojan seam file is missing from this variant"
            )
            continue
        text = seam.read_text(encoding="utf-8", errors="replace")
        for token in NOOP_FORBIDDEN:
            if token in text:
                violations.append(
                    f"app/src/{variant}/{SEAM_RELATIVE.as_posix()}: "
                    f"the inert seam names '{token}' — the no-op must "
                    "stay a no-op"
                )
    return violations


def find_wiring_violations(root: Path) -> list[str]:
    """The trojan source set and its Gradle wiring must exist."""
    violations: list[str] = []
    seam = root / "app" / "src" / "trojan" / SEAM_RELATIVE
    if not seam.is_file():
        violations.append(
            f"app/src/trojan/{SEAM_RELATIVE.as_posix()}: "
            "the trojan seam implementation is missing"
        )
    gradle = root / "app" / "build.gradle.kts"
    if not gradle.is_file():
        violations.append("app/build.gradle.kts not found")
        return violations
    text = gradle.read_text(encoding="utf-8", errors="replace")
    if 'create("trojan")' not in text:
        violations.append(
            'app/build.gradle.kts: the "trojan" build type is not declared'
        )
    if 'initWith(getByName("release"))' not in text:
        violations.append(
            "app/build.gradle.kts: the trojan build type does not "
            'initWith(getByName("release"))'
        )
    violations += _find_cross_wiring(text)
    return violations


def _find_cross_wiring(gradle_text: str) -> list[str]:
    """Added source paths must never pull the trojan tree into a build.

    The trojan source set exists by the default AGP layout, so the
    legitimate build file adds NO path pointing at `src/trojan`.
    Any `srcDir`/`from(` that does is cross-wiring, whichever
    variant it hangs from; and a `release`/`debug` source-set block
    that adds paths at all can pull the recorder in by a route
    that names no gated symbol.
    """
    violations: list[str] = []
    for match in re.finditer(r"(srcDirs?|from)\s*\(([^)]*)\)", gradle_text):
        if "src/trojan" in match.group(2):
            violations.append(
                "app/build.gradle.kts: "
                f"'{match.group(0)}' adds a path into src/trojan — "
                "cross-wiring a source set into the trojan tree"
            )
    for match in re.finditer(
        r"(?:getByName|named)\(\"(release|debug)\"\)\s*\{(.*?)\}",
        gradle_text,
        re.DOTALL,
    ):
        if "srcDir" in match.group(2) or "from(" in match.group(2):
            violations.append(
                "app/build.gradle.kts: the "
                f"'{match.group(1)}' source set adds paths — a "
                "release/debug source set must keep the default layout"
            )
    return violations


def run_checks(root: Path) -> list[str]:
    violations: list[str] = []
    violations += find_containment_violations(root)
    violations += find_noop_violations(root)
    violations += find_wiring_violations(root)
    return violations


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--root",
        type=Path,
        default=ROOT,
        help="repository root to scan (default: this script's repo root)",
    )
    args = parser.parse_args(argv)
    violations = run_checks(args.root)
    if violations:
        print("[CHECK-TROJAN-ISOLATION] FAIL:")
        for violation in violations:
            print(f"  - {violation}")
        return 1
    print("[CHECK-TROJAN-ISOLATION] PASS: the recorder stays in src/trojan")
    return 0


if __name__ == "__main__":
    sys.exit(main())
