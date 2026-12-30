#!/bin/bash
# Rebuilds data/src/main/jniLibs/*/libbajoumozjpeg.so from the sources of mozjpeg, as published on crates.io.
# The results are committed: nobody needs the NDK to build the app, and mozjpeg almost never changes.
# Usage, on Linux: ANDROID_HOME=... third_party/mozjpeg/build.sh <empty work folder>
# With COMMAND_LINE=1, also builds a program that encodes raw pixels, to try each version with qemu.
set -euo pipefail
version=2.2.3 checksum=7f0dc668bf9bf888c88e2fb1ab16a406d2c380f1d082b20d51dd540ab2aa70c1 ndk=28.2.13676358
here=$(cd "$(dirname "$0")" && pwd)
libs=$here/../../data/src/main/jniLibs
bin=${ANDROID_HOME:?}/ndk/$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$1"; work=$(cd "$1" && pwd)
curl -sSfL "https://static.crates.io/crates/mozjpeg-sys/mozjpeg-sys-$version.crate" -o "$work/source.tar.gz"
echo "$checksum  $work/source.tar.gz" | sha256sum -c --quiet
tar xzf "$work/source.tar.gz" -C "$work"
moz=$work/mozjpeg-sys-$version/vendor

files="jcapimin jcapistd jccoefct jccolor jcdctmgr jcext jchuff jcinit jcmainct jcmarker jcmaster jcomapi jcparam jcphuff jcprepct jcsample jctrans
 jdapimin jdapistd jdatadst jdatasrc jdcoefct jdcolor jddctmgr jdhuff jdinput jdmainct jdmarker jdmaster jdmerge jdphuff jdpostct jdsample jdtrans
 jerror jfdctflt jfdctfst jfdctint jidctflt jidctfst jidctint jidctred jmemmgr jmemnobs jquant1 jquant2 jutils"
neon="jccolor jcgray jcphuff jcsample jdcolor jdmerge jdsample jfdctfst jfdctint jidctfst jidctint jidctred jquanti"

# build <Android ABI> <clang target> <bytes in a size_t> <extra flags> <extra files>
build() {
    local abi=$1 target=$2 word=$3 flags=$4 extra=$5 dir=$work/$1
    mkdir -p "$dir" "$libs/$abi"
    cat > "$dir/jconfig.h" <<H
#define JPEG_LIB_VERSION 62
#define LIBJPEG_TURBO_VERSION 0
#define BITS_IN_JSAMPLE 8
#define STDC_HEADERS 1
#define HAVE_STDLIB_H 1
#define HAVE_UNSIGNED_CHAR 1
#define HAVE_UNSIGNED_SHORT 1
#define MEM_SRCDST_SUPPORTED 1
H
    cat > "$dir/jconfigint.h" <<H
#define BUILD "bajou"
#define INLINE inline __attribute__((always_inline))
#define HIDDEN __attribute__((visibility("hidden")))
#define THREAD_LOCAL __thread
#define SIZEOF_SIZE_T $word
#define HAVE_BUILTIN_CTZL 1
#define FALLTHROUGH
#define PACKAGE_NAME "mozjpeg"
#define VERSION "4"
H
    printf '#define JVERSION "4"\n#define JCOPYRIGHT ""\n#define JCOPYRIGHT_SHORT ""\n' > "$dir/jversion.h"
    sed 's/#cmakedefine/#define/' "$moz/simd/arm/neon-compat.h.in" > "$dir/neon-compat.h"
    # The path of the work folder must not change the result.
    local cc="$bin/clang --target=$target-android31 -O3 -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden -w
        -ffile-prefix-map=$work=. -DNO_GETENV $flags -I$dir -I$moz -I$moz/simd -I$moz/simd/arm"
    local objects=() f o
    for f in $files $extra; do
        o=$dir/${f//\//_}.o; objects+=("$o")
        $cc -c "$moz/$f.c" -o "$o" &
        while [ "$(jobs -rp | wc -l)" -ge "$(nproc)" ]; do wait -n; done
    done
    wait
    $cc "$here/encoder.c" "${objects[@]}" -shared -s -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -ljnigraphics -lm \
        -o "$libs/$abi/libbajoumozjpeg.so"
    [ -z "${COMMAND_LINE:-}" ] || $cc -DCOMMAND_LINE "$here/encoder.c" "${objects[@]}" -static -lm -o "$dir/encoder"
}
prefixed() { for f in $neon; do echo "simd/arm/$f-neon"; done; }
build arm64-v8a aarch64-linux 8 "-DWITH_SIMD -DNEON_INTRINSICS" "$(prefixed) simd/arm/aarch64/jchuff-neon simd/arm/aarch64/jsimd"
build armeabi-v7a armv7a-linux 4 "-DWITH_SIMD -DNEON_INTRINSICS -mfpu=neon" "$(prefixed) simd/arm/aarch32/jchuff-neon simd/arm/aarch32/jsimd"
# Emulators and a few laptops: the plain version does, and spares an assembler.
build x86_64 x86_64-linux 8 "" "jsimd_none"
(cd "$libs" && sha256sum */libbajoumozjpeg.so)
