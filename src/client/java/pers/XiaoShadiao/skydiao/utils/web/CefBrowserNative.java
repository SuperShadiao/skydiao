package pers.XiaoShadiao.skydiao.utils.web;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * CEF 宿主 DLL 的 JNI 封装。运行时文件不打包进 mod，放在外部目录。
 */
public final class CefBrowserNative {

    private static final Logger LOGGER = LogManager.getLogger("skydiao-web");
    private static boolean loaded;

    private CefBrowserNative() {
    }

    public static synchronized boolean load(Path runtimeDir) {
        if (loaded) {
            return true;
        }
        if (runtimeDir == null || !Files.isDirectory(runtimeDir)) {
            return false;
        }
        Path host = runtimeDir.resolve("skydiao_cef.dll");
        if (!Files.isRegularFile(host)) {
            return false;
        }
        try {
            System.load(runtimeDir.resolve("skydiao_cef_bootstrap.dll").toAbsolutePath().toString());
            try {
                // 路径含中文时 SetDllDirectoryA 会拿到 UTF-8 字节而失败，这里只是尽力而为，
                // 真正的依赖解析靠下面的 preloadDependencies
                CefBootstrap.nativeSetDllDirectory(runtimeDir.toAbsolutePath().toString());
            } catch (Throwable ignored) {
            }
            try {
                preloadDependencies(runtimeDir);
                System.load(runtimeDir.resolve("libcef.dll").toAbsolutePath().toString());
                System.load(host.toAbsolutePath().toString());
            } finally {
                try {
                    CefBootstrap.nativeResetDllDirectory();
                } catch (Throwable ignored) {
                }
            }
            loaded = true;
            return true;
        } catch (Throwable t) {
            // 缺 VC 运行库、架构不符、DLL 被占用或损坏都会在这里抛 UnsatisfiedLinkError，
            // 不能让它冒到调用方（尤其是渲染/tick 线程），否则会直接崩端
            LOGGER.error("CEF 原生库加载失败: {}", runtimeDir, t);
            return false;
        }
    }

    /**
     * 先用绝对路径把运行时目录里的依赖 DLL 全部载入进程，再加载 libcef。
     * Windows 只按固定顺序搜索依赖，不会自动去 libcef 所在目录找；之前靠 SetDllDirectory，
     * 但那条路径写不进非 ANSI 字符（例如游戏目录带中文），于是 libcef 会报
     * "Can't find dependent libraries"。已载入的同名模块会被直接复用，绕开搜索路径问题。
     */
    private static void preloadDependencies(Path runtimeDir) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(runtimeDir, "*.dll")) {
            for (Path dll : stream) {
                String name = dll.getFileName().toString().toLowerCase(Locale.ROOT);
                if ("libcef.dll".equals(name) || "skydiao_cef.dll".equals(name)
                        || "skydiao_cef_bootstrap.dll".equals(name)) {
                    continue;
                }
                try {
                    System.load(dll.toAbsolutePath().toString());
                } catch (Throwable ignored) {
                    // 可选组件（如 swiftshader/vulkan）加载失败不影响主流程
                }
            }
        } catch (Throwable ignored) {
        }
    }

    static boolean isLoaded() {
        return loaded;
    }

    public static native boolean nativeStart(String cefDir, int debugPort);

    public static native boolean nativeCreate(String url, int width, int height);

    public static native void nativeResize(int width, int height);

    public static native void nativeNavigate(String url);

    public static native void nativeExecuteJs(String code);

    public static native void nativeMouseMove(int x, int y);

    public static native void nativeMouseButton(int x, int y, int button, boolean down);

    public static native void nativeMouseWheel(int x, int y, int deltaX, int deltaY);

    public static native void nativeKey(int key, int modifiers, boolean down);

    public static native void nativeText(String text);

    public static native void nativeClose();

    public static native void nativeShutdown();

    /**
     * 由 CEF 的 OnPaint 回调（native 线程）。
     */
    private static void onPaint(int width, int height, byte[] rgba) {
        CefBrowser.dispatchFrame(width, height, rgba);
    }

    /**
     * 由 CEF 的 CefAudioHandler 回调（CEF 音频线程），pcm 为交错 16 位采样。
     */
    private static void onAudio(byte[] pcm, int channels, int sampleRate) {
        CefBrowser.dispatchAudio(pcm, channels, sampleRate);
    }

    /**
     * 注入脚本里 pointerlockchange 的回报。
     */
    private static void onLockState(boolean locked) {
        CefBrowser.dispatchLockState(locked);
    }

    /**
     * 页面控制台日志（警告及以上，以及 skydiao:diag 诊断输出），转进 mod 日志。
     */
    private static void onConsole(int level, String message, String source, int line) {
        CefBrowser.dispatchConsole(level, message, source, line);
    }

    /**
     * 主页面加载失败（证书/网络/DNS 等），转进 mod 日志。
     */
    private static void onLoadError(int code, String description, String url) {
        CefBrowser.dispatchLoadError(code, description, url);
    }
}
