package pers.XiaoShadiao.skydiao.utils.video;

import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/**
 * Windows Media Foundation H.264 解码器的 JNI 封装。
 * 仅支持 Windows x64；加载或解码失败时由上层渲染黑屏。
 */
public final class NativeVideoDecoder implements AutoCloseable {

    public static final long EOF = -1L;
    public static final long ERROR = -2L;
    public static final long FORMAT_CHANGED = -3L;

    private static final String DLL_RESOURCE = "/assets/skydiao/native/win64/skydiao_mfvideo.dll";

    private static Boolean available;
    private static boolean loadErrorLogged;

    private long handle;

    public static synchronized boolean isAvailable() {
        if (available == null) {
            available = tryLoad();
        }
        return available;
    }

    private static boolean tryLoad() {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
            if (!os.contains("win") || !(arch.equals("amd64") || arch.equals("x86_64"))) {
                return false;
            }

            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return false;
            }

            Path dir = mc.gameDirectory.toPath().resolve("skydiao").resolve("native");
            Files.createDirectories(dir);
            Path dll = dir.resolve("skydiao_mfvideo.dll");

            try (InputStream in = NativeVideoDecoder.class.getResourceAsStream(DLL_RESOURCE)) {
                if (in == null) {
                    return false;
                }
                byte[] data = in.readAllBytes();
                boolean unchanged = Files.isRegularFile(dll)
                        && Files.size(dll) == data.length
                        && Arrays.equals(Files.readAllBytes(dll), data);
                if (!unchanged) {
                    Files.write(dll, data);
                }
            }

            System.load(dll.toAbsolutePath().toString());
            return true;
        } catch (Throwable t) {
            if (!loadErrorLogged) {
                loadErrorLogged = true;
                ToolList.getInstance().log.error("无法加载 Media Foundation 视频解码器");
                ToolList.getInstance().log.catching(t);
            }
            return false;
        }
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

    public int width() {
        return handle == 0L ? 0 : nativeWidth(handle);
    }

    public int height() {
        return handle == 0L ? 0 : nativeHeight(handle);
    }

    public long durationMicros() {
        return handle == 0L ? 0L : nativeDurationMicros(handle);
    }

    /**
     * 解码下一帧，直接写入 target 的本地内存。target 必须是 direct buffer，容量至少 width*height*4。
     *
     * @return 帧时间戳（微秒）；{@link #EOF}、{@link #ERROR} 或 {@link #FORMAT_CHANGED}
     */
    public long decode(ByteBuffer target) {
        if (handle == 0L || target == null || !target.isDirect()) {
            return ERROR;
        }
        return nativeDecode(handle, MemoryUtil.memAddress(target));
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

    private static native int nativeWidth(long handle);

    private static native int nativeHeight(long handle);

    private static native long nativeDurationMicros(long handle);

    private static native long nativeDecode(long handle, long dstAddress);

    private static native boolean nativeSeek(long handle, long positionMicros);

    private static native void nativeClose(long handle);
}
