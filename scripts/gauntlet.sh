#!/usr/bin/env bash
# The Aura Transcribe gauntlet — the single verification command.
#
# Every verification this project has runs here, in this order:
#   1. format          cargo fmt --check
#   2. lint / analysis cargo clippy with warnings as errors
#   3. test suite      cargo test --workspace, then the Gradle JVM suite
#   4. guardrails      the Python gates in scripts/ (each with its tests)
#
# CI runs exactly this script in the validate job of both workflows
# (debug_telegram.yml, android_release.yml); there is no second list of
# steps to keep in sync. Locally it is the same command:
#
#   scripts/gauntlet.sh
#
# The Gradle binary is taken from $GRADLE_CMD (default ./gradlew) so an
# environment with a nonstandard Gradle route can inject its own:
#
#   GRADLE_CMD=~/workspace/gradle-ns.sh scripts/gauntlet.sh
#
# The tee'd log files (cargo_test.log, gradle_test.log,
# gradle_native_gate.log, gradle_native_build_gate.log) are the ones the
# workflows' failure-reporting steps read; keep their names stable.
#
# The script also writes gauntlet.log (repo root, gitignored): one
# timestamped line at the start and end of every phase and a closing
# line with the exit code, so a long or failed run is never a black
# box — the log's last timestamp is its proof of life (fleet rule,
# 2026-12-24). Both workflows upload the log as an artifact on every
# validate run, pass or fail. The checks, their order and the verdict
# are unchanged by the logging.
set -euo pipefail
cd "$(dirname "$0")/.."

GRADLE_CMD="${GRADLE_CMD:-./gradlew}"

LOG_FILE="gauntlet.log"
: >"$LOG_FILE"

stamp() { date '+%Y-%m-%dT%H:%M:%S%z'; }

# Phase lines go to stdout (the console / CI log) and to the log file.
log() {
  local line="[$(stamp)] $*"
  echo "$line"
  echo "$line" >>"$LOG_FILE"
}

GAUNTLET_START=$SECONDS
trap 'rc=$?; log "== gauntlet exit $rc after $((SECONDS - GAUNTLET_START))s =="; exit $rc' EXIT

log '== gauntlet start =='

PHASE_START=$SECONDS
log '== phase format — cargo fmt --check =='
cargo fmt --all -- --check
log "== phase format done in $((SECONDS - PHASE_START))s =="

PHASE_START=$SECONDS
log '== phase lint — cargo clippy (-D warnings) =='
cargo clippy --workspace --all-targets -- -D warnings
log "== phase lint done in $((SECONDS - PHASE_START))s =="

PHASE_START=$SECONDS
log '== phase rust tests — cargo test --workspace =='
cargo test --workspace 2>&1 | tee cargo_test.log
log "== phase rust tests done in $((SECONDS - PHASE_START))s =="

PHASE_START=$SECONDS
log '== phase guardrails — python gate tests, then the gates =='
for t in scripts/test_*.py; do
  python3 "$t"
done
for c in scripts/check_*.py; do
  python3 "$c"
done
python3 scripts/report_cargo_licenses.py --output build/reports/cargo-licenses.md
log "== phase guardrails done in $((SECONDS - PHASE_START))s =="

PHASE_START=$SECONDS
log "== phase gradle — license report, JVM tests, native gates ($GRADLE_CMD) =="
$GRADLE_CMD :app:generateLicenseReport
$GRADLE_CMD testDebugUnitTest --stacktrace 2>&1 | tee gradle_test.log
$GRADLE_CMD :app:validateDebugScreenshotTest --stacktrace 2>&1 | tee gradle_screenshot.log
$GRADLE_CMD verifyNativeAlignmentGate 2>&1 | tee gradle_native_gate.log
$GRADLE_CMD verifyNativeBuildDecision 2>&1 | tee gradle_native_build_gate.log
log "== phase gradle done in $((SECONDS - PHASE_START))s =="

printf '\nGAUNTLET OK\n'
