#!/usr/bin/env python3
"""Tests for scripts/report_unit_test_failures.py.

The reporter is what makes a red unit-test step readable from the checks API,
so its parsing and escaping rules are pinned here: failing and erroring cases
must both surface, workflow-command metacharacters must be escaped, an empty
result set must fall back to the Gradle log, and the process must always exit 0
(it explains a failure that has already happened).
"""
from __future__ import annotations

import io
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import report_unit_test_failures as reporter  # noqa: E402


def write_case(directory: Path, name: str, body: str) -> Path:
    path = directory / name
    path.write_text(body, encoding="utf-8")
    return path


FAILING_XML = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.marodriguezd.auratranscribe.ExampleTest" tests="2" failures="1" errors="1">
  <testcase classname="com.marodriguezd.auratranscribe.ExampleTest" name="testFails">
    <failure message="expected:&lt;1&gt; but was:&lt;2&gt;">java.lang.AssertionError: expected:&lt;1&gt; but was:&lt;2&gt;
    at com.marodriguezd.auratranscribe.ExampleTest.testFails(ExampleTest.java:42)</failure>
  </testcase>
  <testcase classname="com.marodriguezd.auratranscribe.ExampleTest" name="testErrors">
    <error message="boom 100%">java.lang.IllegalStateException: boom 100%
    at com.marodriguezd.auratranscribe.ExampleTest.testErrors(ExampleTest.java:7)</error>
  </testcase>
  <testcase classname="com.marodriguezd.auratranscribe.ExampleTest" name="testPasses"/>
</testsuite>
"""


class ReporterTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.dir = Path(self.temp.name)

    def tearDown(self):
        self.temp.cleanup()

    def run_reporter(self, paths, log_path=None):
        old_glob, old_log = reporter.RESULTS_GLOB, reporter.LOG_PATH
        old_summary = os.environ.get("GITHUB_STEP_SUMMARY")
        summary_file = self.dir / "summary.md"
        os.environ["GITHUB_STEP_SUMMARY"] = str(summary_file)
        reporter.RESULTS_GLOB = str(self.dir / "*.xml")
        reporter.LOG_PATH = str(log_path) if log_path else str(self.dir / "missing.log")
        output = io.StringIO()
        try:
            with redirect_stdout(output):
                code = reporter.main()
        finally:
            reporter.RESULTS_GLOB, reporter.LOG_PATH = old_glob, old_log
            if old_summary is None:
                os.environ.pop("GITHUB_STEP_SUMMARY", None)
            else:
                os.environ["GITHUB_STEP_SUMMARY"] = old_summary
        summary = summary_file.read_text(encoding="utf-8") if summary_file.exists() else ""
        return code, output.getvalue(), summary

    def test_reports_failure_and_error_cases(self):
        write_case(self.dir, "TEST-ExampleTest.xml", FAILING_XML)
        code, output, summary = self.run_reporter([FAILING_XML])

        self.assertEqual(0, code)
        self.assertIn(
            "::error title=com.marodriguezd.auratranscribe.ExampleTest.testFails::", output)
        self.assertIn(
            "::error title=com.marodriguezd.auratranscribe.ExampleTest.testErrors::", output)
        self.assertNotIn("testPasses", output)
        self.assertIn("2 failing test(s)", output)

    def test_escapes_workflow_command_metacharacters(self):
        write_case(self.dir, "TEST-ExampleTest.xml", FAILING_XML)
        _, output, _ = self.run_reporter([FAILING_XML])

        # A literal '%' and the newline in the stack trace must not break the
        # workflow command (GitHub reads everything after '::' as the message).
        self.assertIn("boom 100%25", output)
        annotation_lines = [line for line in output.splitlines() if line.startswith("::error title=")]
        self.assertTrue(annotation_lines)
        for line in annotation_lines:
            # One workflow command per line: the stack-trace newlines were
            # folded into spaces, so nothing is truncated at the first line.
            self.assertNotIn("\n", line)

    def test_writes_the_stack_trace_into_the_summary(self):
        write_case(self.dir, "TEST-ExampleTest.xml", FAILING_XML)
        _, _, summary = self.run_reporter([FAILING_XML])

        self.assertIn("Unit test failures", summary)
        self.assertIn("ExampleTest.testFails", summary)
        self.assertIn("ExampleTest.java:42", summary)

    def test_falls_back_to_the_gradle_log_when_no_xml_exists(self):
        log = self.dir / "gradle_test.log"
        log.write_text(
            "> Task :app:compileDebugUnitTestJavaWithJavac FAILED\n"
            "/repo/app/src/test/Foo.java:3: error: cannot find symbol\n",
            encoding="utf-8",
        )
        code, output, summary = self.run_reporter([], log_path=log)

        self.assertEqual(0, code)
        self.assertIn("::error title=UnitTestCompilation::", output)
        self.assertIn("cannot find symbol", output)
        self.assertIn("cannot find symbol", summary)

    def test_reports_the_what_went_wrong_block_not_the_task_summary(self):
        log = self.dir / "gradle_test.log"
        log.write_text(
            "\n".join([
                "* Try:",
                "Execute with --stacktrace",
                "",
                "FAILURE: Build failed with an exception.",
                "",
                "* What went wrong:",
                "Execution failed for task ':app:testDebugUnitTest'.",
                "> There were failing tests.",
                "",
                "12 actionable tasks: 12 executed",
            ])
            + "\n",
            encoding="utf-8",
        )
        code, output, summary = self.run_reporter([], log_path=log)

        self.assertEqual(0, code)
        self.assertIn("::error title=UnitTestCompilation::", output)
        self.assertIn("There were failing tests", summary)
        self.assertIn("testDebugUnitTest", summary)
        # The task-count footer is not a diagnosis: it must not become the
        # annotation that CI readers see.
        self.assertNotIn("::error title=UnitTestCompilation::12 actionable tasks", output)

    def test_never_fails_when_there_is_nothing_to_report(self):
        code, output, summary = self.run_reporter([])
        self.assertEqual(0, code)
        self.assertIn("no test results", output)
        self.assertEqual("", summary)

    def test_ignores_a_corrupt_xml_file(self):
        write_case(self.dir, "TEST-Broken.xml", "<testsuite><testcase>")
        code, output, _ = self.run_reporter([])
        self.assertEqual(0, code)
        self.assertIn("could not read", output)


if __name__ == "__main__":
    unittest.main()
