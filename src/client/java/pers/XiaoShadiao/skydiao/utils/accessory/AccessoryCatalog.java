package pers.XiaoShadiao.skydiao.utils.accessory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.config.ConfigManager;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 配件目录：从后端拉取「配件 → 升级链 family / 档位 tier / 来源」数据。
 *
 * <p>数据由后端从 Hypixel 官方 items 接口 + NEU 仓库的 MIT 升级表推导，客户端只做查表。
 * 磁盘缓存到 {@code config/小沙雕_config/skydiao/accessories.json}，带 ETag 做条件请求。
 */
public final class AccessoryCatalog {

    private static final Logger LOGGER = LogManager.getLogger("XSD Accessory");

    private static final String URL = "https://skb.xiaoshadiao.club/api/accessories";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final long REFRESH_INTERVAL_MS = 6 * 60 * 60 * 1000L;

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static volatile Map<String, Entry> items = Map.of();
    private static volatile Map<String, Integer> familyMaxTier = Map.of();
    private static volatile String etag;
    private static volatile String updatedAt = "";
    private static volatile boolean loaded;
    private static ScheduledExecutorService executor;

    /**
     * 单个配件信息。
     *
     * @param family 升级链分组 ID（不透明字符串，只做相等比较），无链时为 null
     * @param tier   链内档位，从 1 开始；无链时为 0
     * @param origin 来源，目前只有 {@code RIFT}
     */
    public record Entry(String family, int tier, String origin) {

        public boolean hasFamily() {
            return family != null && !family.isBlank();
        }

        public boolean isRift() {
            return "RIFT".equals(origin);
        }
    }

    private AccessoryCatalog() {
    }

    public static synchronized void init() {
        if (executor != null) return;

        ensureLoaded();

        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "skydiao-accessory");
            thread.setDaemon(true);
            return thread;
        });
        executor.execute(AccessoryCatalog::runSafely);
        executor.scheduleWithFixedDelay(AccessoryCatalog::runSafely,
                REFRESH_INTERVAL_MS, REFRESH_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    public static void ensureLoaded() {
        if (loaded) return;
        synchronized (AccessoryCatalog.class) {
            if (loaded) return;
            loaded = true;
            loadFromDisk();
        }
    }

    public static boolean isReady() {
        return !items.isEmpty();
    }

    public static Entry get(String internalName) {
        if (internalName == null || internalName.isEmpty()) return null;
        return items.get(internalName);
    }

    public static int maxTier(String family) {
        if (family == null) return 0;
        return familyMaxTier.getOrDefault(family, 0);
    }

    public static String updatedAt() {
        return updatedAt;
    }

    public static Path cachePath() {
        return ConfigManager.config_folder.toPath().resolve("accessories.json");
    }

    // ------------------------------------------------------------------
    // 刷新
    // ------------------------------------------------------------------

    private static void runSafely() {
        try {
            refresh();
        } catch (Throwable throwable) {
            LOGGER.warn("配件目录刷新失败", throwable);
        }
    }

    private static void refresh() {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(URL))
                    .timeout(TIMEOUT)
                    .header("Accept", "application/json")
                    .header("User-Agent", "skydiao-accessory/1.0")
                    .GET();
            String currentEtag = etag;
            if (currentEtag != null && !currentEtag.isEmpty()) {
                builder.header("If-None-Match", currentEtag);
            }

            HttpResponse<String> response = HTTP_CLIENT.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() == 304) {
                return;
            }
            if (response.statusCode() == 503) {
                LOGGER.warn("配件目录后端数据尚未就绪 (503)");
                return;
            }
            if (response.statusCode() != 200) {
                LOGGER.warn("获取配件目录失败: HTTP {}", response.statusCode());
                return;
            }

            JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
            Map<String, Entry> parsed = parse(root);
            if (parsed.isEmpty()) {
                LOGGER.warn("配件目录响应缺少 items，保留旧数据");
                return;
            }

            Map<String, Integer> maxTiers = computeFamilyMaxTier(parsed);
            items = Map.copyOf(parsed);
            familyMaxTier = Map.copyOf(maxTiers);
            updatedAt = stringOr(root, "updatedAt", "");
            etag = response.headers().firstValue("ETag").orElse(null);
            saveToDisk(response.body());
            LOGGER.info("配件目录已更新: {} 项, {} 个 family, 版本 {}",
                    parsed.size(), maxTiers.size(), updatedAt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.warn("获取配件目录失败", e);
        }
    }

    private static Map<String, Entry> parse(JsonObject root) {
        JsonElement itemsElement = root.get("items");
        if (itemsElement == null || !itemsElement.isJsonObject()) {
            return Map.of();
        }
        Map<String, Entry> parsed = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : itemsElement.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject object = entry.getValue().getAsJsonObject();
            String family = stringOrNull(object, "family");
            int tier = intOr(object, "tier", 0);
            String origin = stringOrNull(object, "origin");
            parsed.put(entry.getKey(), new Entry(
                    family == null || family.isBlank() ? null : family,
                    tier, origin));
        }
        return parsed;
    }

    private static Map<String, Integer> computeFamilyMaxTier(Map<String, Entry> parsed) {
        Map<String, Integer> maxTiers = new HashMap<>();
        for (Entry entry : parsed.values()) {
            if (!entry.hasFamily()) continue;
            maxTiers.merge(entry.family(), entry.tier(), Math::max);
        }
        return maxTiers;
    }

    // ------------------------------------------------------------------
    // 磁盘缓存
    // ------------------------------------------------------------------

    private static void loadFromDisk() {
        Path path = cachePath();
        if (!Files.exists(path)) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            etag = stringOrNull(root, "etag");
            JsonObject payload = root.getAsJsonObject("payload");
            if (payload == null) {
                return;
            }
            Map<String, Entry> parsed = parse(payload);
            if (parsed.isEmpty()) {
                return;
            }
            items = Map.copyOf(parsed);
            familyMaxTier = Map.copyOf(computeFamilyMaxTier(parsed));
            updatedAt = stringOr(payload, "updatedAt", "");
            LOGGER.info("已加载本地配件目录: {} 项", parsed.size());
        } catch (Exception e) {
            LOGGER.warn("读取本地配件目录失败: {}", path, e);
        }
    }

    private static void saveToDisk(String payload) {
        try {
            JsonObject root = new JsonObject();
            if (etag != null) {
                root.addProperty("etag", etag);
            }
            root.add("payload", JsonParser.parseString(payload).getAsJsonObject());

            Path path = cachePath();
            Files.createDirectories(path.getParent());
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temp, root.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicUnsupported) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOGGER.warn("保存配件目录缓存失败", e);
        }
    }

    private static String stringOr(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static String stringOrNull(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static int intOr(JsonObject object, String key, int fallback) {
        JsonElement element = object.get(key);
        try {
            return element == null || element.isJsonNull() ? fallback : element.getAsInt();
        } catch (Exception e) {
            return fallback;
        }
    }
}
