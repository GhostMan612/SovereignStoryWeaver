#!/bin/bash
# JVM test harness for SovereignStoryWeaver (this VM) — v2, structural fix for L-04.
#
# The v1 harness kept a hand-maintained MAIN_SRC list that predated main:
# it missed AmbientBed.kt (AmbienceGenerators needs it) and the #41 files,
# and the two-invocation compile could not see `internal` main members
# (CopyCXRayTest). v1 fails on main 4220b56 with 3 unresolved-reference
# errors before any test compiles. This version derives everything:
#  - MAIN set: every app/src/main .kt whose imports are all either
#    stub-covered (Context/ContentResolver/Cursor/Uri/
#    ParcelFileDescriptor/OpenableColumns/Os/OsConstants/Log +
#    libarchive) or from a library the harness provides (Kotlin stdlib,
#    kotlinx-coroutines, JDK, org.json, JUnit/Hamcrest, the project
#    itself). Anything else is a Gradle-only dependency (jsoup, Guava,
#    ML Kit, Godot, AndroidX, ...) and excludes the file. Anything else
#    is Android/Compose/Media3/Godot and is laptop/CI-only (Gradle
#    testDebugUnitTest, WO-008).
#  - ONE kotlinc invocation compiles stubs + derived main + tests together,
#    so `internal` main members are visible to tests (same module).
#  - Tests that fail to compile against the derived main set (they need an
#    Android-only main class, e.g. TtsFileRecorderTest -> TtsFileRecorder)
#    are excluded for exactly one retry and REPORTED as Gradle-only; a
#    failure in a MAIN file is a hard fail, never auto-excluded.
# No hand-maintained file list remains. CI (WO-008 Gradle jobs) is the
# authoritative gate; this harness is VM pre-flight only.
#
# Usage: run-jvm-tests.sh [TestClass ...]   (default: every discovered *Test)
# Env: STORYWEAVER_TOOLCHAIN (default ~/workspace/tmp/ve-toolchain)
#      STORYWEAVER_JVM_LIBS  (default ~/workspace/storyweaver/fix/lib)
#      REPO_ROOT             (default: the repo root, i.e. parent of scripts/)
#      OUT_DIR               (default: $REPO_ROOT/build/jvm-tests, gitignored)
# The toolchain (kotlinc + JDK 17) and the JVM libs (sqlite-jdbc, org.json,
# coroutines-test) are VM-local, not in the repo; set the two env vars to
# point at them on another machine.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="${REPO_ROOT:-$(dirname "$SCRIPT_DIR")}"
STUBS_DIR="${STUBS_DIR:-$SCRIPT_DIR/jvm-stubs}"
TC="${STORYWEAVER_TOOLCHAIN:-$HOME/workspace/tmp/ve-toolchain}"
LIBDIR="${STORYWEAVER_JVM_LIBS:-$HOME/workspace/storyweaver/fix/lib}"
OUT="${OUT_DIR:-$REPO_ROOT/build/jvm-tests}"
OUT_MAIN="$OUT/main"
OUT_TEST="$OUT/test"

JAVA="$TC/jdk-17.0.21+9/bin/java"
KOTLINC_JAR="$TC/kotlin-compiler-embeddable.jar"
COMPILER_CP="$KOTLINC_JAR:$TC/kotlin-stdlib.jar:$TC/annotations.jar:$TC/kotlinx-coroutines-core-jvm.jar"
CP="$TC/kotlin-stdlib.jar:$TC/kotlinx-coroutines-core-jvm.jar:$TC/junit.jar:$TC/hamcrest.jar:$LIBDIR/sqlite-jdbc-3.46.1.3.jar:$LIBDIR/json-20240303.jar:$LIBDIR/annotations-13.0.jar:$LIBDIR/kotlinx-coroutines-test-1.9.0.jar:$TC/kotlinx-coroutines-core.jar"

[ -d "$REPO_ROOT/app/src/main" ] || { echo "REPO_ROOT has no app/src/main: $REPO_ROOT"; exit 1; }
[ -d "$TC/jdk-17.0.21+9" ] || { echo "Toolchain not found: $TC (set STORYWEAVER_TOOLCHAIN)"; exit 1; }
[ -f "$LIBDIR/sqlite-jdbc-3.46.1.3.jar" ] || { echo "JVM libs not found: $LIBDIR (set STORYWEAVER_JVM_LIBS)"; exit 1; }

# The compilable main set is derived by scripts/derive-jvm-main.py (no hand
# list): a file is in iff every import is stub-covered or from a library the
# harness provides (see derive-jvm-main.py) AND every top-level name it
# references is declared in a file that is itself in the set (fixpoint).
DERIVE_PY="${DERIVE_PY:-$SCRIPT_DIR/derive-jvm-main.py}"
mkdir -p "$OUT"
MAIN_SRC=($(python3 "$DERIVE_PY" "$REPO_ROOT/app/src/main/kotlin" 2> "$OUT/derive-excluded.txt"))
echo "== derived main files: ${#MAIN_SRC[@]} (excluded: see $OUT/derive-excluded.txt) =="
TEST_ALL=($(find "$REPO_ROOT/app/src/test" -name '*.kt' | sort))
STUBS=($(find "$STUBS_DIR" -name '*.kt' | sort))

compile_all() {
  local tests=("$@")
  rm -rf "$OUT_MAIN" "$OUT_TEST"
  mkdir -p "$OUT_MAIN" "$OUT_TEST"
  "$JAVA" -cp "$COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -jvm-target 17 -no-stdlib -cp "$CP" -d "$OUT_MAIN" \
    "${STUBS[@]}" "${MAIN_SRC[@]}" "${tests[@]}" > "$OUT/jvm-compile.log" 2>&1
}

TEST_SRC=("${TEST_ALL[@]}")
compile_all "${TEST_SRC[@]}" || {
  echo "-- first compile failed; checking whether only test files error --"
  if grep -E "error:" "$OUT/jvm-compile.log" | grep -q "app/src/main/kotlin"; then
    echo "MAIN COMPILE ERRORS (hard fail):"
    grep -E "error:" "$OUT/jvm-compile.log" | grep "app/src/main/kotlin" || true
    exit 1
  fi
  # Exclude exactly the test files the compiler flagged, once.
  mapfile -t BAD_TESTS < <(grep -E "error:" "$OUT/jvm-compile.log" | grep -oE "app/src/test/kotlin/[^:]+\.kt" | sort -u)
  if [ "${#BAD_TESTS[@]}" -eq 0 ]; then
    echo "compile failed with no identifiable test file:"
    grep -E "error:" "$OUT/jvm-compile.log" | head -20
    exit 1
  fi
  echo "-- JVM-skipped tests (need Android/Gradle, run in CI testDebugUnitTest): --"
  for b in "${BAD_TESTS[@]}"; do echo "   $b"; done
  TEST_SRC=()
  for t in "${TEST_ALL[@]}"; do
    skip=0
    for b in "${BAD_TESTS[@]}"; do
      case "$t" in *"$b") skip=1;; esac
    done
    [ "$skip" -eq 0 ] && TEST_SRC+=("$t")
  done
  echo "-- retrying with ${#TEST_SRC[@]} test files --"
  compile_all "${TEST_SRC[@]}" || {
    echo "RETRY COMPILE FAILED:"
    grep -E "error:" "$OUT/jvm-compile.log" | head -30
    exit 1
  }
  printf '%s\n' "${BAD_TESTS[@]}" > "$OUT/jvm-skipped-tests.txt"
}
echo "== compile clean =="

# Discover *Test classes from the compiled test sources.
if [ "$#" -gt 0 ]; then
  CLASSES=("$@")
else
  mapfile -t CLASSES < <(
    for t in "${TEST_SRC[@]}"; do
      pkg=$(grep -m1 '^package ' "$t" | sed 's/^package //')
      # grep exits 1 on files with no test class (e.g. JdbcSqlExecutor);
      # that must not kill the loop under set -euo pipefail.
      grep -oE '^class [A-Za-z0-9_]*Test' "$t" | sed "s/^class /$pkg./" || true
    done | sort -u
  )
fi
echo "== JUnit: ${#CLASSES[@]} classes (user.dir=$REPO_ROOT) =="
cd "$REPO_ROOT"
"$JAVA" -cp "$OUT_TEST:$OUT_MAIN:$CP" org.junit.runner.JUnitCore "${CLASSES[@]}"
