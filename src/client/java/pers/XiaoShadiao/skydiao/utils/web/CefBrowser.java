package pers.XiaoShadiao.skydiao.utils.web;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * CEF 离屏浏览器：画面推给 WebDisplay，输入转发到 native。
 */
public final class CefBrowser implements AutoCloseable {

    private static final Logger LOGGER = LogManager.getLogger("skydiao-web");
    private static volatile CefBrowser current;

    private final WebDisplay display;
    private final WebAudio audio = new WebAudio();
    private final int width;
    private final int height;
    private volatile boolean closed;
    private volatile boolean pointerLocked;
    // 小于一个像素的位移先攒着，避免大量 0 位移
    private double pendingX;
    private double pendingY;

    public CefBrowser(WebDisplay display, int width, int height) {
        this.display = display;
        this.width = width;
        this.height = height;
        current = this;
    }

    public boolean start(Path runtimeDir, Path cefDir, String url) {
        if (!CefBrowserNative.load(runtimeDir)) {
            LOGGER.error("CEF 运行时缺失或加载失败: {}", runtimeDir);
            return false;
        }
        try {
            if (!CefBrowserNative.nativeStart(cefDir.toAbsolutePath().toString(), debugPort())) {
                LOGGER.error("CEF 初始化失败");
                return false;
            }
            return CefBrowserNative.nativeCreate(url, width, height);
        } catch (Throwable t) {
            // native 侧异常不能冒到调用方，否则会把 tick/网络线程带崩
            LOGGER.error("CEF 启动失败", t);
            return false;
        }
    }

    /**
     * 远程调试端口：-Dskydiao.cef.debugPort=9222 或环境变量 SKYDIAO_CEF_DEBUG_PORT。
     * 打开后可用 Chrome/Edge 访问 http://127.0.0.1:9222 检查页面。
     *
     * @return 0 表示不开启
     */
    private static int debugPort() {
        int port = Integer.getInteger("skydiao.cef.debugPort", 0);
        if (port <= 0) {
            String env = System.getenv("SKYDIAO_CEF_DEBUG_PORT");
            if (env != null && !env.isBlank()) {
                try {
                    port = Integer.parseInt(env.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return port > 1024 && port < 65536 ? port : 0;
    }

    /**
     * 原生库是否已经加载成功。运行时要下载/解压，失败时这里为 false，
     * 所有 native 调用都必须先检查，否则会抛 UnsatisfiedLinkError 崩端。
     */
    private static boolean nativeReady() {
        return CefBrowserNative.isLoaded();
    }

    static void dispatchFrame(int frameWidth, int frameHeight, byte[] rgba) {
        CefBrowser browser = current;
        if (browser == null || browser.closed) {
            return;
        }
        if (frameWidth == browser.width && frameHeight == browser.height) {
            browser.display.pushFrame(rgba);
            return;
        }
        // 尺寸不一致时按最近邻缩放到固定纹理尺寸
        byte[] scaled = scale(rgba, frameWidth, frameHeight, browser.width, browser.height);
        if (scaled != null) {
            browser.display.pushFrame(scaled);
        }
    }

    static void dispatchAudio(byte[] pcm, int channels, int sampleRate) {
        CefBrowser browser = current;
        if (browser == null || browser.closed) {
            return;
        }
        browser.audio.push(pcm, channels, sampleRate);
    }

    static void dispatchLockState(boolean locked) {
        CefBrowser browser = current;
        if (browser != null) {
            browser.pointerLocked = locked;
        }
    }

    /**
     * 页面控制台日志：警告及以上，以及注入脚本的 skydiao:diag 诊断输出。
     */
    static void dispatchConsole(int level, String message, String source, int line) {
        if (message == null || message.isEmpty()) {
            return;
        }
        String where = source == null || source.isEmpty() ? "" : " (" + source + ":" + line + ")";
        // LOGSEVERITY_WARNING = 4
        if (level >= 4) {
            LOGGER.warn("[web] {}{}", message, where);
        } else {
            LOGGER.info("[web] {}{}", message, where);
        }
    }

    static void dispatchLoadError(int code, String description, String url) {
        LOGGER.error("页面加载失败 code={} {} {}", code, description, url);
    }

    /**
     * 页面自己认为进入了 pointer lock（由注入脚本伪造）。
     */
    public boolean isPointerLocked() {
        return pointerLocked;
    }

    /**
     * pointer lock 期间用相对的鼠标位移驱动视角：通过注入的 __skydiaoMove 投递带 movementX/Y 的合成事件。
     */
    public void moveRelative(double dx, double dy) {
        if (closed || !nativeReady()) {
            return;
        }
        pendingX += dx;
        pendingY += dy;
        int stepX = (int) pendingX;
        int stepY = (int) pendingY;
        if (stepX == 0 && stepY == 0) {
            return;
        }
        pendingX -= stepX;
        pendingY -= stepY;
        CefBrowserNative.nativeExecuteJs(
                "window.__skydiaoMove&&window.__skydiaoMove(" + stepX + "," + stepY + ")");
    }

    /**
     * 让页面退出 pointer lock：注入脚本重写了 exitPointerLock，会同步伪造状态并回报 skydiao:pl:0。
     */
    public void exitPointerLock() {
        if (!closed && nativeReady()) {
            CefBrowserNative.nativeExecuteJs("document.exitPointerLock&&document.exitPointerLock()");
        }
    }

    /**
     * 由渲染侧按玩家到屏幕的距离算好的音量（0~1）。
     */
    public void setAudioVolume(float volume) {
        audio.setVolume(volume);
    }

    private static byte[] scale(byte[] src, int srcWidth, int srcHeight, int dstWidth, int dstHeight) {
        if (srcWidth <= 0 || srcHeight <= 0 || src.length < srcWidth * srcHeight * 4) {
            return null;
        }
        byte[] dst = new byte[dstWidth * dstHeight * 4];
        for (int y = 0; y < dstHeight; y++) {
            int sy = (int) ((long) y * srcHeight / dstHeight);
            for (int x = 0; x < dstWidth; x++) {
                int sx = (int) ((long) x * srcWidth / dstWidth);
                int from = (sy * srcWidth + sx) * 4;
                int to = (y * dstWidth + x) * 4;
                dst[to] = src[from];
                dst[to + 1] = src[from + 1];
                dst[to + 2] = src[from + 2];
                dst[to + 3] = src[from + 3];
            }
        }
        return dst;
    }

    public void resize(int newWidth, int newHeight) {
        if (!closed && nativeReady()) {
            CefBrowserNative.nativeResize(newWidth, newHeight);
        }
    }

    public void navigate(String url) {
        if (!closed && nativeReady() && url != null && !url.isEmpty()) {
            CefBrowserNative.nativeNavigate(url);
        }
    }

    public void mouseMove(int x, int y) {
        if (!closed && nativeReady()) {
            CefBrowserNative.nativeMouseMove(x, y);
        }
    }

    public void mouseButton(int x, int y, int button, boolean down) {
        if (!closed && nativeReady()) {
            CefBrowserNative.nativeMouseButton(x, y, button, down);
        }
    }

    public void mouseWheel(int x, int y, int deltaX, int deltaY) {
        if (!closed && nativeReady()) {
            CefBrowserNative.nativeMouseWheel(x, y, deltaX, deltaY);
        }
    }

    public void key(int key, int modifiers, boolean down) {
        if (closed || !nativeReady()) {
            return;
        }
        int vk = WebKeyMap.vk(key);
        if (vk != 0) {
            CefBrowserNative.nativeKey(vk, cefModifiers(modifiers), down);
        }
    }

    /**
     * MC 26.3 的 modifiers 是 SDL 位掩码（Shift 0x3 / Ctrl 0xC0 / Alt 0x300），
     * CEF 需要 EVENTFLAG_SHIFT_DOWN(2) / CONTROL_DOWN(4) / ALT_DOWN(8)。
     */
    private static int cefModifiers(int modifiers) {
        int flags = 0;
        if ((modifiers & 0x0003) != 0) {
            flags |= 2;
        }
        if ((modifiers & 0x00C0) != 0) {
            flags |= 4;
        }
        if ((modifiers & 0x0300) != 0) {
            flags |= 8;
        }
        return flags;
    }

    public void text(String value) {
        if (!closed && nativeReady() && value != null && !value.isEmpty()) {
            CefBrowserNative.nativeText(value);
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (current == this) {
            current = null;
        }
        try {
            audio.close();
        } catch (Throwable ignored) {
        }
        if (nativeReady()) {
            try {
                CefBrowserNative.nativeClose();
            } catch (Throwable t) {
                LOGGER.error("关闭 CEF 浏览器失败", t);
            }
        }
    }

    public static void shutdown() {
        if (CefBrowserNative.isLoaded()) {
            CefBrowserNative.nativeShutdown();
        }
    }

    /**
     * 运行时目录：开发环境优先 build/cef/runtime，其次 gameDir/skydiao/cef/runtime。
     */
    public static Path resolveRuntimeDir(Path gameDir) {
        Path cwd = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        Path[] candidates = {
                cwd.resolve("build").resolve("cef").resolve("runtime"),
                cwd.resolve("..").resolve("build").resolve("cef").resolve("runtime").normalize()
        };
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("skydiao_cef.dll"))) {
                return candidate;
            }
        }
        return CefRuntime.ensure(gameDir);
    }
}
