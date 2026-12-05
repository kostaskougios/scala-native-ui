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

echo "Building libosui_jni.dylib for $ARCH ..."
clang -dynamiclib -arch "$ARCH" \
  -I"$JNI_INC" -I"$JNI_MD" \
  -framework AppKit \
  -o "$OUT_DIR/libosui_jni.dylib" \
  "$HERE/src/osui_macos.m"

echo "Built: $OUT_DIR/libosui_jni.dylib"