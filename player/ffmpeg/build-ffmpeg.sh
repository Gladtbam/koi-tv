#!/usr/bin/env bash
# 编译 Koi 用的 FFmpeg 静态库（armeabi-v7a、arm64-v8a），由 player:ffmpeg 的 buildFfmpeg 任务调用。
#
# 用法：build-ffmpeg.sh <NDK 目录> <输出目录> <minSdk> <工作目录>
# 输出：<输出目录>/<ABI>/{include,lib}
#
# 源码从 ffmpeg.org 下载并核对 SHA-256。只开启需要的编解码器，按 LGPL 编译（不加 --enable-gpl）。
# 改动这个文件（版本、编解码器、编译选项）会让 Gradle 重新编译 FFmpeg。
set -euo pipefail

FFMPEG_VERSION=9.1
FFMPEG_SHA256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433

# 名字要和 FfmpegLibrary.getCodecName 对上。
# 音频：不能透传、设备也解不了（没有解码器或超出它的能力）时由 FFmpeg 软解。
AUDIO_DECODERS=(aac ac3 eac3 dca truehd mlp flac alac opus vorbis mp3)
# 视频：设备的解码器解不了时由 FFmpeg 软解。H.264 主要是 High 10（Hi10P），HEVC 主要是老盒子不支持的 10 位；
# VC-1（蓝光）、MPEG-2（DVD、电视录像）、MPEG-4 Part 2（老的 AVI）是不少盒子没有硬解的格式。
VIDEO_DECODERS=(h264 hevc vc1 mpeg2video mpeg4)
DECODERS=("${AUDIO_DECODERS[@]}" "${VIDEO_DECODERS[@]}")
# 功放只支持杜比数字时，把解出的多声道 PCM 编成 AC-3 输出。
ENCODERS=(ac3)

ABIS=(armeabi-v7a arm64-v8a)

if [ $# -ne 4 ]; then
    echo "用法：$0 <NDK 目录> <输出目录> <minSdk> <工作目录>" >&2
    exit 2
fi
NDK="$1"
OUT="$2"
API="$3"
WORK="$4"

case "$(uname -s)" in
    Darwin) HOST=darwin-x86_64 ;; # Apple 芯片的 Mac 上 NDK 也用这个目录名
    Linux) HOST=linux-x86_64 ;;
    *) echo "不支持的系统：$(uname -s)" >&2; exit 1 ;;
esac
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST/bin"
if [ ! -x "$TOOLCHAIN/clang" ]; then
    echo "找不到 NDK 的编译器：$TOOLCHAIN/clang" >&2
    exit 1
fi
JOBS="$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)"

sha256() {
    if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

mkdir -p "$WORK"
TARBALL="$WORK/ffmpeg-$FFMPEG_VERSION.tar.xz"
if [ ! -f "$TARBALL" ] || [ "$(sha256 "$TARBALL")" != "$FFMPEG_SHA256" ]; then
    echo "下载 FFmpeg $FFMPEG_VERSION"
    curl -fsSL --retry 5 --retry-all-errors --retry-delay 3 -o "$TARBALL.part" "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz"
    mv "$TARBALL.part" "$TARBALL"
fi
if [ "$(sha256 "$TARBALL")" != "$FFMPEG_SHA256" ]; then
    echo "FFmpeg 源码的 SHA-256 不对" >&2
    exit 1
fi

SRC="$WORK/src"
rm -rf "$SRC"
mkdir -p "$SRC"
tar -xJf "$TARBALL" -C "$SRC" --strip-components=1

COMMON=(
    --target-os=android
    --enable-cross-compile
    --enable-static
    --disable-shared
    --enable-pic
    --disable-debug
    --disable-doc
    --disable-programs
    --disable-autodetect
    --disable-everything
    --disable-avdevice
    --disable-avformat
    --disable-avfilter
    --disable-swscale
    --enable-swresample
    --disable-symver
    # 片源可能是坏的或者有意做坏的：栈和内存写越界时马上停下，不接着跑。只有带数组的函数才检查，汇编不受影响
    --extra-cflags="-fstack-protector-strong -D_FORTIFY_SOURCE=2"
    --nm="$TOOLCHAIN/llvm-nm"
    --ar="$TOOLCHAIN/llvm-ar"
    --ranlib="$TOOLCHAIN/llvm-ranlib"
    --strip="$TOOLCHAIN/llvm-strip"
)
for decoder in "${DECODERS[@]}"; do
    COMMON+=(--enable-decoder="$decoder")
done
for encoder in "${ENCODERS[@]}"; do
    COMMON+=(--enable-encoder="$encoder")
done

rm -rf "$OUT"
for abi in "${ABIS[@]}"; do
    case "$abi" in
        armeabi-v7a)
            ARCH=(--arch=arm --cpu=armv7-a --extra-cflags="-march=armv7-a -mfloat-abi=softfp")
            TRIPLE=armv7a-linux-androideabi
            ;;
        arm64-v8a)
            ARCH=(--arch=aarch64 --cpu=armv8-a)
            TRIPLE=aarch64-linux-android
            ;;
    esac
    echo "编译 FFmpeg $FFMPEG_VERSION：$abi"
    BUILD="$WORK/build-$abi"
    rm -rf "$BUILD"
    mkdir -p "$BUILD"
    (
        cd "$BUILD"
        "$SRC/configure" \
            --prefix="$OUT/$abi" \
            --cc="$TOOLCHAIN/$TRIPLE$API-clang" \
            --cxx="$TOOLCHAIN/$TRIPLE$API-clang++" \
            "${ARCH[@]}" \
            "${COMMON[@]}" > configure.log
        # 视频软解靠多线程（按帧并行）和 NEON 才跟得上，缺了就停下
        for feature in HAVE_PTHREADS HAVE_NEON; do
            if ! grep -q "^#define $feature 1" config.h; then
                echo "FFmpeg 配置里没有启用 $feature（$abi）" >&2
                exit 1
            fi
        done
        make -j"$JOBS" > make.log
        make install > install.log
    )
done

{
    echo "FFmpeg $FFMPEG_VERSION"
    echo "audio decoders: ${AUDIO_DECODERS[*]}"
    echo "video decoders: ${VIDEO_DECODERS[*]}"
    echo "encoders: ${ENCODERS[*]}"
    echo "minSdk: $API"
} > "$OUT/BUILD_INFO"
rm -rf "$SRC" "$WORK"/build-*
echo "FFmpeg 编译完成：$OUT"
