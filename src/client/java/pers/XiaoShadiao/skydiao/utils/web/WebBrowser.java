package pers.XiaoShadiao.skydiao.utils.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 通过 Chrome DevTools Protocol 驱动一个本机 Chrome：
 * 接收 screencast 帧推给 WebDisplay，并把 MC 的键鼠事件转发成 CDP 输入。
 */
public final class WebBrowser implements AutoCloseable {

    private static final Logger LOGGER = LogManager.getLogger("skydiao-web");
    private static final int VIEW_WIDTH = 1280;
    private static final int VIEW_HEIGHT = 720;
    private static final int DEBUG_PORT = 9222;
    private static final String DEFAULT_URL = "https://www.baidu.com";

    private final WebDisplay display;
    private final AtomicLong nextId = new AtomicLong(1L);
    private final Map<Long, CompletableFuture<JsonObject>> pending = new ConcurrentHashMap<>();
    private final HttpClient http = HttpClient.newHttpClient();

    private Process process;
    private WebSocket socket;
    private String sessionId;
    private volatile boolean running;

    private BufferedImage scaled;
    private final int[] pixels = new int[VIEW_WIDTH * VIEW_HEIGHT];
    private final byte[] rgba = new byte[VIEW_WIDTH * VIEW_HEIGHT * 4];

    public WebBrowser(WebDisplay display) {
        this.display = display;
    }

    public boolean isRunning() {
        return running;
    }

    public void start(Path gameDir) {
        if (running) {
            return;
        }
        try {
            String browserWs = fetchBrowserWs(DEBUG_PORT);
            if (browserWs == null) {
                String chrome = findChrome();
                if (chrome == null) {
                    LOGGER.error("未找到 Chrome，请安装 Chrome 或把 chrome.exe 加入 PATH");
                    return;
                }
                Path profile = gameDir.resolve("skydiao").resolve("web-profile");
                Files.createDirectories(profile);
                List<String> command = new ArrayList<>();
                command.add(chrome);
                command.add("--remote-debugging-port=" + DEBUG_PORT);
                command.add("--user-data-dir=" + profile.toAbsolutePath());
                command.add("--no-first-run");
                command.add("--no-default-browser-check");
                command.add("--disable-background-networking");
                command.add("--window-size=" + VIEW_WIDTH + "," + VIEW_HEIGHT);
                command.add("--headless=new");
                command.add("about:blank");
                ProcessBuilder builder = new ProcessBuilder(command);
                builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
                builder.redirectError(ProcessBuilder.Redirect.DISCARD);
                process = builder.start();

                for (int i = 0; i < 150 && browserWs == null; i++) {
                    Thread.sleep(100L);
                    browserWs = fetchBrowserWs(DEBUG_PORT);
                }
                if (browserWs == null) {
                    LOGGER.error("Chrome 调试端口未就绪");
                    close();
                    return;
                }
            }

            socket = http.newWebSocketBuilder()
                    .buildAsync(URI.create(browserWs), new CdpListener())
                    .get(10, TimeUnit.SECONDS);
            createPage();
            running = true;
            LOGGER.info("网页浏览器已连接: {}", DEFAULT_URL);
        } catch (Throwable t) {
            LOGGER.error("启动网页浏览器失败", t);
            close();
        }
    }

    private void createPage() throws Exception {
        JsonObject create = new JsonObject();
        create.addProperty("url", "about:blank");
        JsonObject created = sendSync("Target.createTarget", create, false);
        String targetId = created.getAsJsonObject("result").get("targetId").getAsString();

        JsonObject attach = new JsonObject();
        attach.addProperty("targetId", targetId);
        attach.addProperty("flatten", true);
        JsonObject attached = sendSync("Target.attachToTarget", attach, false);
        sessionId = attached.getAsJsonObject("result").get("sessionId").getAsString();

        sendSync("Page.enable", null, true);

        JsonObject focus = new JsonObject();
        focus.addProperty("enabled", true);
        sendSync("Emulation.setFocusEmulationEnabled", focus, true);

        JsonObject metrics = new JsonObject();
        metrics.addProperty("width", VIEW_WIDTH);
        metrics.addProperty("height", VIEW_HEIGHT);
        metrics.addProperty("deviceScaleFactor", 1);
        metrics.addProperty("mobile", false);
        sendSync("Emulation.setDeviceMetricsOverride", metrics, true);

        JsonObject screencast = new JsonObject();
        screencast.addProperty("format", "jpeg");
        screencast.addProperty("quality", 70);
        screencast.addProperty("maxWidth", VIEW_WIDTH);
        screencast.addProperty("maxHeight", VIEW_HEIGHT);
        screencast.addProperty("everyNthFrame", 1);
        sendSync("Page.startScreencast", screencast, true);

        navigate(DEFAULT_URL);
    }

    public void navigate(String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        JsonObject params = new JsonObject();
        params.addProperty("url", url);
        sendAsync("Page.navigate", params, true);
    }

    private JsonObject sendSync(String method, JsonObject params, boolean withSession) throws Exception {
        long id = nextId.getAndIncrement();
        CompletableFuture<JsonObject> future = new CompletableFuture<>();
        pending.put(id, future);
        sendRaw(id, method, params, withSession);
        return future.get(10, TimeUnit.SECONDS);
    }

    private void sendAsync(String method, JsonObject params, boolean withSession) {
        sendRaw(nextId.getAndIncrement(), method, params, withSession);
    }

    private void sendRaw(long id, String method, JsonObject params, boolean withSession) {
        WebSocket ws = socket;
        if (ws == null) {
            return;
        }
        JsonObject message = new JsonObject();
        message.addProperty("id", id);
        message.addProperty("method", method);
        if (params != null) {
            message.add("params", params);
        }
        if (withSession && sessionId != null) {
            message.addProperty("sessionId", sessionId);
        }
        try {
            ws.sendText(message.toString(), true).get(3, TimeUnit.SECONDS);
        } catch (Throwable t) {
            LOGGER.error("发送 CDP 命令失败: {}", method, t);
        }
    }

    private void handleMessage(String text) {
        try {
            JsonObject message = JsonParser.parseString(text).getAsJsonObject();
            if (message.has("id")) {
                CompletableFuture<JsonObject> future = pending.remove(message.get("id").getAsLong());
                if (future != null) {
                    future.complete(message);
                }
                return;
            }
            if (!message.has("method")) {
                return;
            }
            String method = message.get("method").getAsString();
            if ("Page.screencastFrame".equals(method)) {
                JsonObject params = message.getAsJsonObject("params");
                String data = params.get("data").getAsString();
                JsonObject ack = new JsonObject();
                ack.addProperty("sessionId", params.get("sessionId").getAsString());
                sendAsync("Page.screencastFrameAck", ack, true);
                decodeFrame(Base64.getDecoder().decode(data));
            }
        } catch (Throwable t) {
            LOGGER.error("解析 CDP 消息失败", t);
        }
    }

    private void decodeFrame(byte[] jpeg) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (image == null) {
                return;
            }
            if (scaled == null) {
                scaled = new BufferedImage(VIEW_WIDTH, VIEW_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            }
            Graphics2D graphics = scaled.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, VIEW_WIDTH, VIEW_HEIGHT, null);
            graphics.dispose();

            scaled.getRGB(0, 0, VIEW_WIDTH, VIEW_HEIGHT, pixels, 0, VIEW_WIDTH);
            for (int i = 0; i < pixels.length; i++) {
                int pixel = pixels[i];
                rgba[i * 4] = (byte) (pixel >> 16);
                rgba[i * 4 + 1] = (byte) (pixel >> 8);
                rgba[i * 4 + 2] = (byte) pixel;
                rgba[i * 4 + 3] = (byte) (pixel >>> 24);
            }
            display.pushFrame(rgba);
        } catch (Throwable t) {
            LOGGER.error("解码网页帧失败", t);
        }
    }

    // ---------------------------------------------------------------- 输入

    public void mouseMove(double nx, double ny) {
        sendAsync("Input.dispatchMouseEvent", mouseParams("mouseMoved", nx, ny, "none", 0), true);
    }

    public void mouseButton(int button, boolean down, double nx, double ny) {
        String type = down ? "mousePressed" : "mouseReleased";
        String name;
        int buttons;
        if (button == 1) {
            name = "right";
            buttons = 2;
        } else if (button == 2) {
            name = "middle";
            buttons = 4;
        } else {
            name = "left";
            buttons = 1;
        }
        JsonObject params = mouseParams(type, nx, ny, name, down ? buttons : 0);
        params.addProperty("clickCount", 1);
        sendAsync("Input.dispatchMouseEvent", params, true);
    }

    public void mouseWheel(double nx, double ny, double deltaX, double deltaY) {
        JsonObject params = mouseParams("mouseWheel", nx, ny, "none", 0);
        params.addProperty("deltaX", deltaX * 100.0);
        params.addProperty("deltaY", deltaY * 100.0);
        sendAsync("Input.dispatchMouseEvent", params, true);
    }

    private JsonObject mouseParams(String type, double nx, double ny, String button, int buttons) {
        JsonObject params = new JsonObject();
        params.addProperty("type", type);
        params.addProperty("x", Math.max(0.0, Math.min(1.0, nx)) * VIEW_WIDTH);
        params.addProperty("y", Math.max(0.0, Math.min(1.0, ny)) * VIEW_HEIGHT);
        params.addProperty("button", button);
        params.addProperty("buttons", buttons);
        return params;
    }

    public void key(int glfwKey, int glfwModifiers, boolean down) {
        WebKeyMap.KeyInfo info = WebKeyMap.map(glfwKey, glfwModifiers);
        if (info == null) {
            return;
        }
        JsonObject params = new JsonObject();
        params.addProperty("type", down ? "keyDown" : "keyUp");
        params.addProperty("windowsVirtualKeyCode", info.vk);
        params.addProperty("nativeVirtualKeyCode", info.vk);
        params.addProperty("code", info.code);
        params.addProperty("key", info.key);
        params.addProperty("modifiers", cdpModifiers(glfwModifiers));
        sendAsync("Input.dispatchKeyEvent", params, true);
    }

    public void insertText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        JsonObject params = new JsonObject();
        params.addProperty("text", text);
        sendAsync("Input.insertText", params, true);
    }

    private static int cdpModifiers(int glfwModifiers) {
        int modifiers = 0;
        if ((glfwModifiers & 1) != 0) {
            modifiers |= 8; // shift
        }
        if ((glfwModifiers & 2) != 0) {
            modifiers |= 2; // ctrl
        }
        if ((glfwModifiers & 4) != 0) {
            modifiers |= 1; // alt
        }
        if ((glfwModifiers & 8) != 0) {
            modifiers |= 4; // meta
        }
        return modifiers;
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    public void close() {
        running = false;
        WebSocket ws = socket;
        socket = null;
        if (ws != null) {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS);
            } catch (Throwable ignored) {
            }
        }
        if (process != null) {
            process.destroy();
            process = null;
        }
        pending.clear();
    }

    private String fetchBrowserWs(int port) {
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/json/version"))
                            .timeout(java.time.Duration.ofSeconds(2)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            return json.has("webSocketDebuggerUrl") ? json.get("webSocketDebuggerUrl").getAsString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String findChrome() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            String[] candidates = {
                    env("ProgramFiles") + "\\Google\\Chrome\\Application\\chrome.exe",
                    env("ProgramFiles(x86)") + "\\Google\\Chrome\\Application\\chrome.exe",
                    env("LOCALAPPDATA") + "\\Google\\Chrome\\Application\\chrome.exe",
            };
            for (String candidate : candidates) {
                if (candidate != null && new File(candidate).isFile()) {
                    return candidate;
                }
            }
            return null;
        }
        for (String name : new String[]{"google-chrome", "google-chrome-stable", "chromium", "chromium-browser"}) {
            String path = findOnPath(name);
            if (path != null) {
                return path;
            }
        }
        return null;
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value;
    }

    private static String findOnPath(String name) {
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String entry : path.split(File.pathSeparator)) {
            File file = new File(entry, name);
            if (file.isFile()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    private static int findFreePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (Throwable t) {
            return DEBUG_PORT;
        }
    }
    private final class CdpListener implements WebSocket.Listener {

        private final StringBuilder buffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                handleMessage(text);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            running = false;
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            LOGGER.error("CDP 连接错误", error);
            running = false;
        }
    }
}
