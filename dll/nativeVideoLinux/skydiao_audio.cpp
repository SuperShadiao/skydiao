// Linux/Android AAC 音频解码 JNI。
// MP4/fMP4 解封装复用 fmp4demux.hpp，AAC 解码使用 FDK-AAC，输出交错 16 位 PCM。
// 所有耗时操作都在 Mp4Audio 的后台音频线程中执行。

#include <jni.h>

#include "aacdecoder_lib.h"
#include "fmp4demux.hpp"

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace {

constexpr jint kEof = 0;
constexpr jint kError = -1;

// 解码器最多输出的样本数（HE-AAC 一帧 2048 样本 * 2 声道）
constexpr size_t kPcmCapacity = 8192;

thread_local std::string g_lastError;

void setLastError(const char* message) {
    g_lastError = message;
    fprintf(stderr, "[skydiao-audio] %s\n", message);
    fflush(stderr);
}

struct AudioDecoder {
    FILE* file = nullptr;
    int sampleRate = 0;
    int channels = 0;
    int64_t durationMicros = 0;
    std::vector<skydiao_fmp4::Sample> samples;
    std::vector<uint8_t> asc;

    HANDLE_AACDECODER codec = nullptr;
    std::vector<uint8_t> sampleData;
    std::vector<INT_PCM> pcm;
    size_t pcmFrames = 0;     // 当前解码帧包含的 INT_PCM 数量
    size_t pcmReadFrames = 0; // 已经送出的数量
    size_t nextSample = 0;
    int64_t skipBeforeUs = 0;
    int consecutiveErrors = 0;
    jlong lastTimestampMicros = 0;
};

AudioDecoder* fromHandle(jlong handle) {
    return reinterpret_cast<AudioDecoder*>(static_cast<intptr_t>(handle));
}

bool initCodec(AudioDecoder* d) {
    d->codec = aacDecoder_Open(TT_MP4_RAW, 1);
    if (d->codec == nullptr) {
        setLastError("aacDecoder_Open failed");
        return false;
    }
    if (!d->asc.empty()) {
        UCHAR* asc = d->asc.data();
        UINT size = static_cast<UINT>(d->asc.size());
        if (aacDecoder_ConfigRaw(d->codec, &asc, &size) != AAC_DEC_OK) {
            setLastError("aacDecoder_ConfigRaw failed");
            aacDecoder_Close(d->codec);
            d->codec = nullptr;
            return false;
        }
    }
    // 多声道音轨降混为立体声，OpenAL 设备只接受 1/2 声道
    int outputChannels = d->channels > 2 ? 2 : d->channels;
    if (outputChannels > 0) {
        aacDecoder_SetParam(d->codec, AAC_PCM_MAX_OUTPUT_CHANNELS, outputChannels);
    }
    return true;
}

void destroyCodec(AudioDecoder* d) {
    if (d->codec != nullptr) {
        aacDecoder_Close(d->codec);
        d->codec = nullptr;
    }
}

bool readSampleData(AudioDecoder* d, const skydiao_fmp4::Sample& sample) {
    if (sample.size == 0) {
        return false;
    }
    d->sampleData.resize(sample.size);
    if (fseeko(d->file, static_cast<off_t>(sample.offset), SEEK_SET) != 0) {
        return false;
    }
    return fread(d->sampleData.data(), 1, sample.size, d->file) == sample.size;
}

/**
 * 送入一个 AAC access unit 并解出一帧 PCM。
 * 失败时返回 false（当前样本损坏或还需要更多数据）。
 */
bool decodeSample(AudioDecoder* d) {
    UCHAR* input[] = { d->sampleData.data() };
    UINT size[] = { static_cast<UINT>(d->sampleData.size()) };
    UINT valid = static_cast<UINT>(d->sampleData.size());

    if (aacDecoder_Fill(d->codec, input, size, &valid) != AAC_DEC_OK) {
        return false;
    }

    AAC_DECODER_ERROR err = aacDecoder_DecodeFrame(
            d->codec, d->pcm.data(), static_cast<INT>(d->pcm.size()), 0);
    if (err == AAC_DEC_NOT_ENOUGH_BITS) {
        return false;
    }
    if (err != AAC_DEC_OK) {
        return false;
    }

    CStreamInfo* info = aacDecoder_GetStreamInfo(d->codec);
    if (info == nullptr || info->frameSize <= 0 || info->numChannels <= 0) {
        return false;
    }
    d->pcmFrames = static_cast<size_t>(info->frameSize) * static_cast<size_t>(info->numChannels);
    d->pcmReadFrames = 0;
    if (info->sampleRate > 0) {
        d->sampleRate = info->sampleRate;
    }
    if (info->numChannels > 0) {
        d->channels = info->numChannels;
    }
    return true;
}

size_t findSampleIndex(const std::vector<skydiao_fmp4::Sample>& samples, int64_t timeUs) {
    size_t lo = 0;
    size_t hi = samples.size();
    while (lo < hi) {
        size_t mid = (lo + hi) / 2;
        const skydiao_fmp4::Sample& sample = samples[mid];
        if (static_cast<int64_t>(sample.ptsUs) + static_cast<int64_t>(sample.durationUs) <= timeUs) {
            lo = mid + 1;
        } else {
            hi = mid;
        }
    }
    return lo;
}

AudioDecoder* openAudio(const char* path) {
    AudioDecoder* d = new AudioDecoder();
    d->file = fopen(path, "rb");
    if (d->file == nullptr) {
        setLastError("fopen failed");
        delete d;
        return nullptr;
    }

    struct stat st = {};
    if (fstat(fileno(d->file), &st) != 0 || st.st_size <= 0) {
        setLastError("fstat failed or empty file");
        fclose(d->file);
        delete d;
        return nullptr;
    }

    skydiao_fmp4::VideoTrack video;
    skydiao_fmp4::AudioTrack audio;
    if (!skydiao_fmp4::open(d->file, static_cast<uint64_t>(st.st_size), video, &audio)) {
        setLastError("no playable video/audio track");
        fclose(d->file);
        delete d;
        return nullptr;
    }
    if (audio.sampleRate <= 0 || audio.channels <= 0 || audio.samples.empty() || audio.asc.empty()) {
        setLastError("audio track not found");
        fclose(d->file);
        delete d;
        return nullptr;
    }

    d->sampleRate = audio.sampleRate;
    d->channels = audio.channels > 2 ? 2 : audio.channels;
    d->asc = std::move(audio.asc);
    d->samples = std::move(audio.samples);
    d->pcm.resize(kPcmCapacity);

    for (const skydiao_fmp4::Sample& sample : d->samples) {
        int64_t end = static_cast<int64_t>(sample.ptsUs) + static_cast<int64_t>(sample.durationUs);
        d->durationMicros = std::max(d->durationMicros, end);
    }

    if (!initCodec(d)) {
        fclose(d->file);
        delete d;
        return nullptr;
    }

    // 预解码第一帧，拿到 FDK 实际输出的采样率/声道（HE-AAC 会与 ASC 核心采样率不同）
    while (d->nextSample < d->samples.size()) {
        const skydiao_fmp4::Sample sample = d->samples[d->nextSample++];
        if (!readSampleData(d, sample)) {
            continue;
        }
        if (!decodeSample(d)) {
            continue;
        }
        d->lastTimestampMicros = sample.ptsUs;
        return d;
    }

    setLastError("failed to decode first audio sample");
    destroyCodec(d);
    fclose(d->file);
    delete d;
    return nullptr;
}

jint decodePcm(AudioDecoder* d, uint8_t* dst, jint maxBytes) {
    if (dst == nullptr || maxBytes <= 0) {
        return kError;
    }

    for (;;) {
        if (d->pcmReadFrames < d->pcmFrames) {
            size_t availableBytes = (d->pcmFrames - d->pcmReadFrames) * sizeof(INT_PCM);
            size_t copySize = std::min(availableBytes, static_cast<size_t>(maxBytes));
            memcpy(dst, reinterpret_cast<uint8_t*>(d->pcm.data())
                    + d->pcmReadFrames * sizeof(INT_PCM), copySize);
            d->pcmReadFrames += copySize / sizeof(INT_PCM);
            return static_cast<jint>(copySize);
        }

        if (d->nextSample >= d->samples.size()) {
            return kEof;
        }

        const skydiao_fmp4::Sample sample = d->samples[d->nextSample++];
        if (!readSampleData(d, sample) || !decodeSample(d)) {
            if (++d->consecutiveErrors > 16) {
                setLastError("AAC decode failed repeatedly");
                return kError;
            }
            continue;
        }
        d->consecutiveErrors = 0;
        d->lastTimestampMicros = sample.ptsUs;

        if (d->skipBeforeUs > 0 && sample.ptsUs < d->skipBeforeUs) {
            d->pcmFrames = 0;
            d->pcmReadFrames = 0;
            continue;
        }
        d->skipBeforeUs = 0;
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeOpen(
        JNIEnv* env, jclass, jstring jpath) {
    if (jpath == nullptr) {
        return 0;
    }
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    if (path == nullptr) {
        return 0;
    }
    AudioDecoder* decoder = openAudio(path);
    env->ReleaseStringUTFChars(jpath, path);
    return decoder == nullptr ? 0 : static_cast<jlong>(reinterpret_cast<intptr_t>(decoder));
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSampleRate(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : decoder->sampleRate;
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeChannels(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : decoder->channels;
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDurationMicros(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : decoder->durationMicros;
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDecode(
        JNIEnv*, jclass, jlong handle, jlong dstAddress, jint maxBytes) {
    AudioDecoder* decoder = fromHandle(handle);
    if (decoder == nullptr) {
        return kError;
    }
    return decodePcm(decoder, reinterpret_cast<uint8_t*>(static_cast<intptr_t>(dstAddress)), maxBytes);
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeTimestampMicros(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = fromHandle(handle);
    return decoder == nullptr ? 0 : decoder->lastTimestampMicros;
}

JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSeek(
        JNIEnv*, jclass, jlong handle, jlong positionMicros) {
    AudioDecoder* decoder = fromHandle(handle);
    if (decoder == nullptr) {
        return JNI_FALSE;
    }

    size_t index = findSampleIndex(decoder->samples, positionMicros);
    size_t start = index >= decoder->samples.size() ? decoder->samples.size()
            : (index > 2 ? index - 2 : 0);

    destroyCodec(decoder);
    decoder->pcmFrames = 0;
    decoder->pcmReadFrames = 0;
    decoder->nextSample = start;
    decoder->skipBeforeUs = positionMicros;
    decoder->consecutiveErrors = 0;

    return initCodec(decoder) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeClose(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = fromHandle(handle);
    if (decoder == nullptr) {
        return;
    }
    destroyCodec(decoder);
    if (decoder->file != nullptr) {
        fclose(decoder->file);
    }
    delete decoder;
}

} // extern "C"
