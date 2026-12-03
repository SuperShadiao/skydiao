package pers.XiaoShadiao.skydiao.utils.video;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.file.Path;

/**
 * 音频解码器的 JNI 封装，输出 16 位交错 PCM。
 * Windows 使用 Media Foundation，Linux/Android 使用 FDK-AAC。
 */
public final class NativeAudioDecoder implements AutoCloseable {

    public static final int EOF = 0;
    public static final int ERROR = -1;
    public static final int FORMAT_CHANGED = -2;

    private long handle;

    public static boolean isAvailable() {
        // 音频解码已编译进各平台的原生库，原生库能加载即可用
        return NativeVideoDecoder.isAvailable();
    }

    public boolean open(Path file) {
        close();
        if (!isAvailable()) {
            return false;
        }
        handle = nativeOpen(file.toAbsolutePath().toString());
        return handle != 0L;
    }

    public boolean isOpen() {
        return handle != 0L;
    }

    public int sampleRate() {
        return handle == 0L ? 0 : nativeSampleRate(handle);
    }

    public int channels() {
        return handle == 0L ? 0 : nativeChannels(handle);
    }

    public long durationMicros() {
        return handle == 0L ? 0L : nativeDurationMicros(handle);
    }

    /**
     * 解码下一段 PCM，直接写入 target 的本地内存。
     *
     * @return 实际写入的字节数；{@link #EOF}、{@link #ERROR} 或 {@link #FORMAT_CHANGED}
     */
    public int decode(ByteBuffer target, int maxBytes) {
        if (handle == 0L || target == null || !target.isDirect() || maxBytes <= 0
                || target.capacity() < maxBytes) {
            return ERROR;
        }
        return nativeDecode(handle, MemoryUtil.memAddress(target), maxBytes);
    }

    /**
     * 最近一次解出的 PCM 片段的起始时间戳（微秒）。
     */
    public long timestampMicros() {
        return handle == 0L ? 0L : nativeTimestampMicros(handle);
    }

    public boolean seek(long positionMicros) {
        return handle != 0L && nativeSeek(handle, positionMicros);
    }

    @Override
    public void close() {
        if (handle != 0L) {
            nativeClose(handle);
            handle = 0L;
        }
    }

    private static native long nativeOpen(String path);

    private static native int nativeSampleRate(long handle);

    private static native int nativeChannels(long handle);

    private static native long nativeDurationMicros(long handle);

    private static native int nativeDecode(long handle, long dstAddress, int maxBytes);

    private static native long nativeTimestampMicros(long handle);

    private static native boolean nativeSeek(long handle, long positionMicros);

    private static native void nativeClose(long handle);
}
