// Windows Media Foundation H.264 解码 JNI 包装。
// 只依赖系统自带的 Media Foundation，不引入任何第三方解码库。
// 输出统一为紧密排列的 RGBA（每像素 4 字节，alpha 固定 255）。

#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <mferror.h>
#include <emmintrin.h>
#include <jni.h>

#include <cstdint>
#include <cstring>
#include <vector>

namespace {

constexpr jlong kEof = -1;
constexpr jlong kError = -2;
constexpr jlong kFormatChanged = -3;

// GUID_NULL 需要额外链接 uuid.lib，这里直接用一个本地全零 GUID 代替
const GUID kNullGuid = {0, 0, 0, {0, 0, 0, 0, 0, 0, 0, 0}};

enum class PixelFormat {
    RGB32,
    NV12,
};

struct Decoder {
    IMFSourceReader* reader = nullptr;
    IMFMediaType* outputType = nullptr;
    PixelFormat format = PixelFormat::RGB32;
    int width = 0;
    int height = 0;
    int stride = 0;        // 字节数，可能为负（自底向上）
    LONGLONG duration = 0; // 100ns
};

INIT_ONCE g_initOnce = INIT_ONCE_STATIC_INIT;

BOOL CALLBACK initMediaFoundation(PINIT_ONCE, PVOID, PVOID*) {
    // 解码线程需要独立的 COM 初始化；RPC_E_CHANGED_MODE 表示线程已用其它模式初始化，可继续使用
    CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    MFStartup(MF_VERSION, MFSTARTUP_FULL);
    return TRUE;
}

Decoder* fromHandle(jlong handle) {
    return reinterpret_cast<Decoder*>(static_cast<intptr_t>(handle));
}

HRESULT refreshOutputType(Decoder* d) {
    if (d->outputType != nullptr) {
        d->outputType->Release();
        d->outputType = nullptr;
    }

    HRESULT hr = d->reader->GetCurrentMediaType(static_cast<DWORD>(MF_SOURCE_READER_FIRST_VIDEO_STREAM), &d->outputType);
    if (FAILED(hr)) {
        return hr;
    }

    UINT32 width = 0;
    UINT32 height = 0;
    hr = MFGetAttributeSize(d->outputType, MF_MT_FRAME_SIZE, &width, &height);
    if (FAILED(hr) || width == 0 || height == 0) {
        return FAILED(hr) ? hr : E_FAIL;
    }
    d->width = static_cast<int>(width);
    d->height = static_cast<int>(height);

    GUID subtype = {};
    if (SUCCEEDED(d->outputType->GetGUID(MF_MT_SUBTYPE, &subtype))) {
        d->format = (subtype == MFVideoFormat_NV12) ? PixelFormat::NV12 : PixelFormat::RGB32;
    }

    UINT32 stride = 0;
    if (FAILED(d->outputType->GetUINT32(MF_MT_DEFAULT_STRIDE, &stride)) || stride == 0) {
        stride = static_cast<UINT32>(d->format == PixelFormat::NV12 ? d->width : d->width * 4);
    }
    d->stride = static_cast<int32_t>(stride);
    return S_OK;
}

HRESULT configureOutput(Decoder* d) {
    IMFMediaType* type = nullptr;
    HRESULT hr = MFCreateMediaType(&type);
    if (FAILED(hr)) {
        return hr;
    }

    type->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
    type->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_RGB32);
    hr = d->reader->SetCurrentMediaType(static_cast<DWORD>(MF_SOURCE_READER_FIRST_VIDEO_STREAM), nullptr, type);

    if (FAILED(hr)) {
        // 部分系统/驱动没有 RGB32 转换器，回退到 NV12 自己转换
        type->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_NV12);
        hr = d->reader->SetCurrentMediaType(static_cast<DWORD>(MF_SOURCE_READER_FIRST_VIDEO_STREAM), nullptr, type);
        d->format = PixelFormat::NV12;
    } else {
        d->format = PixelFormat::RGB32;
    }

    type->Release();
    if (FAILED(hr)) {
        return hr;
    }
    return refreshOutputType(d);
}

inline void convertRgb32(const BYTE* src, int stride, int width, int height, BYTE* dst) {
    const bool bottomUp = stride < 0;
    const int absStride = bottomUp ? -stride : stride;

    for (int y = 0; y < height; ++y) {
        const BYTE* row = bottomUp
                ? src + static_cast<size_t>(height - 1 - y) * absStride
                : src + static_cast<size_t>(y) * absStride;
        BYTE* out = dst + static_cast<size_t>(y) * width * 4;

        int x = 0;
        // BGRA -> RGBA，SSE2 一次处理 4 个像素
        for (; x + 4 <= width; x += 4) {
            __m128i v = _mm_loadu_si128(reinterpret_cast<const __m128i*>(row + static_cast<size_t>(x) * 4));
            __m128i rb = _mm_and_si128(v, _mm_set1_epi32(0x00FF00FF));
            __m128i ga = _mm_and_si128(v, _mm_set1_epi32(static_cast<int>(0xFF00FF00)));
            rb = _mm_or_si128(_mm_slli_epi32(rb, 16), _mm_srli_epi32(rb, 16));
            __m128i rgba = _mm_or_si128(_mm_or_si128(rb, ga), _mm_set1_epi32(static_cast<int>(0xFF000000)));
            _mm_storeu_si128(reinterpret_cast<__m128i*>(out + static_cast<size_t>(x) * 4), rgba);
        }

        for (; x < width; ++x) {
            const BYTE* p = row + static_cast<size_t>(x) * 4;
            out[x * 4 + 0] = p[2];
            out[x * 4 + 1] = p[1];
            out[x * 4 + 2] = p[0];
            out[x * 4 + 3] = 255;
        }
    }
}

inline int clamp8(int value) {
    return value < 0 ? 0 : (value > 255 ? 255 : value);
}

inline void convertNv12(const BYTE* src, int stride, int width, int height, BYTE* dst) {
    const bool bottomUp = stride < 0;
    const int absStride = bottomUp ? -stride : stride;
    const BYTE* yPlane = src;
    const BYTE* uvPlane = src + static_cast<size_t>(absStride) * height;

    for (int y = 0; y < height; ++y) {
        const BYTE* yRow = bottomUp
                ? yPlane + static_cast<size_t>(height - 1 - y) * absStride
                : yPlane + static_cast<size_t>(y) * absStride;
        const int uvRowIndex = y >> 1;
        const BYTE* uvRow = bottomUp
                ? uvPlane + static_cast<size_t>((height >> 1) - 1 - uvRowIndex) * absStride
                : uvPlane + static_cast<size_t>(uvRowIndex) * absStride;
        BYTE* out = dst + static_cast<size_t>(y) * width * 4;

        for (int x = 0; x < width; ++x) {
            const int c = static_cast<int>(yRow[x]) - 16;
            const int d = static_cast<int>(uvRow[(x >> 1) * 2]) - 128;
            const int e = static_cast<int>(uvRow[(x >> 1) * 2 + 1]) - 128;

            out[x * 4 + 0] = static_cast<BYTE>(clamp8((298 * c + 409 * e + 128) >> 8));
            out[x * 4 + 1] = static_cast<BYTE>(clamp8((298 * c - 100 * d - 208 * e + 128) >> 8));
            out[x * 4 + 2] = static_cast<BYTE>(clamp8((298 * c + 516 * d + 128) >> 8));
            out[x * 4 + 3] = 255;
        }
    }
}

Decoder* openDecoder(const wchar_t* path) {
    Decoder* decoder = new Decoder();

    IMFAttributes* attributes = nullptr;
    MFCreateAttributes(&attributes, 2);
    if (attributes != nullptr) {
        // 允许 Source Reader 插入 Video Processor，把 NV12 转成 RGB32
        attributes->SetUINT32(MF_SOURCE_READER_ENABLE_ADVANCED_VIDEO_PROCESSING, TRUE);
    }

    HRESULT hr = MFCreateSourceReaderFromURL(path, attributes, &decoder->reader);
    if (attributes != nullptr) {
        attributes->Release();
    }
    if (FAILED(hr) || decoder->reader == nullptr) {
        delete decoder;
        return nullptr;
    }

    decoder->reader->SetStreamSelection(static_cast<DWORD>(MF_SOURCE_READER_ALL_STREAMS), FALSE);
    decoder->reader->SetStreamSelection(static_cast<DWORD>(MF_SOURCE_READER_FIRST_VIDEO_STREAM), TRUE);

    if (FAILED(configureOutput(decoder))) {
        decoder->reader->Release();
        delete decoder;
        return nullptr;
    }

    PROPVARIANT duration = {};
    if (SUCCEEDED(decoder->reader->GetPresentationAttribute(
            static_cast<DWORD>(MF_SOURCE_READER_MEDIASOURCE), MF_PD_DURATION, &duration))) {
        if (duration.vt == VT_UI8) {
            decoder->duration = static_cast<LONGLONG>(duration.uhVal.QuadPart);
        }
    }

    return decoder;
}

jlong decodeFrame(Decoder* d, BYTE* dst) {
    for (;;) {
        DWORD flags = 0;
        LONGLONG timestamp = 0;
        IMFSample* sample = nullptr;

        HRESULT hr = d->reader->ReadSample(
                static_cast<DWORD>(MF_SOURCE_READER_FIRST_VIDEO_STREAM),
                0,
                nullptr,
                &flags,
                &timestamp,
                &sample);

        if (FAILED(hr) || (flags & MF_SOURCE_READERF_ERROR) != 0) {
            if (sample != nullptr) {
                sample->Release();
            }
            return kError;
        }

        if ((flags & MF_SOURCE_READERF_ENDOFSTREAM) != 0) {
            if (sample != nullptr) {
                sample->Release();
            }
            return kEof;
        }

        if ((flags & MF_SOURCE_READERF_CURRENTMEDIATYPECHANGED) != 0) {
            if (sample != nullptr) {
                sample->Release();
            }
            return SUCCEEDED(refreshOutputType(d)) ? kFormatChanged : kError;
        }

        if (sample == nullptr) {
            continue;
        }

        IMFMediaBuffer* buffer = nullptr;
        hr = sample->ConvertToContiguousBuffer(&buffer);
        if (FAILED(hr)) {
            sample->Release();
            return kError;
        }

        BYTE* data = nullptr;
        DWORD maxLength = 0;
        DWORD currentLength = 0;
        hr = buffer->Lock(&data, &maxLength, &currentLength);

        if (SUCCEEDED(hr)) {
            if (dst != nullptr && d->width > 0 && d->height > 0) {
                if (d->format == PixelFormat::NV12) {
                    convertNv12(data, d->stride, d->width, d->height, dst);
                } else {
                    convertRgb32(data, d->stride, d->width, d->height, dst);
                }
            }
            buffer->Unlock();
        }

        buffer->Release();
        sample->Release();

        if (FAILED(hr)) {
            return kError;
        }
        return static_cast<jlong>(timestamp / 10); // 100ns -> us
    }
}

// ---------------------------------------------------------------- 音频解码

constexpr jint kAudioEof = 0;
constexpr jint kAudioError = -1;
constexpr jint kAudioFormatChanged = -2;

struct AudioDecoder {
    IMFSourceReader* reader = nullptr;
    IMFMediaType* outputType = nullptr;
    int sampleRate = 48000;
    int channels = 2;
    int blockAlign = 4;
    LONGLONG duration = 0;
    jlong lastTimestampMicros = 0;
    std::vector<BYTE> pending;
    size_t pendingOffset = 0;
};

AudioDecoder* audioFromHandle(jlong handle) {
    return reinterpret_cast<AudioDecoder*>(static_cast<intptr_t>(handle));
}

HRESULT refreshAudioType(AudioDecoder* d) {
    if (d->outputType != nullptr) {
        d->outputType->Release();
        d->outputType = nullptr;
    }

    HRESULT hr = d->reader->GetCurrentMediaType(
            static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM), &d->outputType);
    if (FAILED(hr)) {
        return hr;
    }

    UINT32 sampleRate = 0;
    UINT32 channels = 0;
    UINT32 bits = 0;
    d->outputType->GetUINT32(MF_MT_AUDIO_SAMPLES_PER_SECOND, &sampleRate);
    d->outputType->GetUINT32(MF_MT_AUDIO_NUM_CHANNELS, &channels);
    d->outputType->GetUINT32(MF_MT_AUDIO_BITS_PER_SAMPLE, &bits);

    // OpenAL 设备只接受 16 位单声道/立体声
    if (sampleRate == 0 || channels == 0 || channels > 2 || bits != 16) {
        return MF_E_INVALIDMEDIATYPE;
    }

    d->sampleRate = static_cast<int>(sampleRate);
    d->channels = static_cast<int>(channels);
    d->blockAlign = d->channels * 2;
    return S_OK;
}

AudioDecoder* openAudioDecoder(const wchar_t* path) {
    AudioDecoder* decoder = new AudioDecoder();
    HRESULT hr = MFCreateSourceReaderFromURL(path, nullptr, &decoder->reader);
    if (FAILED(hr) || decoder->reader == nullptr) {
        delete decoder;
        return nullptr;
    }

    decoder->reader->SetStreamSelection(static_cast<DWORD>(MF_SOURCE_READER_ALL_STREAMS), FALSE);
    decoder->reader->SetStreamSelection(static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM), TRUE);

    IMFMediaType* type = nullptr;
    hr = MFCreateMediaType(&type);
    if (FAILED(hr)) {
        decoder->reader->Release();
        delete decoder;
        return nullptr;
    }

    type->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Audio);
    type->SetGUID(MF_MT_SUBTYPE, MFAudioFormat_PCM);
    type->SetUINT32(MF_MT_AUDIO_BITS_PER_SAMPLE, 16);
    type->SetUINT32(MF_MT_AUDIO_SAMPLES_PER_SECOND, 48000);
    type->SetUINT32(MF_MT_AUDIO_NUM_CHANNELS, 2);
    type->SetUINT32(MF_MT_AUDIO_BLOCK_ALIGNMENT, 4);
    type->SetUINT32(MF_MT_AUDIO_AVG_BYTES_PER_SECOND, 48000 * 4);
    type->SetUINT32(MF_MT_ALL_SAMPLES_INDEPENDENT, TRUE);

    hr = decoder->reader->SetCurrentMediaType(
            static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM), nullptr, type);
    type->Release();

    if (FAILED(hr) || FAILED(refreshAudioType(decoder))) {
        decoder->reader->Release();
        delete decoder;
        return nullptr;
    }

    PROPVARIANT duration = {};
    if (SUCCEEDED(decoder->reader->GetPresentationAttribute(
            static_cast<DWORD>(MF_SOURCE_READER_MEDIASOURCE), MF_PD_DURATION, &duration))) {
        if (duration.vt == VT_UI8) {
            decoder->duration = static_cast<LONGLONG>(duration.uhVal.QuadPart);
        }
    }

    return decoder;
}

jint decodeAudio(AudioDecoder* d, BYTE* dst, jint maxBytes) {
    if (dst == nullptr || maxBytes <= 0) {
        return kAudioError;
    }

    // 上一次 sample 超过调用方缓冲区时, 先把剩余数据吐出去
    if (d->pendingOffset < d->pending.size()) {
        size_t available = d->pending.size() - d->pendingOffset;
        size_t copySize = available < static_cast<size_t>(maxBytes) ? available : static_cast<size_t>(maxBytes);
        memcpy(dst, d->pending.data() + d->pendingOffset, copySize);
        d->pendingOffset += copySize;
        if (d->pendingOffset >= d->pending.size()) {
            d->pending.clear();
            d->pendingOffset = 0;
        }
        return static_cast<jint>(copySize);
    }

    for (;;) {
        DWORD flags = 0;
        LONGLONG timestamp = 0;
        IMFSample* sample = nullptr;

        HRESULT hr = d->reader->ReadSample(
                static_cast<DWORD>(MF_SOURCE_READER_FIRST_AUDIO_STREAM),
                0,
                nullptr,
                &flags,
                &timestamp,
                &sample);

        if (FAILED(hr) || (flags & MF_SOURCE_READERF_ERROR) != 0) {
            if (sample != nullptr) {
                sample->Release();
            }
            return kAudioError;
        }

        if ((flags & MF_SOURCE_READERF_ENDOFSTREAM) != 0) {
            if (sample != nullptr) {
                sample->Release();
            }
            return kAudioEof;
        }

        if ((flags & MF_SOURCE_READERF_CURRENTMEDIATYPECHANGED) != 0) {
            if (sample != nullptr) {
                sample->Release();
            }
            return SUCCEEDED(refreshAudioType(d)) ? kAudioFormatChanged : kAudioError;
        }

        if (sample == nullptr) {
            continue;
        }

        IMFMediaBuffer* buffer = nullptr;
        hr = sample->ConvertToContiguousBuffer(&buffer);
        if (FAILED(hr)) {
            sample->Release();
            return kAudioError;
        }

        BYTE* data = nullptr;
        DWORD maxLength = 0;
        DWORD currentLength = 0;
        hr = buffer->Lock(&data, &maxLength, &currentLength);

        jint result = kAudioError;
        if (SUCCEEDED(hr) && currentLength > 0) {
            d->lastTimestampMicros = static_cast<jlong>(timestamp / 10);

            if (currentLength <= static_cast<DWORD>(maxBytes)) {
                memcpy(dst, data, currentLength);
                result = static_cast<jint>(currentLength);
            } else {
                // 缓冲区放不下, 剩余部分留到下一次调用
                d->pending.assign(data, data + currentLength);
                d->pendingOffset = 0;
                size_t copySize = static_cast<size_t>(maxBytes);
                memcpy(dst, d->pending.data(), copySize);
                d->pendingOffset = copySize;
                result = static_cast<jint>(copySize);
            }
        }

        if (SUCCEEDED(hr)) {
            buffer->Unlock();
        }
        buffer->Release();
        sample->Release();

        if (result != kAudioError) {
            return result;
        }
        return kAudioError;
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeOpen(
        JNIEnv* env, jclass, jstring jpath) {
    InitOnceExecuteOnce(&g_initOnce, initMediaFoundation, nullptr, nullptr);

    if (jpath == nullptr) {
        return 0;
    }

    const jchar* path = env->GetStringChars(jpath, nullptr);
    if (path == nullptr) {
        return 0;
    }

    // Windows 的 wchar_t 与 jchar 都是 16 位，直接复用，避免中文路径编码问题
    Decoder* decoder = openDecoder(reinterpret_cast<LPCWSTR>(path));
    env->ReleaseStringChars(jpath, path);

    if (decoder == nullptr) {
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(decoder));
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
    return decoder == nullptr ? 0 : static_cast<jlong>(decoder->duration / 10);
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDecode(
        JNIEnv*, jclass, jlong handle, jlong dstAddress) {
    Decoder* decoder = fromHandle(handle);
    if (decoder == nullptr) {
        return kError;
    }
    return decodeFrame(decoder, reinterpret_cast<BYTE*>(static_cast<intptr_t>(dstAddress)));
}

JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeSeek(
        JNIEnv*, jclass, jlong handle, jlong positionMicros) {
    Decoder* decoder = fromHandle(handle);
    if (decoder == nullptr || decoder->reader == nullptr) {
        return JNI_FALSE;
    }

    PROPVARIANT position = {};
    position.vt = VT_I8;
    position.hVal.QuadPart = positionMicros * 10;
    return SUCCEEDED(decoder->reader->SetCurrentPosition(kNullGuid, position)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeClose(
        JNIEnv*, jclass, jlong handle) {
    Decoder* decoder = fromHandle(handle);
    if (decoder == nullptr) {
        return;
    }
    if (decoder->outputType != nullptr) {
        decoder->outputType->Release();
    }
    if (decoder->reader != nullptr) {
        decoder->reader->Release();
    }
    delete decoder;
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeOpen(
        JNIEnv* env, jclass, jstring jpath) {
    InitOnceExecuteOnce(&g_initOnce, initMediaFoundation, nullptr, nullptr);

    if (jpath == nullptr) {
        return 0;
    }

    const jchar* path = env->GetStringChars(jpath, nullptr);
    if (path == nullptr) {
        return 0;
    }

    AudioDecoder* decoder = openAudioDecoder(reinterpret_cast<LPCWSTR>(path));
    env->ReleaseStringChars(jpath, path);
    return decoder == nullptr ? 0 : static_cast<jlong>(reinterpret_cast<intptr_t>(decoder));
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSampleRate(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = audioFromHandle(handle);
    return decoder == nullptr ? 0 : decoder->sampleRate;
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeChannels(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = audioFromHandle(handle);
    return decoder == nullptr ? 0 : decoder->channels;
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDurationMicros(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = audioFromHandle(handle);
    return decoder == nullptr ? 0 : static_cast<jlong>(decoder->duration / 10);
}

JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDecode(
        JNIEnv*, jclass, jlong handle, jlong dstAddress, jint maxBytes) {
    AudioDecoder* decoder = audioFromHandle(handle);
    if (decoder == nullptr) {
        return kAudioError;
    }
    return decodeAudio(decoder, reinterpret_cast<BYTE*>(static_cast<intptr_t>(dstAddress)), maxBytes);
}

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeTimestampMicros(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = audioFromHandle(handle);
    return decoder == nullptr ? 0 : decoder->lastTimestampMicros;
}

JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSeek(
        JNIEnv*, jclass, jlong handle, jlong positionMicros) {
    AudioDecoder* decoder = audioFromHandle(handle);
    if (decoder == nullptr || decoder->reader == nullptr) {
        return JNI_FALSE;
    }

    decoder->pending.clear();
    decoder->pendingOffset = 0;

    PROPVARIANT position = {};
    position.vt = VT_I8;
    position.hVal.QuadPart = positionMicros * 10;
    return SUCCEEDED(decoder->reader->SetCurrentPosition(kNullGuid, position)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeClose(
        JNIEnv*, jclass, jlong handle) {
    AudioDecoder* decoder = audioFromHandle(handle);
    if (decoder == nullptr) {
        return;
    }
    if (decoder->outputType != nullptr) {
        decoder->outputType->Release();
    }
    if (decoder->reader != nullptr) {
        decoder->reader->Release();
    }
    delete decoder;
}

} // extern "C"
