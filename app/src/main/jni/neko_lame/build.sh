#!/bin/bash
# Rebuilds libneko_lame.so (LAME 3.100 + JNI wrapper) for all Android ABIs.
# Requirements: Android NDK r26+ (set NDK below), curl, tar.
set -euo pipefail
NDK=${NDK:-/opt/android-sdk/ndk/30.0.16248370}
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
ROOT=$(cd "$(dirname "$0")/../../../.." && pwd)
WORK=${WORK:-/tmp/lame-build}
mkdir -p "$WORK" && cd "$WORK"
if [ ! -d lame-3.100 ]; then
  curl -sL -o lame.tar.gz https://deb.debian.org/debian/pool/main/l/lame/lame_3.100.orig.tar.gz
  tar xzf lame.tar.gz
fi
cat > config.h <<'CFG'
#ifndef LAME_CONFIG_H
#define LAME_CONFIG_H
#define STDC_HEADERS 1
#define HAVE_STRING_H 1
#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_ERRNO_H 1
#define HAVE_FCNTL_H 1
#define HAVE_LIMITS_H 1
#define HAVE_UNISTD_H 1
#define HAVE_MEMCPY 1
#define HAVE_STRCHR 1
#define HAVE_STRTOL 1
#define HAVE_ALLOCA 1
#define HAVE_ALLOCA_H 1
#define HAVE_GETTIMEOFDAY 1
#define SIZEOF_DOUBLE 8
#define SIZEOF_FLOAT 4
#define SIZEOF_INT 4
#define SIZEOF_LONG 4
#define SIZEOF_LONG_LONG 8
#define SIZEOF_SHORT 2
#define SIZEOF_UNSIGNED_INT 4
#define SIZEOF_UNSIGNED_LONG 4
#define SIZEOF_UNSIGNED_LONG_LONG 8
#define SIZEOF_UNSIGNED_SHORT 2
typedef float ieee754_float32_t;
typedef double ieee754_float64_t;
typedef long double ieee854_float80_t;
#define TAKEHIRO_IEEE754_HACK 1
#endif
CFG
build() {
  ABI=$1; CC=$2
  mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
  $TC/$CC -O3 -fPIC -shared -DNDEBUG -DHAVE_CONFIG_H -I"$WORK" \
    -I"$WORK/lame-3.100/include" -I"$WORK/lame-3.100/libmp3lame" -I"$WORK/lame-3.100/mpglib" \
    "$WORK"/lame-3.100/libmp3lame/*.c "$WORK"/lame-3.100/mpglib/*.c \
    "$ROOT/app/src/main/jni/neko_lame/neko_lame.c" \
    -o "$ROOT/app/src/main/jniLibs/$ABI/libneko_lame.so" \
    -lm -Wl,-z,max-page-size=16384 -Wl,--gc-sections -ffunction-sections -fdata-sections
  $TC/llvm-strip --strip-unneeded "$ROOT/app/src/main/jniLibs/$ABI/libneko_lame.so"
  echo "built $ABI"
}
build arm64-v8a aarch64-linux-android24-clang
build armeabi-v7a armv7a-linux-androideabi24-clang
build x86 i686-linux-android24-clang
build x86_64 x86_64-linux-android24-clang
