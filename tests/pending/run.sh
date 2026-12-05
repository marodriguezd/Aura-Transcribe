#!/usr/bin/env bash
# Runs the target bucket: the final test fleet that still has to go green.
#
# Each test file is compiled on its own, so a file whose production type does
# not exist yet counts as a FAIL for that file and never hides the others.
# Prints a single parseable line: TARGET PASS x/y
#
# Needs a JUnit 4 jar and an android.jar. Set them explicitly:
#   JUNIT_JAR=/path/junit-4.13.2.jar ANDROID_JAR=/path/android.jar bash tests/pending/run.sh
set -uo pipefail

here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
out="$repo/build/target-tests"

tests=("$here"/java/dev/notune/transcribe/*Test.java)
total=0
for t in "${tests[@]}"; do
    [ -e "$t" ] && total=$((total + 1))
done

if [ "$total" -eq 0 ]; then
    echo "TARGET PASS 0/0"
    exit 0
fi

if [ -z "${JUNIT_JAR:-}" ] || [ -z "${ANDROID_JAR:-}" ]; then
    echo "TARGET SKIPPED 0/$total (set JUNIT_JAR and ANDROID_JAR to run it)"
    exit 2
fi

rm -rf "$out"
mkdir -p "$out/main" "$out/tests"

mapfile -t sources < <(find "$repo/app/src/main/java" -name '*.java')
if ! javac -nowarn -d "$out/main" -cp "$ANDROID_JAR" -proc:none "${sources[@]}" 2>"$out/main.log"; then
    echo "TARGET BLOCKED 0/$total (production sources do not compile; see $out/main.log)"
    exit 2
fi

failures="$out/failures.log"
: >"$failures"
passed=0
for t in "${tests[@]}"; do
    name=$(basename "${t%.java}")
    if ! javac -nowarn -d "$out/tests" -cp "$out/main:$JUNIT_JAR" -proc:none "$t" 2>>"$failures"; then
        echo "FAIL $name (does not compile)"
        continue
    fi
    if java -cp "$out/main:$out/tests:$JUNIT_JAR" org.junit.runner.JUnitCore \
            "dev.notune.transcribe.$name" >>"$failures" 2>&1; then
        passed=$((passed + 1))
    else
        echo "FAIL $name"
    fi
done

echo "TARGET PASS $passed/$total"
[ "$passed" -eq "$total" ]
