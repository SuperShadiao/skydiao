package pers.XiaoShadiao.skydiao.utils.video;

import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 视频解码器的 JNI 封装。
 * Windows 使用 Media Foundation，Linux 使用内置 MP4 解析 + OpenH264。
 * 加载或解码失败时由上层渲染黑屏。
 */
public final class NativeVideoDecoder implements AutoCloseable {

    public static final long EOF = -1L;
    public static final long ERROR = -2L;
    public static final long FORMAT_CHANGED = -3L;

    private static final String WINDOWS_RESOURCE =
            "/assets/skydiao/native/win64/skydiao_mfvideo.dll";
    private static final String LINUX_RESOURCE =
            "/assets/skydiao/native/linux64/libskydiao_video.so";
    private static final String ANDROID_ARM64_RESOURCE =
            "/assets/skydiao/native/android-arm64/libskydiao_video.so";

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
            boolean windows = os.contains("win");
            boolean linux = os.contains("linux");
            boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
            boolean arm64 = arch.equals("aarch64") || arch.equals("arm64");

            String resource;
            String fileName;
            if (windows && x64) {
                resource = WINDOWS_RESOURCE;
                fileName = "skydiao_mfvideo.dll";
            } else if (arm64 && isAndroid()) {
                resource = ANDROID_ARM64_RESOURCE;
                fileName = "libskydiao_video.so";
            } else if (linux && x64) {
                resource = LINUX_RESOURCE;
                fileName = "libskydiao_video.so";
            } else {
                if (!loadErrorLogged) {
                    loadErrorLogged = true;
                    ToolList.getInstance().log.info(
                            "视频解码器不支持当前平台: " + os + " " + arch
                                    + "（支持 Windows x64、Linux x64、Android arm64）");
                }
                return false;
            }

            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return false;
            }

            if (arm64 && isAndroid()) {
                return loadAndroid(resource, fileName);
            }

            Path dir = windows
                    ? Path.of(System.getProperty("java.io.tmpdir", "."), "skydiao-native")
                    : mc.gameDirectory.toPath().resolve("skydiao").resolve("native");
            Path library = dir.resolve(fileName);
            if (!extractLibrary(resource, library)) {
                return false;
            }

            System.load(library.toAbsolutePath().toString());
            ToolList.getInstance().log.info("视频解码器已加载: " + library
                    + " (" + library.toFile().length() + " 字节)");
            return true;
        } catch (Throwable t) {
            if (!loadErrorLogged) {
                loadErrorLogged = true;
                ToolList.getInstance().log.error("无法加载视频解码器");
                ToolList.getInstance().log.catching(t);
            }
            return false;
        }
    }

    /**
     * Android：依次尝试 java.library.path 中的 LWJGL natives、Zalith 的 app_runtime_mod，
     * 最后回退运行时目录。每加载一次都立即探测 native 方法是否真的可用。
     */
    private static boolean loadAndroid(String resource, String fileName) {
        Throwable lastError = null;
        for (Path dir : androidCandidateDirs()) {
            Path library = dir.resolve(fileName);
            if (!extractLibrary(resource, library)) {
                continue;
            }
            try {
                System.load(library.toAbsolutePath().toString());
                ToolList.getInstance().log.info("视频解码器已加载: " + library
                        + " (" + library.toFile().length() + " 字节)");
                if (probeNative()) {
                    ToolList.getInstance().log.info("native 探测成功: " + library);
                    return true;
                }
                ToolList.getInstance().log.warn("native 方法不可用，尝试下一个目录: " + dir);
            } catch (Throwable t) {
                lastError = t;
                ToolList.getInstance().log.warn("加载视频解码器失败: " + library);
                ToolList.getInstance().log.catching(t);
            }
        }
        ToolList.getInstance().log.error("视频解码器加载失败: 没有可用的原生库目录");
        if (lastError != null) {
            ToolList.getInstance().log.catching(lastError);
        }
        return false;
    }

    private static boolean extractLibrary(String resource, Path library) {
        try (InputStream in = NativeVideoDecoder.class.getResourceAsStream(resource)) {
            if (in == null) {
                if (!loadErrorLogged) {
                    loadErrorLogged = true;
                    ToolList.getInstance().log.error("mod 内缺少视频解码器资源: " + resource);
                }
                return false;
            }
            byte[] data = in.readAllBytes();
            Files.createDirectories(library.getParent());
            boolean unchanged = Files.isRegularFile(library)
                    && Files.size(library) == data.length
                    && Arrays.equals(Files.readAllBytes(library), data);
            if (!unchanged) {
                Files.write(library, data);
            }
            return true;
        } catch (Throwable t) {
            ToolList.getInstance().log.warn("写入视频解码器失败: " + library);
            ToolList.getInstance().log.catching(t);
            return false;
        }
    }

    private static boolean probeNative() {
        try {
            nativeLastError();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static List<Path> androidCandidateDirs() {
        List<Path> dirs = new ArrayList<>();
        String libPath = System.getProperty("java.library.path", "");
        for (String entry : libPath.split(File.pathSeparator)) {
            String lower = entry.toLowerCase(Locale.ROOT);
            if (lower.contains("lwjgl") && lower.contains("natives")) {
                dirs.add(Path.of(entry));
            }
        }
        for (String entry : libPath.split(File.pathSeparator)) {
            if (entry.endsWith("app_runtime_mod")) {
                dirs.add(Path.of(entry));
            }
        }
        Path runtime = androidNativeDir();
        if (runtime != null) {
            dirs.add(runtime);
        }
        return dirs;
    }

    /**
     * Android 上的 arm64 JVM 复用 Linux 的 os.name，需要通过系统文件或环境变量区分。
     */
    private static boolean isAndroid() {
        return new File("/system/build.prop").isFile()
                || System.getenv("ANDROID_ROOT") != null;
    }

    /**
     * 只有与 libjvm.so 同一 linker namespace 允许的目录才能加载 .so。
     * 优先放到 java.home 下（Zalith/Pojav 的运行时目录必然允许），其次应用私有 files。
     */
    private static Path androidNativeDir() {
        String home = System.getProperty("java.home", "");
        if (home.startsWith("/data/data/") || home.startsWith("/data/user/0/")) {
            return Path.of(home, "skydiao-native");
        }
        String tmp = System.getProperty("java.io.tmpdir", "");
        if (!tmp.isEmpty() && !tmp.startsWith("/storage")) {
            return Path.of(tmp, "skydiao-native");
        }
        return null;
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

    /**
     * 最近一次 native 操作失败的原因；Windows 旧版 DLL 没有该符号时返回 null。
     */
    public static String lastError() {
        try {
            return nativeLastError();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static native long nativeOpen(String path);

    private static native int nativeWidth(long handle);

    private static native int nativeHeight(long handle);

    private static native long nativeDurationMicros(long handle);

    private static native long nativeDecode(long handle, long dstAddress);

    private static native boolean nativeSeek(long handle, long positionMicros);

    private static native String nativeLastError();

    private static native void nativeClose(long handle);
}
