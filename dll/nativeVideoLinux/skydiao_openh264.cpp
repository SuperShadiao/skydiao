// Linux OpenH264 视频解码 JNI 包装。
// 内置轻量 MP4/fMP4 解封装，H.264 解码使用 OpenH264 (BSD-2)，输出紧密排列的 RGBA。
// 所有耗时操作都在 Mp4Video 的后台解码线程中执行。

#include <jni.h>

#include <wels/codec_api.h>
#include <wels/codec_app_def.h>
#include <wels/codec_def.h>

#include "fmp4demux.hpp"

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <queue>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace {

constexpr jlong kEof = -1;
constexpr jlong kError = -2;
constexpr jlong kFormatChanged = -3;

thread_local std::string g_lastError;

void setLastError(const std::string& message) {
    g_lastError = message;
}

void clearLastError() {
    g_lastError.clear();
}

void debugLog(const char* message) {
    fprintf(stderr, "[skydiao-video] %s\n", message);
    fflush(stderr);
}

void appendStartCode(std::vector<uint8_t>& out) {
    out.push_back(0);
    out.push_back(0);
    out.push_back(0);
    out.push_back(1);
}

struct Decoder {
    FILE* file = nullptr;
    int width = 0;
    int height = 0;
    int64_t durationMicros = 0;
    unsigned lengthSize = 4;
    std::vector<uint8_t> spsPps;
    std::vector<skydiao_fmp4::Sample> samples;

    unsigned nextSample = 0;
    bool flushing = false;
    int consecutiveErrors = 0;
    int64_t skipBeforeUs = 0;

    ISVCDecoder* codec = nullptr;
    std::vector<uint8_t> sampleData;
    std::vector<uint8_t> annexb;
    std::priority_queue<uint64_t, std::vector<uint64_t>, std::greater<uint64_t>> timestamps;
    uint64_t lastTimestampUs = 0;
};

Decoder* fromHandle(jlong handle) {
    return reinterpret_cast<Decoder*>(static_cast<intptr_t>(handle));
}

bool initCodec(Decoder* d) {
    ISVCDecoder* codec = nullptr;
    if (WelsCreateDecoder(&codec) != 0 || codec == nullptr) {
        return false;
    }

    SDecodingParam param = {};
    param.sVideoProperty.eVideoBsType = VIDEO_BITSTREAM_AVC;
    param.eEcActiveIdc = ERROR_CON_DISABLE;
    param.uiTargetDqLayer = 0;

    if (codec->Initialize(&param) != 0) {
        WelsDestroyDecoder(codec);
        return false;
    }

    d->codec = codec;
    return true;
}

void destroyCodec(Decoder* d) {
    if (d->codec != nullptr) {
        d->codec->Uninitialize();
        WelsDestroyDecoder(d->codec);
        d->codec = nullptr;
    }
}

bool resetCodec(Decoder* d) {
    destroyCodec(d);
    return initCodec(d);
}

bool avccToAnnexB(const std::vector<uint8_t>& sample, unsigned lengthSize,
                  std::vector<uint8_t>& out) {
    size_t pos = 0;
    while (pos + lengthSize <= sample.size()) {
        uint32_t nalSize = 0;
        for (unsigned i = 0; i < lengthSize; ++i) {
            nalSize = (nalSize << 8) | sample[pos + i];
        }
        pos += lengthSize;

        if (nalSize == 0 || pos + nalSize > sample.size()) {
            return false;
        }

        appendStartCode(out);
        out.insert(out.end(), sample.begin() + static_cast<std::ptrdiff_t>(pos),
                   sample.begin() + static_cast<std::ptrdiff_t>(pos + nalSize));
        pos += nalSize;
    }
    return pos == sample.size() && out.size() > 4;
}

inline uint8_t clamp8(int value) {
    if (value < 0) {
        return 0;
    }
    if (value > 255) {
        return 255;
    }
    return static_cast<uint8_t>(value);
}

bool convertI420(const SBufferInfo& info, uint8_t* dst) {
    const int width = info.UsrData.sSystemBuffer.iWidth;
    const int height = info.UsrData.sSystemBuffer.iHeight;
    const int strideY = info.UsrData.sSystemBuffer.iStride[0];
    const int strideUv = info.UsrData.sSystemBuffer.iStride[1];
    if (width <= 0 || height <= 0 || info.pDst[0] == nullptr || info.pDst[1] == nullptr
            || info.pDst[2] == nullptr) {
        return false;
    }

    const uint8_t* yPlane = info.pDst[0];
    const uint8_t* uPlane = info.pDst[1];
    const uint8_t* vPlane = info.pDst[2];

    for (int y = 0; y < height; ++y) {
        const uint8_t* yRow = yPlane + static_cast<size_t>(y) * strideY;
        const uint8_t* uRow = uPlane + static_cast<size_t>(y >> 1) * strideUv;
        const uint8_t* vRow = vPlane + static_cast<size_t>(y >> 1) * strideUv;
        uint8_t* out = dst + static_cast<size_t>(y) * width * 4;

        for (int x = 0; x < width; ++x) {
            const int c = static_cast<int>(yRow[x]) - 16;
            const int d = static_cast<int>(uRow[x >> 1]) - 128;
            const int e = static_cast<int>(vRow[x >> 1]) - 128;

            out[x * 4 + 0] = clamp8((298 * c + 409 * e + 128) >> 8);
            out[x * 4 + 1] = clamp8((298 * c - 100 * d - 208 * e + 128) >> 8);
            out[x * 4 + 2] = clamp8((298 * c + 516 * d + 128) >> 8);
            out[x * 4 + 3] = 255;
        }
    }
    return true;
}

uint64_t popTimestamp(Decoder* d) {
    if (!d->timestamps.empty()) {
        uint64_t value = d->timestamps.top();
        d->timestamps.pop();
        d->lastTimestampUs = value;
        return value;
    }
    return d->lastTimestampUs;
}

jlong emitFrame(Decoder* d, const SBufferInfo& info, uint8_t* dst, uint64_t timestamp) {
    const int width = info.UsrData.sSystemBuffer.iWidth;
    const int height = info.UsrData.sSystemBuffer.iHeight;
    if (width <= 0 || height <= 0) {
        setLastError("decoded frame has invalid dimensions");
        return kError;
    }

    if (width != d->width || height != d->height) {
        d->width = width;
        d->height = height;
        // Java 侧会重新分配缓冲区，并丢弃这一帧
        return kFormatChanged;
    }

    if (!convertI420(info, dst)) {
        setLastError("I420 to RGBA conversion failed");
        return kError;
    }
    return static_cast<jlong>(timestamp);
}

bool sampleStartsWithSps(const std::vector<uint8_t>& sample, unsigned lengthSize) {
    if (lengthSize == 0 || sample.size() <= lengthSize) {
        return false;
    }
    return (sample[lengthSize] & 0x1F) == 7;
}

bool readSampleData(Decoder* d, const skydiao_fmp4::Sample& sample) {
    if (sample.size == 0) {
        return false;
    }
    d->sampleData.resize(sample.size);
    if (fseeko(d->file, static_cast<off_t>(sample.offset), SEEK_SET) != 0) {
        return false;
    }
    return fread(d->sampleData.data(), 1, sample.size, d->file) == sample.size;
}

jlong decodeFrame(Decoder* d, uint8_t* dst) {
    for (;;) {
        if (!d->flushing) {
            if (d->nextSample >= d->samples.size()) {
                d->flushing = true;
            } else {
                skydiao_fmp4::Sample sample = d->samples[d->nextSample++];
                if (!readSampleData(d, sample)) {
                    continue;
                }

                d->timestamps.push(sample.ptsUs > 0 ? static_cast<uint64_t>(sample.ptsUs) : 0);
                d->annexb.clear();
                // 同步帧如果自带 SPS/PPS 就不重复插入
                if (sample.sync && !sampleStartsWithSps(d->sampleData, d->lengthSize)) {
                    d->annexb.insert(d->annexb.end(), d->spsPps.begin(), d->spsPps.end());
                }
                if (!avccToAnnexB(d->sampleData, d->lengthSize, d->annexb)) {
                    d->timestamps.pop();
                    continue;
                }

                SBufferInfo info = {};
                DECODING_STATE state = d->codec->DecodeFrameNoDelay(
                        d->annexb.data(), static_cast<int>(d->annexb.size()), info.pDst, &info);

                if (state != dsErrorFree && info.iBufferStatus != 1) {
                    if (++d->consecutiveErrors > 8) {
                        setLastError("H.264 decode failed repeatedly (state="
                                     + std::to_string(static_cast<int>(state)) + ")");
                        return kError;
                    }
                    continue;
                }
                d->consecutiveErrors = 0;

                if (info.iBufferStatus == 1) {
                    uint64_t timestamp = popTimestamp(d);
                    if (static_cast<int64_t>(timestamp) < d->skipBeforeUs) {
                        continue;
                    }
                    d->skipBeforeUs = 0;
                    return emitFrame(d, info, dst, timestamp);
                }
                continue;
            }
        }

        // 输入结束后继续冲刷解码器内部缓存的帧
        SBufferInfo info = {};
        d->codec->DecodeFrameNoDelay(nullptr, 0, info.pDst, &info);
        if (info.iBufferStatus == 1) {
            uint64_t timestamp = popTimestamp(d);
            if (static_cast<int64_t>(timestamp) < d->skipBeforeUs) {
                continue;
            }
            d->skipBeforeUs = 0;
            return emitFrame(d, info, dst, timestamp);
        }
        return kEof;
    }
}

bool tryOpenOwn(Decoder* d, uint64_t fileSize) {
    skydiao_fmp4::VideoTrack track;
    if (!skydiao_fmp4::open(d->file, fileSize, track)) {
        return false;
    }

    d->width = track.width;
    d->height = track.height;
    d->lengthSize = track.lengthSize;
    d->spsPps = std::move(track.spsPps);
    d->samples = std::move(track.samples);

    int64_t duration = 0;
    for (const auto& sample : d->samples) {
        duration = std::max(duration, sample.ptsUs + sample.durationUs);
    }
    d->durationMicros = duration;
    return !d->samples.empty() && !d->spsPps.empty();
}

Decoder* openDecoder(const char* path) {
    clearLastError();
    auto* d = new Decoder();
    d->file = fopen(path, "rb");
    if (d->file == nullptr) {
        setLastError(std::string("fopen failed: ") + path);
        debugLog("fopen failed");
        delete d;
        return nullptr;
    }

    struct stat st = {};
    if (fstat(fileno(d->file), &st) != 0 || st.st_size <= 0) {
        setLastError("fstat failed or empty file");
        debugLog("fstat failed");
        fclose(d->file);
        delete d;
        return nullptr;
    }

    uint64_t fileSize = static_cast<uint64_t>(st.st_size);
    if (!tryOpenOwn(d, fileSize)) {
        setLastError("unsupported container or codec (only H.264 in MP4/fMP4)");
        debugLog("no supported H.264 video track");
        fclose(d->file);
        delete d;
        return nullptr;
    }

    if (!initCodec(d)) {
        setLastError("OpenH264 initialization failed");
        debugLog("OpenH264 init failed");
        fclose(d->file);
        delete d;
        return nullptr;
    }

    d->nextSample = 0;
    d->flushing = false;
    d->skipBeforeUs = 0;
    return d;
}

bool seekDecoder(Decoder* d, jlong positionMicros) {
    if (d->samples.empty()) {
        return false;
    }

    int64_t targetUs = std::max<jlong>(0, positionMicros);
    size_t index = 0;
    while (index < d->samples.size() && d->samples[index].dtsUs < targetUs) {
        ++index;
    }
    if (index >= d->samples.size()) {
        index = d->samples.size() - 1;
    }
    while (index > 0 && !d->samples[index].sync) {
        --index;
    }

    d->nextSample = static_cast<unsigned>(index);
    d->flushing = false;
    d->consecutiveErrors = 0;
    d->skipBeforeUs = targetUs;
    while (!d->timestamps.empty()) {
        d->timestamps.pop();
    }
    d->lastTimestampUs = static_cast<uint64_t>(targetUs);

    bool ok = resetCodec(d);
    if (!ok) {
        setLastError("failed to reset OpenH264 decoder while seeking");
    }
    return ok;
}

void closeDecoder(Decoder* d) {
    destroyCodec(d);
    if (d->file != nullptr) {
        fclose(d->file);
    }
    delete d;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeOpen(
        JNIEnv* env, jclass, jstring jpath) {
    if (jpath == nullptr) {
        return 0;
    }
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    if (path == nullptr) {
        return 0;
    }
    Decoder* decoder = openDecoder(path);
    env->ReleaseStringUTFChars(jpath, path);
    return decoder == nullptr ? 0 : static_cast<jlong>(reinterpret_cast<intptr_t>(decoder));
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeWidth(
        JNIEnv*, jclass, jlong handle) {
    Decoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : decoder->width;
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeHeight(
        JNIEnv*, jclass, jlong handle) {
    Decoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : decoder->height;
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDurationMicros(
        JNIEnv*, jclass, jlong handle) {
    Decoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : static_cast<jlong>(decoder->durationMicros);
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDecode(
        JNIEnv*, jclass, jlong handle, jlong dstAddress) {
    Decoder* decoder = fromHandle(handle);
    if (decoder == nullptr || decoder->codec == nullptr || dstAddress == 0) {
        return kError;
    }
    return decodeFrame(decoder, reinterpret_cast<uint8_t*>(static_cast<intptr_t>(dstAddress)));
}

JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeSeek(
        JNIEnv*, jclass, jlong handle, jlong positionMicros) {
    Decoder* decoder = fromHandle(handle);
    if (decoder == nullptr) {
        return JNI_FALSE;
    }
    return seekDecoder(decoder, positionMicros) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeLastError(
        JNIEnv* env, jclass) {
    if (g_lastError.empty()) {
        return nullptr;
    }
    return env->NewStringUTF(g_lastError.c_str());
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeClose(
        JNIEnv*, jclass, jlong handle) {
    Decoder* decoder = fromHandle(handle);
    if (decoder != nullptr) {
        closeDecoder(decoder);
    }
}

} // extern "C"
