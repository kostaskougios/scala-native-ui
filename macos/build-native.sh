#!/bin/bash
# Builds the macOS JNI native library (libosui_jni.dylib) from Objective-C.
#
# Usage: macos/build-native.sh
#
# The output is placed in macos/target/ which is on the test/example
# java.library.path so the Scala module can load it at runtime.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT_DIR="$HERE/target"
mkdir -p "$OUT_DIR"

JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home)}"
JNI_INC="$JAVA_HOME/include"
JNI_MD="$JAVA_HOME/include/darwin"

# Detect architecture (arm64 on Apple Silicon, x86_64 on Intel).
ARCH="$(uname -m)"

# The native module is split into one translation unit per widget
# (osui_<widget>.m) plus a shared core (osui_core.m) declared in
# osui_internal.h. Compile every source file into the one dylib.
SOURCES=( "$HERE"/src/*.m )

echo "Building libosui_jni.dylib for $ARCH from ${#SOURCES[@]} sources ..."
clang -dynamiclib -arch "$ARCH" \
  -I"$JNI_INC" -I"$JNI_MD" -I"$HERE/src" \
  -framework AppKit \
  -framework WebKit \
  -o "$OUT_DIR/libosui_jni.dylib" \
  "${SOURCES[@]}"

echo "Built: $OUT_DIR/libosui_jni.dylib"