#!/bin/bash
# Compila la parte nativa: arm64 para el móvil (sin NDK, contra un libc de mentira) y x64 para las pruebas.
set -euo pipefail
cd "$(dirname "$0")/.."
ORT=/home/claude/gh/ortsrc/include/onnxruntime/core/session
JAVA=$(ls -d /usr/lib/jvm/java-*/include | head -1)
FLAGS="-shared -fPIC -O3 -ffast-math -fno-math-errno -fvisibility=hidden -Wall -Wno-unused-parameter -Wl,-soname,libhsocr.so"
mkdir -p out/arm64 out/x64
clang --target=aarch64-linux-android26 -nostdlib -fuse-ld=lld -shared -fPIC -Wl,-soname,libc.so -fno-builtin -w -o out/arm64/libc.so jni/stub/libc_stub.c
clang --target=aarch64-linux-android26 -nostdlib -nostdinc -isystem "$(clang -print-resource-dir)/include" -isystem jni/stub -I$ORT -I$JAVA -I$JAVA/linux \
  $FLAGS -fuse-ld=lld -Wl,-z,max-page-size=16384 -Wl,-z,now -Wl,-s -o jni/build/libhsocr.so jni/hsocr.c jni/build/libonnxruntime.so out/arm64/libc.so
clang -mavx2 -mfma $FLAGS -I$ORT -I$JAVA -I$JAVA/linux -o out/x64/libhsocr.so jni/hsocr.c out/x64/libonnxruntime.so.1 -Wl,-rpath,'$ORIGIN'
readelf -d jni/build/libhsocr.so | grep NEEDED; readelf --dyn-syms jni/build/libhsocr.so | grep -v " 0 NOTYPE\|^$"
