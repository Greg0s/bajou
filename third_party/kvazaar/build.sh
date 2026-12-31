#!/bin/bash
# Rebuilds data/src/main/jniLibs/*/libbajoukvazaar.so from the sources of kvazaar, an H.265 encoder.
# The results are committed: nobody needs the NDK to build the app.
# Usage, on Linux: ANDROID_HOME=... third_party/kvazaar/build.sh <empty work folder>
# With COMMAND_LINE=1, also builds a program that encodes raw pixels, to try each version with qemu.
set -euo pipefail
version=2.3.2 checksum=ddd0038696631ca5368d8e40efee36d2bbb805854b9b1dda8b12ea9b397ea951 ndk=28.2.13676358
here=$(cd "$(dirname "$0")" && pwd)
libs=$here/../../data/src/main/jniLibs
bin=${ANDROID_HOME:?}/ndk/$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$1"; work=$(cd "$1" && pwd)
curl -sSfL "https://codeload.github.com/ultravideo/kvazaar/tar.gz/refs/tags/v$version" -o "$work/source.tar.gz"
echo "$checksum  $work/source.tar.gz" | sha256sum -c --quiet
tar xzf "$work/source.tar.gz" -C "$work"
src=$work/kvazaar-$version/src
# Closing an encoder frees locks that were never made. Android stops the app the second time.
sed -i '/^  kvz_close_rdcost_outfiles();$/d' "$src/encoder.c"
if grep -q kvz_close_rdcost_outfiles "$src/encoder.c"; then echo "kvazaar changed: check how an encoder is closed" >&2; exit 1; fi

# build <Android ABI> <clang target>
build() {
    local abi=$1 dir=$work/$1
    mkdir -p "$dir" "$libs/$abi"
    # The path of the work folder must not change the result.
    local cc="$bin/clang --target=$2-android31 -std=gnu99 -O3 -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden -w
        -ffile-prefix-map=$work=. -DKVZ_BIT_DEPTH=8 -DKVZ_STATIC_LIB -DVERSION=\"$version\" -I$src -I$src/extras"
    local objects=() f o
    # The versions for each processor stay empty without the flags of that processor: only the plain one is used.
    for f in $(cd "$src" && ls *.c extras/libmd5.c strategies/*.c strategies/*/*.c | grep -vE '^(encmain|cli|yuv_io)\.c$'); do
        o=$dir/${f//\//_}.o; objects+=("$o")
        $cc -c "$src/$f" -o "$o" &
        while [ "$(jobs -rp | wc -l)" -ge "$(nproc)" ]; do wait -n; done
    done
    wait
    $cc "$here/encoder.c" "${objects[@]}" -shared -s -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -ljnigraphics -lm \
        -o "$libs/$abi/libbajoukvazaar.so"
    [ -z "${COMMAND_LINE:-}" ] || $cc -DCOMMAND_LINE "$here/encoder.c" "${objects[@]}" -static -lm -o "$dir/encoder"
}
build arm64-v8a aarch64-linux
build armeabi-v7a armv7a-linux
build x86_64 x86_64-linux
(cd "$libs" && sha256sum */libbajoukvazaar.so)
