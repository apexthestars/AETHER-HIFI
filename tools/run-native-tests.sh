#!/usr/bin/env bash
# Runs the native tests with the compiler on this machine (Termux: pkg install clang; PC: g++ or clang++).
#  1. Pure tests: timing, feedback, hashing, MD5, ring buffer, sample packing, tone generator. Always run.
#  2. FLAC pipeline: real FLAC files from the reference `flac` encoder go through the decoder, the MD5 check and the
#     payload packing, and the bytes are compared with what `flac -d` writes. Runs when the `flac` command exists
#     (Termux: pkg install flac); otherwise it is skipped and says so.
set -eu
CXX="${CXX:-clang++}"
command -v "$CXX" >/dev/null 2>&1 || CXX=g++
# Termux has no /tmp: use TMPDIR or $PREFIX/tmp.
TMP_BASE="${TMPDIR:-${PREFIX:-/data/data/com.termux/files/usr}/tmp}"
mkdir -p "$TMP_BASE"
OUT="$(mktemp -d "$TMP_BASE/aether-native-tests.XXXXXX")"
trap 'rm -rf "$OUT"' EXIT
SRC=audio/usbdirect/src
# SANITIZE=address,undefined (or thread) builds the tests with that sanitizer. It caught a buffer overrun in a test during 3b-4.
SAN=""
if [ -n "${SANITIZE:-}" ]; then SAN="-fsanitize=$SANITIZE -g -fno-omit-frame-pointer"; echo "Sanitizer build: $SANITIZE"; fi

"$CXX" -std=c++17 -Wall -Wextra -O1 $SAN -o "$OUT/audio_core_test" $SRC/test/cpp/audio_core_test.cpp
"$OUT/audio_core_test"

if command -v flac >/dev/null 2>&1; then
  echo "FLAC pipeline tests (flac $(flac --version | awk '{print $2}'))"
  "$CXX" -std=c++17 -O2 -o "$OUT/gen_wav" $SRC/test/cpp/gen_wav.cpp
  FX="$OUT/fixtures"; mkdir -p "$FX"
  make_case() {  # name rate bits seconds
    "$OUT/gen_wav" "$2" "$3" 2 "$4" "$FX/$1.wav"
    flac -8 -V --silent --force -o "$FX/$1.flac" "$FX/$1.wav"
    flac -d --silent --force --force-raw-format --endian=little --sign=signed -o "$FX/$1.raw" "$FX/$1.flac"
  }
  make_case s16_44k 44100 16 6
  make_case s24_96k 96000 24 4
  make_case s24_192k 192000 24 3
  make_case s24_96k_b 96000 24 3
  "$CXX" -std=c++17 -Wall -Wextra -O2 $SAN -pthread -o "$OUT/flac_source_test" \
    $SRC/test/cpp/flac_source_test.cpp $SRC/main/cpp/flac_source.cpp -x c++ -w $SRC/main/cpp/dr_flac_impl.cpp
  "$OUT/flac_source_test" "$FX"
else
  echo "FLAC pipeline tests skipped: the 'flac' command is not installed (pkg install flac)."
fi
