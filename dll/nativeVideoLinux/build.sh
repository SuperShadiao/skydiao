#!/usr/bin/env bash
# 在 WSL/Linux 下编译 OpenH264 版视频解码库。
# 依赖：build-essential、libopenh264-dev（或自带 libopenh264.a）。
set -euo pipefail

cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/default-java}"
if [ ! -f "$JAVA_HOME/include/jni.h" ]; then
    JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
fi

OPENH264_A="${OPENH264_A:-/usr/lib/x86_64-linux-gnu/libopenh264.a}"
if [ ! -f "$OPENH264_A" ]; then
    OPENH264_A="$(find /usr/lib /usr/local/lib -name 'libopenh264.a' 2>/dev/null | head -n 1 || true)"
fi
if [ -z "${OPENH264_A:-}" ] || [ ! -f "$OPENH264_A" ]; then
    echo "找不到 libopenh264.a，请安装 libopenh264-dev 或设置 OPENH264_A" >&2
    exit 1
fi

FDK_DIR="${FDK_DIR:-/mnt/d/Android/fdk-aac-2.0.2}"
FDK_A="${FDK_A:-$FDK_DIR/build-linux/libfdk-aac.a}"
if [ ! -f "$FDK_A" ]; then
    echo "找不到 libfdk-aac.a，请先运行 build/build_fdk.sh 或设置 FDK_A" >&2
    exit 1
fi

OUT_DIR="../../src/main/resources/assets/skydiao/native/linux64"
mkdir -p "$OUT_DIR"

g++ -O2 -fPIC -shared -std=c++17 -s -pthread \
    -I"$JAVA_HOME/include" \
    -I"$JAVA_HOME/include/linux" \
    -I"$FDK_DIR/libAACdec/include" \
    -I"$FDK_DIR/libSYS/include" \
    skydiao_openh264.cpp \
    skydiao_audio.cpp \
    skydiao_jni.cpp \
    "$OPENH264_A" \
    "$FDK_A" \
    -Wl,-Bstatic -lstdc++ -Wl,-Bdynamic \
    -Wl,-soname,libskydiao_video.so \
    -lpthread -lm \
    -o "$OUT_DIR/libskydiao_video.so"

echo "已生成 $OUT_DIR/libskydiao_video.so"
ls -lh "$OUT_DIR/libskydiao_video.so"
