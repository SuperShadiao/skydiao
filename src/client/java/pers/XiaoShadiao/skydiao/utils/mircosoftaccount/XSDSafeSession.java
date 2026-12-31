package pers.XiaoShadiao.skydiao.utils.mircosoftaccount;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.authlib.exceptions.*;
import com.mojang.authlib.minecraft.client.MinecraftClient;
import com.mojang.authlib.minecraft.client.ObjectMapper;
import com.mojang.authlib.services.response.ErrorResponse;
import com.mojang.realmsclient.client.RealmsClientConfig;
import com.mojang.realmsclient.client.Request;
import com.mojang.realmsclient.exception.RealmsHttpException;
import com.mojang.util.UndashedUuid;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.network.chat.Component;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.UnsafeUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.lang.constant.Constable;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public class XSDSafeSession extends User {

    private static final Object2IntMap<String> stackPrintCount = new Object2IntOpenHashMap<>();

    private static final Logger log = LogManager.getLogger();

    public static String safeUrlForLog(URL url) {
        String text = url.toString();
        String query = url.getQuery();
        if (query != null) {
            int index = text.indexOf('?');
            return index >= 0 ? text.substring(0, index) + "?<redacted>" : text;
        }
        return text;
    }

    public XSDSafeSession(String name, UUID uuid, String accessToken) {
        super(name, uuid, encodeString(accessToken), ToolList.mc.getUser().getXuid(), ToolList.mc.getUser().getClientId());
        if(!toString().equals(super.toString())) throw new AssertionError("!?强强?!");

        try {
            UnsafeUtils.applyValueToField(User.class.getDeclaredField("accessToken"), this, new FakeString(encodeString(accessToken), ""));
        } catch (Throwable e) {
            throw new AssertionError();
        }
    }

    public XSDSafeSession(User parent) {
        String accessToken = parent instanceof XSDSafeSession xsd ? xsd.bridgeGetAccessToken() : parent.getAccessToken();
        if(UnsafeUtils.bypass(accessToken) instanceof FakeString fs) {
            accessToken = fs.getCallingTarget();
        } else {
            accessToken = encodeString(accessToken);
        }
        super(parent.getName(), parent.getProfileId(), accessToken, parent.getXuid(), parent.getClientId());
        if(!toString().equals(super.toString())) throw new AssertionError("!?强强?!");

        try {
            UnsafeUtils.applyValueToField(User.class.getDeclaredField("accessToken"), this, new FakeString(accessToken, ""));
        } catch (Throwable e) {
            throw new AssertionError();
        }
    }

    private String bridgeGetAccessToken() {
        if(StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass() != XSDSafeSession.class) {
            UnsafeUtils.throwException(new IllegalAccessException());
            throw null;
        } else {
            return super.getAccessToken();
        }
    }

    private Object[] checkStack() {
        if(!toString().equals(super.toString())) throw new AssertionError("!?强强?!");
        StackTraceElement[] ste = new Throwable().getStackTrace();
        boolean flag = false;
        int deepth = 2;
        String stack = ste[deepth].getClassName();

        List<Class<?>> acceptClass = List.of();

        Optional<Class<?>> opt = acceptClass.stream().filter(c -> c.getName().equals(stack)).findAny();
        boolean isFullySafe = opt.isPresent();
        if (isFullySafe) flag = true;
        if (stack.startsWith("gg.essential")) {
            return new Object[] {false, stack, null}; // 艾斯比 mod。
        }

        if (!flag) {
            // log.catching(new Throwable());
        }

        return new Object[] {flag, stack, opt.orElse(null)};
    }

    @Override
    public @NotNull String getAccessToken() {
        Object[] objects = checkStack();
        boolean allow = (boolean) objects[0];
        String stack = (String) objects[1];

        if (allow) {
            printGetterStack("getAccessToken", stack);
            if(UnsafeUtils.bypass(super.getAccessToken()) instanceof FakeString fs) return decodeString(fs.getCallingTarget());
            // return ToolList.getInstance().decodeString(accessToken);
        }

        // throwException("getAccessToken", stack);
        return FakeString.genFakeString("getAccessToken", stack);
    }

    @Override
    public @NotNull String getSessionId() {
        Object[] objects = checkStack();
        if(objects[2] == Minecraft.class) {
            String tk;
            if(UnsafeUtils.bypass(super.getAccessToken()) instanceof FakeString fs) {
                tk = decodeString(fs.getCallingTarget());
                char[] charArray = tk.toCharArray();
                try {
                    Arrays.fill(charArray, 2, charArray.length - 2, '*');
                } catch (Exception e) {
                    Arrays.fill(charArray, '*');
                }
                tk = new String(charArray);
                String s = "token:" + tk + ":" + UndashedUuid.toString(this.getProfileId());
                log.warn("已移除Minecraft类在Debug日志下打印的AccessToken");
                return s;
            }
        }
        boolean allow = (boolean) objects[0];
        String stack = (String) objects[1];

        if (allow) {
            // public String getSessionId() {
            //		return "token:" + this.accessToken + ":" + UndashedUuid.toString(this.uuid);
            //	}
            printGetterStack("getSessionId", stack);

            if(UnsafeUtils.bypass(super.getAccessToken()) instanceof FakeString fs) {
                return "token:" + decodeString(fs.getCallingTarget()) + ":" + UndashedUuid.toString(this.getProfileId());
            }
        }


        // throwException("getSessionId", stack);
        return FakeString.genFakeString("getSessionId", stack);
    }

    public boolean equals(Object session) {
        if (session instanceof User user) {
            return user.getProfileId().equals(this.getProfileId()) && user.getName().equals(this.getName());
        }
        return false;
    }

    private static final Queue<Component> messageQueue = new ConcurrentLinkedDeque<>();

    private static void printGetterStack(String str, String stack) {
        log.warn("椎栈" + stack + "在刚才调用了" + str + "()");
        if(stackPrintCount.computeInt(stack, (_, value) -> (value == null ? 0 : value) + 1) < 4) {
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §e椎栈" + stack + "在刚才通过" + str + "()获取了你的Token"));
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §e可能来自于Mod: §6" + getSuspiciousInfo(stack)));
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §e该椎栈位于小沙雕白名单内, 你无需过多担心"));
        }
    }

    private static void throwException(String str, String stack) {
        if(stackPrintCount.computeInt(stack, (_, value) -> (value == null ? 0 : value) + 1) < 4) {
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §c未经授权的椎栈" + stack + "尝试通过" + str + "()获取你的Token, 已进行拦截"));
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §c可能来自于Mod: §6" + getSuspiciousInfo(stack)));
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §c如果你不认识该Mod, 可能为恶意模组, 请立即删除"));
        }
    }

    public static void tryPopAllMessage() {
        while (!messageQueue.isEmpty()) {
            ToolList.printChatMessage(messageQueue.poll());
        }
    }

    public String toString() {
        return getClass().getName() + "@" + Integer.toHexString(hashCode());
    }

    private static String encodeString(String message) {
        char key = (char) new Random().nextInt(0x10000);
        char key2 = (char) (key ^ 2888);
        char[] bl = message.toCharArray();
        for (int i = 0; i < bl.length; i++) {
            bl[i] = (char) (bl[i] ^ key ^ ((i * key2 + 100) % 0x10000));
        }

        String s = key + new String(bl) + key2;
        if (!decodeString(s).equals(message)) {
            throw new AssertionError("加密时出错");
        }
        return s;
    }

    private static String decodeString(String message) {

        try {
            String decodeString = message;
            if (decodeString == null) return null;
            if (decodeString.isEmpty()) return "";
            char key1 = decodeString.substring(0, 1).charAt(0);
            decodeString = decodeString.substring(1);
            char key2 = decodeString.substring(decodeString.length() - 1, decodeString.length()).charAt(0);
            // log.info(key1);

            if ((key1 ^ key2) != 2888) return null;

            char[] newchars = new char[decodeString.length() - 1];
            char[] oldchars = decodeString.toCharArray();
            for (int i = 0; i < decodeString.length() - 1; i++) {
                newchars[i] = (char) (oldchars[i] ^ key1 ^ ((i * key2 + 100) % 0x10000));
            }

            return new String(newchars);
        } catch (Exception e) {
            return null;
        }

    }

    public CompletableFuture<Boolean> checkTokenVaild() {
        return checkTokenVaild(UUID.randomUUID());
    }

    public CompletableFuture<Boolean> checkTokenVaild(UUID serverId0) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String serverId = serverId0.toString();
                joinServer(serverId);
                ToolList.getInstance().log.info("Token有效");
                return true;
            } catch (InvalidCredentialsException e) {
                ToolList.getInstance().log.warn("Token已过期...");
                return false;
            } catch (Throwable e) {
                ToolList.getInstance().log.error("检查Token状态时出错");
                ToolList.getInstance().log.catching(e);
                return false;
            }
        });
    }

    public void joinServer(String serverId) throws AuthenticationException {
        ToolList.getInstance().log.info("[Skydiao MCA] joinServer https://sessionserver.mojang.com/session/minecraft/join serverId={}", serverId);
        JsonObject request = new JsonObject();
        String authenticationToken = null;
        if(UnsafeUtils.bypass(super.getAccessToken()) instanceof XSDSafeSession.FakeString fs) {
            authenticationToken = decodeString(fs.getCallingTarget());
        }
        request.addProperty("accessToken", authenticationToken);
        request.addProperty("selectedProfile", super.getProfileId().toString().replace("-", ""));
        request.addProperty("serverId", serverId);
        byte[] payload = request.toString().getBytes(StandardCharsets.UTF_8);

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("https://sessionserver.mojang.com/session/minecraft/join").openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Content-Length", Integer.toString(payload.length));
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }

            int status = connection.getResponseCode();
            ToolList.getInstance().log.info("[Skydiao MCA] joinServer -> {}", status);
            if (status == 304) {
                return;
            }
            if (status >= 400) {
                ErrorResponse response = null;
                String errorText = null;
                try (InputStream errorStream = connection.getErrorStream()) {
                    if (errorStream != null) {
                        String contentType = connection.getContentType();
                        errorText = new String(errorStream.readAllBytes(), StandardCharsets.UTF_8);
                        if (contentType == null || !contentType.startsWith("text/html")) {
                            response = new Gson().fromJson(errorText, ErrorResponse.class);
                        }
                    }
                } catch (IOException e) {
                    throw new AuthenticationUnavailableException(e);
                } catch (JsonParseException e) {
                    throw new MinecraftClientException(
                            MinecraftClientException.ErrorType.JSON_ERROR,
                            "Failed to read value " + errorText, e
                    ).toAuthenticationException();
                }
                throw new MinecraftClientHttpException(status, response).toAuthenticationException();
            }

            try (InputStream in = connection.getInputStream()) {
                in.readAllBytes();
            }
        } catch (IOException e) {
            throw new AuthenticationUnavailableException(e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public <T> MinecraftClient.ServiceResponse<T> execute(String method, URL url, Object body, Class<T> responseType,
                                                          String cachedEtag, Proxy proxy, boolean authenticated) {
        // Skip XSDSafeSession's own frames (Mixin splits @Overwrite bodies into method$site$body,
        // which would otherwise make getCallerClass() return XSDSafeSession instead of the real caller).
        Class<?> caller = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
                .walk(frames -> frames
                        .map(StackWalker.StackFrame::getDeclaringClass)
                        .filter(cls -> cls != XSDSafeSession.class)
                        .findFirst()
                        .orElse(null));
        if (caller != MinecraftClient.class) {
            throw new IllegalStateException("Unauthorized caller: " + (caller == null ? "null" : caller.getName()));
        }
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IllegalStateException("Protocol not allowed: " + url.getProtocol());
        }
        String host = url.getHost().toLowerCase(Locale.ROOT);
        List<String> hosts = List.of("mojang.com", "minecraftservices.com", "minecraft-services.net", "minecraft.net");
        boolean allowedHost = hosts.stream().anyMatch(h -> host.equals(h) || host.endsWith("." + h));
        if (!allowedHost) {
            throw new IllegalStateException("Host not allowed: " + host);
        }

        ObjectMapper mapper = ObjectMapper.create();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) url.openConnection(proxy);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setUseCaches(false);

            if (authenticated) {
                String token = null;
                if (UnsafeUtils.bypass(super.getAccessToken()) instanceof XSDSafeSession.FakeString fs) {
                    token = decodeString(fs.getCallingTarget());
                }
                if (token != null) {
                    connection.setRequestProperty("Authorization", "Bearer " + token);
                }
            }

            boolean hasBody = "POST".equals(method) || "PUT".equals(method);
            connection.setRequestMethod(method);
            if (hasBody) {
                byte[] payload = body == null ? new byte[0] : mapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("Content-Length", Integer.toString(payload.length));
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(payload);
                }
            }

            int status = connection.getResponseCode();
            log.info("[Skydiao MCA] {} {} {} -> {}", authenticated ? "AUTH" : "ANON", method, safeUrlForLog(url), status);
            Duration retryAfter = null;
            String retryAfterHeader = connection.getHeaderField("Retry-After");
            if (retryAfterHeader != null) {
                try {
                    long seconds = Long.parseLong(retryAfterHeader.trim());
                    if (seconds > 0) {
                        retryAfter = Duration.ofSeconds(seconds);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            if (status == 304) {
                return new MinecraftClient.ServiceResponse<>(null, cachedEtag, retryAfter);
            }
            if (status == 429) {
                try {
                    Thread.sleep(10000);
                    return execute(method, url, body, responseType,
                            cachedEtag, proxy, authenticated);
                } catch (Exception ignored) {}
            }
            String etag = connection.getHeaderField("ETag");
            if (status >= 400) {
                InputStream errorStream = connection.getErrorStream();
                MinecraftClientHttpException exception = new MinecraftClientHttpException(status, null, retryAfter);
                if (errorStream != null) {
                    try {
                        String contentType = connection.getContentType();
                        String errorText = new String(errorStream.readAllBytes(), StandardCharsets.UTF_8);
                        if (contentType == null || !contentType.startsWith("text/html")) {
                            exception = new MinecraftClientHttpException(status, mapper.readValue(errorText, ErrorResponse.class), retryAfter);
                        }
                    } finally {
                        errorStream.close();
                    }
                }
                throw exception;
            }

            String text;
            try (InputStream in = connection.getInputStream()) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            T parsed = (responseType == Void.class || text.isEmpty()) ? null : mapper.readValue(text, responseType);
            return new MinecraftClient.ServiceResponse<>(parsed, etag, retryAfter);
        } catch (IOException e) {
            log.warn("[Skydiao MCA] {} {} failed: {}", method, safeUrlForLog(url), e.toString());
            throw new MinecraftClientException(MinecraftClientException.ErrorType.SERVICE_UNAVAILABLE,
                    "Failed to read from " + url + " due to " + e.getMessage(), e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public record RealmsResponse(int status, String body, Map<String, String> headers) {
    }

    public RealmsResponse realmsExecute(Request<?> request) {
        Class<?> caller = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass();
        if (caller != Request.class) {
            throw new IllegalStateException("Unauthorized caller: " + caller.getName());
        }
        if (!(request instanceof RealmsTokenRequest r)) {
            throw new IllegalStateException("Unsupported realms request");
        }
        String host;
        try {
            URL url = new URL(r.xsdUrl());
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new IllegalStateException("Protocol not allowed: " + url.getProtocol());
            }
            host = url.getHost().toLowerCase(Locale.ROOT);
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Malformed realms url", e);
        }
        List<String> hosts = List.of("mojang.com", "minecraftservices.com", "minecraft-services.net", "minecraft.net");
        boolean allowedHost = hosts.stream().anyMatch(h -> host.equals(h) || host.endsWith("." + h));
        if (!allowedHost) {
            throw new IllegalStateException("Host not allowed: " + host);
        }
        String token = null;
        if (UnsafeUtils.bypass(super.getAccessToken()) instanceof FakeString fs) {
            token = decodeString(fs.getCallingTarget());
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(r.xsdUrl()).openConnection(RealmsClientConfig.getProxy());
            connection.setConnectTimeout(r.xsdConnection().getConnectTimeout());
            connection.setReadTimeout(r.xsdConnection().getReadTimeout());
            connection.setUseCaches(false);

            for (Map.Entry<String, List<String>> entry : r.xsdConnection().getRequestProperties().entrySet()) {
                String key = entry.getKey();
                if (key == null
                        || key.equalsIgnoreCase("Content-Length")
                        || key.equalsIgnoreCase("Host")
                        || key.equalsIgnoreCase("Connection")
                        || key.equalsIgnoreCase("Transfer-Encoding")) {
                    continue;
                }
                String value = String.join(", ", entry.getValue());
                if (token != null && value.contains("{}")) {
                    value = value.replace("{}", token);
                }
                try {
                    connection.setRequestProperty(key, value);
                } catch (IllegalArgumentException ignored) {
                }
            }

            String method = r.xsdMethod();
            String bodyText = r.xsdBody();
            connection.setRequestMethod(method);
            if (bodyText != null && ("POST".equals(method) || "PUT".equals(method))) {
                byte[] body = bodyText.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("Content-Length", Integer.toString(body.length));
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body);
                }
            }

            int status = connection.getResponseCode();
            log.info("[Skydiao MCA] Realms {} {} -> {}", method, safeUrlForLog(new URL(r.xsdUrl())), status);
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = "";
            if (stream != null) {
                try (InputStream in = stream) {
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }

            Map<String, String> headers = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> entry : connection.getHeaderFields().entrySet()) {
                if (entry.getKey() != null && !entry.getValue().isEmpty()) {
                    headers.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue().get(0));
                }
            }
            return new RealmsResponse(status, text, headers);
        } catch (IOException e) {
            log.warn("[Skydiao MCA] Realms {} failed: {}", r.xsdUrl(), e.toString());
            throw new RealmsHttpException(e.getMessage(), e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public void applySidReq(Request<?> request) {
        if (request instanceof RealmsTokenRequest r) {
            log.info("[Skydiao MCA] Realms sid placeholder applied");
            request.cookie("sid", "token:{}:" + UndashedUuid.toString(this.getProfileId()));
            r.xsdTokenHeaders().put("Cookie", "{}");
        }
    }

    public void applyMojangAuthReq(Request<?> request) {
        if (request instanceof RealmsTokenRequest r) {
            log.info("[Skydiao MCA] Realms x-mojangauth placeholder applied");
            r.xsdConnection().setRequestProperty("x-mojangauth", "{}");
            r.xsdTokenHeaders().put("x-mojangauth", "{}");
        }
    }

    private static String getSuspiciousInfo(String stack) {
        List<EntrypointContainer<?>> list = new ArrayList<>();
        list.addAll(FabricLoaderImpl.INSTANCE.getEntrypointContainers("main", ModInitializer.class));
        list.addAll(FabricLoaderImpl.INSTANCE.getEntrypointContainers("client", ClientModInitializer.class));

        for (EntrypointContainer<?> container : list) {
            String entryPoint = container.getDefinition();
            Matcher matcher = Pattern.compile(".*?\\..*?\\..*?\\.").matcher(entryPoint);
            String packageName = matcher.find() ? matcher.group() : null;
            if(packageName != null) {
                if(stack.startsWith(packageName)) {
                    return container.getProvider().getMetadata().getName();
                }
            }
        }

        return "Unknown";
    }

    public static class FakeString implements java.io.Serializable, Comparable<String>, CharSequence, Constable {

        private final String callingTarget;
        private final String callerStack;

        private FakeString(String callingTarget, String callerStack) {
            this.callingTarget = callingTarget;
            this.callerStack = callerStack;
        }

        interface StringGetter {
            String get();
        }

        public static String genFakeString(String callingTarget, String callerStack) {
            // return new FakeString(callingTarget, callerStack);
            FakeString ret = new FakeString(callingTarget, callerStack);
            // future.complete(ret);
            StringGetter container = new StringGetter() {
                public String obj;

                @Override
                public String get() {
                    return obj;
                }
            };

            try {
                Field field = container.getClass().getDeclaredField("obj");
                UnsafeUtils.applyValueToField(field, container, ret);
                return container.get();
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public int length() {
            throw genException();
        }

        @Override
        public boolean isEmpty() {
            throw genException();
        }

        @Override
        public char charAt(int index) {
            throw genException();
        }

        public int codePointAt(int index) {
            throw genException();
        }

        public int codePointBefore(int index) {
            throw genException();
        }

        public int codePointCount(int beginIndex, int endIndex) {
            throw genException();
        }

        public int offsetByCodePoints(int index, int codePointOffset) {
            throw genException();
        }

        @Override
        public void getChars(int srcBegin, int srcEnd, char[] dst, int dstBegin) {
            throw genException();
        }

        @Deprecated
        public void getBytes(int srcBegin, int srcEnd, byte[] dst, int dstBegin) {
            throw genException();
        }

        public byte[] getBytes(String charsetName) throws UnsupportedEncodingException {
            throw genException();
        }

        public byte[] getBytes(Charset charset) {
            throw genException();
        }

        public byte[] getBytes() {
            throw genException();
        }

        @Override
        public boolean equals(Object anObject) {
            throw genException();
        }

        public boolean contentEquals(StringBuffer sb) {
            throw genException();
        }

        public boolean contentEquals(CharSequence cs) {
            throw genException();
        }

        public boolean equalsIgnoreCase(String anotherString) {
            throw genException();
        }

        @Override
        public int compareTo(String anotherString) {
            throw genException();
        }

        public int compareToIgnoreCase(String str) {
            throw genException();
        }

        public boolean regionMatches(int toffset, String other, int ooffset, int len) {
            throw genException();
        }

        public boolean regionMatches(boolean ignoreCase, int toffset, String other, int ooffset, int len) {
            throw genException();
        }

        public boolean startsWith(String prefix, int toffset) {
            throw genException();
        }

        public boolean startsWith(String prefix) {
            throw genException();
        }

        public boolean endsWith(String suffix) {
            throw genException();
        }

        @Override
        public int hashCode() {
            throw genException();
        }

        public int indexOf(int ch) {
            throw genException();
        }

        public int indexOf(int ch, int fromIndex) {
            throw genException();
        }

        public int indexOf(int ch, int fromIndex, int endIndex) {
            throw genException();
        }

        public int lastIndexOf(int ch) {
            throw genException();
        }

        public int lastIndexOf(int ch, int fromIndex) {
            throw genException();
        }

        public int indexOf(String str) {
            throw genException();
        }

        public int indexOf(String str, int fromIndex) {
            throw genException();
        }

        public int indexOf(String str, int fromIndex, int endIndex) {
            throw genException();
        }

        public int lastIndexOf(String str) {
            throw genException();
        }

        public int lastIndexOf(String str, int fromIndex) {
            throw genException();
        }

        public String substring(int beginIndex) {
            throw genException();
        }

        public String substring(int beginIndex, int endIndex) {
            throw genException();
        }

        @Override
        public CharSequence subSequence(int beginIndex, int endIndex) {
            throw genException();
        }

        public String concat(String str) {
            throw genException();
        }

        public String replace(char oldChar, char newChar) {
            throw genException();
        }

        public boolean matches(String regex) {
            throw genException();
        }

        public boolean contains(CharSequence s) {
            throw genException();
        }

        public String replaceFirst(String regex, String replacement) {
            throw genException();
        }

        public String replaceAll(String regex, String replacement) {
            throw genException();
        }

        public String replace(CharSequence target, CharSequence replacement) {
            throw genException();
        }

        public String[] split(String regex, int limit) {
            throw genException();
        }

        public String[] splitWithDelimiters(String regex, int limit) {
            throw genException();
        }

        public String[] split(String regex) {
            throw genException();
        }

        public static String join(CharSequence delimiter, CharSequence... elements) {
            throw genException(null);
        }

        public static String join(CharSequence delimiter, Iterable<? extends CharSequence> elements) {
            throw genException(null);
        }

        public String toLowerCase(Locale locale) {
            throw genException();
        }

        public String toLowerCase() {
            throw genException();
        }

        public String toUpperCase(Locale locale) {
            throw genException();
        }

        public String toUpperCase() {
            throw genException();
        }

        public String trim() {
            throw genException();
        }

        public String strip() {
            throw genException();
        }

        public String stripLeading() {
            throw genException();
        }

        public String stripTrailing() {
            throw genException();
        }

        public boolean isBlank() {
            throw genException();
        }

        public Stream<String> lines() {
            throw genException();
        }

        public String indent(int n) {
            throw genException();
        }

        public String stripIndent() {
            throw genException();
        }

        public String translateEscapes() {
            throw genException();
        }

        public <R> R transform(Function<? super String, ? extends R> transformer) {
            throw genException();
        }

        @Override
        public String toString() {
            throw genException();
        }

        @Override
        public IntStream chars() {
            throw genException();
        }

        @Override
        public IntStream codePoints() {
            throw genException();
        }

        public char[] toCharArray() {
            throw genException();
        }

        public static String format(String format, Object... args) {
            throw genException(null);
        }

        public static String format(Locale l, String format, Object... args) {
            throw genException(null);
        }

        public String formatted(Object... args) {
            throw genException();
        }

        public static String valueOf(Object obj) {
            throw genException(null);
        }

        public static String valueOf(char[] data) {
            throw genException(null);
        }

        public static String valueOf(char[] data, int offset, int count) {
            throw genException(null);
        }

        public static String copyValueOf(char[] data, int offset, int count) {
            throw genException(null);
        }

        public static String copyValueOf(char[] data) {
            throw genException(null);
        }

        public static String valueOf(boolean b) {
            throw genException(null);
        }

        public static String valueOf(char c) {
            throw genException(null);
        }

        public static String valueOf(int i) {
            throw genException(null);
        }

        public static String valueOf(long l) {
            throw genException(null);
        }

        public static String valueOf(float f) {
            throw genException(null);
        }

        public static String valueOf(double d) {
            throw genException(null);
        }

        public String intern() {
            throw genException();
        }

        public String repeat(int count) {
            throw genException();
        }

        @Override
        public Optional<String> describeConstable() {
            throw genException();
        }

        public String resolveConstantDesc(MethodHandles.Lookup lookup) throws ReflectiveOperationException {
            throw genException();
        }

        public String getCallingTarget() {
            return callingTarget;
        }

        public String getCallerStack() {
            return callerStack;
        }

        private UnsupportedOperationException genException() {
            return genException(this);
        }

        private static UnsupportedOperationException genException(FakeString this$) {
            if(this$ != null) throwException(this$.callingTarget, this$.callerStack);
            if(!Minecraft.getInstance().isSameThread()) {
                log.fatal("调用者来自非主线程, 已尝试强制冻结该线程" + (this$ == null ? null : ": " + this$.callerStack + " -> " + this$.callingTarget));
                log.catching(new Throwable());
                while(true) {
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } catch (InterruptedException e) {
                        continue;
                    }
                }
            }
            return new UnsupportedOperationException();
        }

    }

}
