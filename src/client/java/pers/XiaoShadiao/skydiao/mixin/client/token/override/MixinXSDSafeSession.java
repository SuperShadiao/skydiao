package pers.XiaoShadiao.skydiao.mixin.client.token.override;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.exceptions.MinecraftClientException;
import com.mojang.authlib.exceptions.MinecraftClientHttpException;
import com.mojang.authlib.minecraft.client.MinecraftClient;
import com.mojang.authlib.minecraft.client.ObjectMapper;
import com.mojang.authlib.services.response.ErrorResponse;
import com.mojang.realmsclient.client.Request;
import com.mojang.util.UndashedUuid;
import net.minecraft.client.User;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.UnsafeUtils;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.RealmsTokenRequest;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.XSDSafeSession;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Mixin(value = XSDSafeSession.class, priority = Integer.MIN_VALUE)
public class MixinXSDSafeSession extends User {

    public MixinXSDSafeSession(String name, UUID uuid, String accessToken, Optional<String> xuid, Optional<String> clientId) {
        super(name, uuid, accessToken, xuid, clientId);
    }

    @Shadow
    private static String decodeString(String message) { return null; }

    @Overwrite @Final
    private String bridgeGetAccessToken() {
        if(StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass() != XSDSafeSession.class) {
            UnsafeUtils.throwException(new IllegalAccessException());
            throw null;
        } else {
            return super.getAccessToken();
        }
    }

    @Overwrite @Final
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

    @Overwrite @Final
    public void applySidReq(Request<?> request) {
        if (request instanceof RealmsTokenRequest r) {
            ToolList.getInstance().log.info("[Skydiao MCA] Realms sid placeholder applied");
            request.cookie("sid", "token:{}:" + UndashedUuid.toString(this.getProfileId()));
            r.xsdTokenHeaders().put("Cookie", "{}");
        }
    }

    @Overwrite @Final
    public void applyMojangAuthReq(Request<?> request) {
        if (request instanceof RealmsTokenRequest r) {
            ToolList.getInstance().log.info("[Skydiao MCA] Realms x-mojangauth placeholder applied");
            r.xsdConnection().setRequestProperty("x-mojangauth", "{}");
            r.xsdTokenHeaders().put("x-mojangauth", "{}");
        }
    }

    @Overwrite @Final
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
            ToolList.getInstance().log.info("[Skydiao MCA] {} {} {} -> {}", authenticated ? "AUTH" : "ANON", method, XSDSafeSession.safeUrlForLog(url), status);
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
            ToolList.getInstance().log.warn("[Skydiao MCA] {} {} failed: {}", method, XSDSafeSession.safeUrlForLog(url), e.toString());
            throw new MinecraftClientException(MinecraftClientException.ErrorType.SERVICE_UNAVAILABLE,
                    "Failed to read from " + url + " due to " + e.getMessage(), e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
