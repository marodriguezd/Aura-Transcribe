#!/usr/bin/env python3
"""Publish Gradle unit-test failures as readable CI annotations.

The `Debug APK → Telegram` workflow runs `testDebugUnitTest` as a hard gate but
does not publish the Gradle log (its artifact only carries the dependency
license inventories). A red unit-test step therefore used to say nothing more
than "process completed with exit code 1", which cannot be diagnosed from the
checks API without admin access to the job log.

This reporter reads the JUnit XML that Gradle always writes under
`app/build/test-results/testDebugUnitTest/` and emits, for every failing or
erroring case:

  * an `::error title=<Class>.<method>::<first line>` annotation, and
  * a fenced block with the stack trace in the job summary.

When no XML exists the failure happened before any test ran — a compilation
error, a missing dependency, an OOM — so the tail of `gradle_test.log` is
reported instead. Exit status is always 0: this step only explains a failure
that has already turned the job red.

Usage: `python3 scripts/report_unit_test_failures.py` (from the repo root).
"""
from __future__ import annotations

import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

RESULTS_GLOB = "app/build/test-results/testDebugUnitTest/*.xml"
LOG_PATH = "gradle_test.log"
MAX_SUMMARY_DETAIL = 4000
MAX_LOG_LINES = 80
MAX_EXCERPT_CHARS = 6000

# Lines that identify why Gradle stopped, in the shapes Gradle and javac
# actually print them ("What went wrong", "Execution failed for task",
# "e: file.kt: (12, 3): unresolved reference", "Caused by: ..."). The task
# summary line ("12 actionable tasks: 12 executed") is deliberately not one of
# them: it says nothing about the cause.
ERROR_LINE_RE = re.compile(
    r"(?i)(error:|^e: |FAILURE:|What went wrong|Execution failed for task|"
    r"Could not resolve|Caused by:|\.java:\d+:|\.kt:\d+:)"
)


def escape_command_value(text: str) -> str:
    """Escape a value for a GitHub Actions workflow command."""
    return (
        (text or "")
        .replace("%", "%25")
        .replace("\r", " ")
        .replace("\n", " ")
    )


def first_line(text: str, fallback: str = "failed") -> str:
    for line in (text or "").splitlines():
        stripped = line.strip()
        if stripped:
            return stripped
    return fallback


def collect_failures(paths):
    """Returns [(test_name, detail)] for every failed/errored JUnit case."""
    failures = []
    for path in paths:
        try:
            root = ET.parse(path).getroot()
        except (ET.ParseError, OSError) as error:
            print(f"::warning title=UnitTestReport::could not read {path}: {error}")
            continue
        for case in root.iter("testcase"):
            class_name = case.get("classname") or "unknown"
            case_name = case.get("name") or "unknown"
            for node in list(case.findall("failure")) + list(case.findall("error")):
                detail = (node.text or node.get("message") or "").strip()
                failures.append((f"{class_name}.{case_name}", detail))
    return failures


def read_log(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as handle:
            return handle.read().splitlines()
    except OSError:
        return []


def collect_log_tail(path, limit=MAX_LOG_LINES):
    return [line for line in read_log(path) if line.strip()][-limit:]


def collect_error_excerpt(path):
    """The lines that explain a Gradle failure, or the log tail if none do.

    A `--stacktrace` run ends with dozens of framework stack frames, so a plain
    tail is dominated by lines that say nothing about the cause; the excerpt
    keeps the error-shaped lines and the `What went wrong` block instead.
    """
    lines = read_log(path)
    if not lines:
        return []

    excerpt = []
    for index, line in enumerate(lines):
        if not ERROR_LINE_RE.search(line):
            continue
        stripped = line.rstrip()
        excerpt.append(stripped)
        # "What went wrong" is followed by the failing task and its cause:
        # keep that block, stopping at the blank line that ends it (the
        # "12 actionable tasks" footer follows it and diagnoses nothing).
        if "What went wrong" in line:
            for following in lines[index + 1:index + 12]:
                if not following.strip():
                    break
                excerpt.append(following.rstrip())
    if not excerpt:
        return collect_log_tail(path)

    # Preserve order, drop exact duplicates, and cap the size so the excerpt
    # stays readable as a single annotation.
    seen = set()
    unique = []
    for line in excerpt:
        if line in seen:
            continue
        seen.add(line)
        unique.append(line)
    text = "\n".join(unique)
    return text[-MAX_EXCERPT_CHARS:].splitlines()


def write_summary(blocks):
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if not summary_path or not blocks:
        return
    with open(summary_path, "a", encoding="utf-8") as summary:
        summary.write("## Unit test failures\n\n")
        summary.write("\n".join(blocks))
        summary.write("\n")


def main():
    failures = collect_failures(sorted(glob.glob(RESULTS_GLOB)))
    summary_blocks = []

    if failures:
        for name, detail in failures:
            message = first_line(detail)
            print(f"::error title={escape_command_value(name)}::{escape_command_value(message)}")
            body = (detail or message)[:MAX_SUMMARY_DETAIL]
            summary_blocks.append(f"### {name}\n\n```text\n{body}\n```\n")
        print(
            f"::error title=UnitTests::{len(failures)} failing test(s); "
            "see the annotations and the job summary."
        )
    else:
        # Nothing in the JUnit XML means Gradle failed before/while running the
        # tests: compilation, dependency resolution, a configuration error, or
        # a crashed JVM. Publish the lines that name the cause.
        excerpt = collect_error_excerpt(LOG_PATH)
        if excerpt:
            print(f"::error title=UnitTestCompilation::{escape_command_value(excerpt[0])}")
            print(
                "::error title=GradleFailureLog::"
                + escape_command_value(" | ".join(excerpt[:40]))
            )
            summary_blocks.append(
                "Gradle failed before reporting any test result. Cause:\n\n"
                "```text\n" + "\n".join(excerpt) + "\n```\n"
            )
            tail = collect_log_tail(LOG_PATH)
            summary_blocks.append(
                "Last log lines:\n\n```text\n" + "\n".join(tail) + "\n```\n"
            )
        else:
            print("::error title=UnitTests::no test results and no Gradle log were produced.")
            print("No test results and no Gradle log were found.", file=sys.stderr)

    write_summary(summary_blocks)
    return 0


if __name__ == "__main__":
    sys.exit(main())
