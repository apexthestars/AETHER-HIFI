#!/usr/bin/env bash
# Pre-flight for the native build. Run from the project root BEFORE ./gradlew, in Termux:
#   bash tools/check-native.sh
# It checks the same things Gradle will need and compiles the test library once with plain CMake,
# so a toolchain problem shows up in seconds with a clear message instead of deep inside Gradle.
set -u
# Termux has no /tmp. Use TMPDIR if set, else $PREFIX/tmp, and make sure it exists so mktemp works.
TMP_BASE="${TMPDIR:-${PREFIX:-/data/data/com.termux/files/usr}/tmp}"
mkdir -p "$TMP_BASE"
export TMPDIR="$TMP_BASE"
NDK_VERSION="29.0.14206865"
ok()   { printf '  [ ok ] %s\n' "$*"; }
bad()  { printf '  [FAIL] %s\n' "$*"; FAILED=1; }
FAILED=0

[ -f local.properties ] || { echo "Run this from the project root (local.properties not found)."; exit 2; }
SDK=$(sed -n 's/^sdk\.dir=//p' local.properties | head -1)
CMAKE_DIR=$(sed -n 's/^cmake\.dir=//p' local.properties | head -1)
NDK="$SDK/ndk/$NDK_VERSION"

echo "1. local.properties"
[ -n "$SDK" ] && [ -d "$SDK" ] && ok "sdk.dir = $SDK" || bad "sdk.dir missing or not a folder"
if [ -n "$CMAKE_DIR" ]; then
  ok "cmake.dir = $CMAKE_DIR"
else
  bad "cmake.dir is not set. Add this line:  cmake.dir=${PREFIX:-/data/data/com.termux/files/usr}"
fi

echo "2. CMake and Ninja (the folder in cmake.dir must contain bin/cmake and bin/ninja)"
CMAKE_BIN="${CMAKE_DIR:+$CMAKE_DIR/bin/cmake}"; NINJA_BIN="${CMAKE_DIR:+$CMAKE_DIR/bin/ninja}"
[ -x "${CMAKE_BIN:-/nonexistent}" ] && ok "$("$CMAKE_BIN" --version | head -1)" || bad "no executable ${CMAKE_BIN:-<cmake.dir>/bin/cmake}"
[ -x "${NINJA_BIN:-/nonexistent}" ] && ok "ninja $("$NINJA_BIN" --version)" || bad "no executable ${NINJA_BIN:-<cmake.dir>/bin/ninja}"

echo "3. NDK $NDK_VERSION"
[ -f "$NDK/source.properties" ] && ok "$(grep -m1 Pkg.Revision "$NDK/source.properties")" || bad "$NDK/source.properties not found (build.gradle.kts ndkVersion must equal this folder name)"
[ -f "$NDK/build/cmake/android.toolchain.cmake" ] && ok "CMake toolchain file present" || bad "build/cmake/android.toolchain.cmake missing"
PREBUILT=$(ls "$NDK/toolchains/llvm/prebuilt" 2>/dev/null | tr '\n' ' ')
echo "       prebuilt host folders: ${PREBUILT:-none}"
CLANG=$(ls "$NDK"/toolchains/llvm/prebuilt/*/bin/clang 2>/dev/null | head -1)
if [ -n "$CLANG" ] && "$CLANG" --version >/dev/null 2>&1; then
  ok "clang runs on this device: $("$CLANG" --version | head -1)"
else
  bad "the NDK's clang does not run on this device. An NDK built for x86_64 Linux cannot run in Termux; use an aarch64/Termux build of the NDK"
fi

echo "4. Standalone CMake build of the test library (arm64-v8a, API 26)"
if [ "$FAILED" -eq 0 ]; then
  OUT=$(mktemp -d "$TMP_BASE/aether-cmake.XXXXXX")
  if "$CMAKE_BIN" -S audio/usbdirect/src/main/cpp -B "$OUT" -G Ninja \
       -DCMAKE_MAKE_PROGRAM="$NINJA_BIN" \
       -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
       -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
       >"$OUT/configure.log" 2>&1 && "$CMAKE_BIN" --build "$OUT" >"$OUT/build.log" 2>&1; then
    ok "built $(ls -la "$OUT"/libaether_usbdirect.so | awk '{print $5}') bytes: $OUT/libaether_usbdirect.so"
  else
    bad "CMake failed. Last lines:"; tail -n 15 "$OUT/configure.log" "$OUT/build.log" 2>/dev/null
  fi
else
  echo "       skipped: fix the failures above first"
fi

echo "5. Pure C++ tests (timing, sample packing, tone generator)"
TEST_LOG=$(mktemp "$TMP_BASE/aether-native-tests.XXXXXX")
if bash tools/run-native-tests.sh >"$TEST_LOG" 2>&1; then
  ok "$(tail -n 1 "$TEST_LOG")"
else
  bad "native tests failed:"; tail -n 15 "$TEST_LOG"
fi
rm -f "$TEST_LOG"

echo
[ "$FAILED" -eq 0 ] && echo "READY: now run ./gradlew :app:assembleDebug" || echo "NOT READY: send the [FAIL] lines above."
exit "$FAILED"
