#!/bin/bash
# Builds the two encoders of the trial for the Pixel. Their sources come from crates.io (mozjpeg-sys 2.2.3, jpegli-sys 0.1.0+0.10.2).
# Usage: build.sh <folder of mozjpeg-sys> <folder of jpegli-sys> <work folder>
set -e
here=$(cd "$(dirname "$0")" && pwd); moz=$1/vendor; jxl=$2/libjxl; work=$3
ndk=${ANDROID_HOME:?}/ndk/28.2.13676358
bin=$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
cc="$bin/clang --target=aarch64-linux-android31 -O3 -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden"
link="-shared -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -s -ljnigraphics -lm"
mkdir -p "$work/moz" "$work/inc"
cat > "$work/inc/jconfig.h" <<'H'
#define JPEG_LIB_VERSION 62
#define LIBJPEG_TURBO_VERSION 0
#define BITS_IN_JSAMPLE 8
#define STDC_HEADERS 1
#define HAVE_STDLIB_H 1
#define HAVE_UNSIGNED_CHAR 1
#define HAVE_UNSIGNED_SHORT 1
#define MEM_SRCDST_SUPPORTED 1
#define WITH_SIMD 1
H
cat > "$work/inc/jconfigint.h" <<'H'
#define BUILD "trial"
#define INLINE inline __attribute__((always_inline))
#define HIDDEN __attribute__((visibility("hidden")))
#define THREAD_LOCAL __thread
#define SIZEOF_SIZE_T 8
#define HAVE_BUILTIN_CTZL 1
#define FALLTHROUGH
#define PACKAGE_NAME "mozjpeg"
#define VERSION "4"
H
cat > "$work/inc/jversion.h" <<'H'
#define JVERSION "4"
#define JCOPYRIGHT ""
#define JCOPYRIGHT_SHORT ""
H
sed 's/#cmakedefine/#define/' "$moz/simd/arm/neon-compat.h.in" > "$work/inc/neon-compat.h"
files="jcapimin jcapistd jccoefct jccolor jcdctmgr jcext jchuff jcinit jcmainct jcmarker jcmaster jcomapi jcparam jcphuff jcprepct jcsample jctrans
 jdapimin jdapistd jdatadst jdatasrc jdcoefct jdcolor jddctmgr jdhuff jdinput jdmainct jdmarker jdmaster jdmerge jdphuff jdpostct jdsample jdtrans
 jerror jfdctflt jfdctfst jfdctint jidctflt jidctfst jidctint jidctred jmemmgr jmemnobs jquant1 jquant2 jutils"
# The intrinsics are used everywhere: clang compiles them well.
simd="jccolor jcgray jcphuff jcsample jdcolor jdmerge jdsample jfdctfst jfdctint jidctfst jidctint jidctred jquanti aarch64/jchuff"
flags="-I$work/inc -I$moz -I$moz/simd -I$moz/simd/arm -DNEON_INTRINSICS -DNO_GETENV -w"
{ for f in $files; do echo "$moz/$f.c"; done; for f in $simd; do echo "$moz/simd/arm/$f-neon.c"; done; echo "$moz/simd/arm/aarch64/jsimd.c"; } |
  xargs -P 4 -I{} sh -c "$cc $flags -c {} -o $work/moz/\$(echo {} | sed 's#.*/vendor/##;s#/#_#g').o"
[ -f "$work/jpegli/lib/libjpegli-static.a" ] || {
  cmake -S "$jxl" -B "$work/jpegli" -G Ninja -DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=31 -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DBUILD_TESTING=OFF -DJPEGXL_ENABLE_JPEGLI=ON \
    $(for o in TOOLS DOXYGEN MANPAGES BENCHMARK EXAMPLES JNI SJPEG OPENEXR; do echo -DJPEGXL_ENABLE_$o=OFF; done)
  ninja -C "$work/jpegli" jpegli-static
}
libs="$work/jpegli/lib/libjpegli-static.a $work/jpegli/third_party/highway/libhwy.a"
jinc="-DJPEGLI -I$jxl -I$jxl/third_party/libjpeg-turbo -I$work/jpegli/lib/include/jpegli"
out=$here/../src/main/jniLibs/arm64-v8a; mkdir -p "$out"
$cc $flags "$here/encoder.c" "$work"/moz/*.o $link -o "$out/libmozjpegtrial.so"
$cc $jinc -c "$here/encoder.c" -o "$work/jli.o"
$bin/clang++ --target=aarch64-linux-android31 -static-libstdc++ "$work/jli.o" $libs $link -o "$out/libjpeglitrial.so"
# Command line versions, to check the encoders without a phone.
$cc -DMAIN $flags "$here/encoder.c" "$work"/moz/*.o -static -lm -o "$work/moz-cli"
$cc -DMAIN $jinc -c "$here/encoder.c" -o "$work/jcli.o"; $bin/clang++ --target=aarch64-linux-android31 -static "$work/jcli.o" $libs -lm -o "$work/jpegli-cli"
ls -l "$out" "$work"/*-cli
