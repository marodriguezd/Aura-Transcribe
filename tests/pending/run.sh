#!/usr/bin/env bash
# Runs the target bucket: the final test fleet that still has to go green.
#
# Each test file is compiled on its own, so a file whose production type does
# not exist yet counts as a FAIL for that file and never hides the others.
# Prints a single parseable line: TARGET PASS x/y
#
# Needs a JUnit 4 jar and an android.jar. Set them explicitly:
#   JUNIT_JAR=/path/junit-4.13.2.jar ANDROID_JAR=/path/android.jar bash tests/pending/run.sh
#
# android.jar alone does not carry AppCompat/Material. When the host has no
# Gradle, append their jars with EXTRA_CP and the non-transitive R jar with
# PROJECT_R_JAR; both are optional and empty by default.
set -uo pipefail

here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
out="$repo/build/target-tests"

tests=("$here"/java/com/marodriguezd/auratranscribe/*Test.java)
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

prod_cp="$ANDROID_JAR"
if [ -n "${PROJECT_R_JAR:-}" ]; then prod_cp="$prod_cp:$PROJECT_R_JAR"; fi
if [ -n "${EXTRA_CP:-}" ]; then prod_cp="$prod_cp:$EXTRA_CP"; fi

test_cp="$out/main:$JUNIT_JAR:$prod_cp"

source_roots=("$repo/app/src/main/java")
if [ -d "$repo/app/build/generated/source" ]; then
    source_roots+=("$repo/app/build/generated/source")
fi
if [ -n "${EXTRA_SOURCE_DIRS:-}" ]; then
    IFS=: read -r -a extra_roots <<<"$EXTRA_SOURCE_DIRS"
    source_roots+=("${extra_roots[@]}")
fi
mapfile -t sources < <(find "${source_roots[@]}" -name '*.java')
if ! javac -nowarn -d "$out/main" -cp "$prod_cp" -proc:none "${sources[@]}" 2>"$out/main.log"; then
    echo "TARGET BLOCKED 0/$total (production sources do not compile; see $out/main.log)"
    exit 2
fi

failures="$out/failures.log"
: >"$failures"
passed=0
for t in "${tests[@]}"; do
    name=$(basename "${t%.java}")
    if ! javac -nowarn -d "$out/tests" -cp "$test_cp" -proc:none "$t" 2>>"$failures"; then
        echo "FAIL $name (does not compile)"
        continue
    fi
    if java -cp "$out/tests:$test_cp" org.junit.runner.JUnitCore \
            "com.marodriguezd.auratranscribe.$name" >>"$failures" 2>&1; then
        passed=$((passed + 1))
    else
        echo "FAIL $name"
    fi
done

echo "TARGET PASS $passed/$total"
[ "$passed" -eq "$total" ]
