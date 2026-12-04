package pers.XiaoShadiao.skydiao.utils.accessory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 缓存玩家在 Accessory Bag 里见过的配件，用于 tooltip 的 Collected / Missing 判定。
 *
 * <p>Hypixel 不提供饰品背包 API，只能像容器预览一样在玩家打开背包页时扫描并本地保存。
 * 缓存按 玩家 UUID / Profile ID 分开，与 {@code ContainerStorageCache} 一致。
 */
public final class AccessoryCollectionCache {

    public static final AccessoryCollectionCache INSTANCE = new AccessoryCollectionCache();

    private static final Logger LOGGER = LogManager.getLogger("XSD Accessory");
    /** 兼容 {@code (1/6) Accessory Bag} 和 {@code Accessory Bag (1/6)} 两种标题。 */
    private static final Pattern BAG_TITLE = Pattern.compile(
            "^(?:\\((\\d+)/(\\d+)\\)\\s*)?Accessory Bag(?:\\s*\\((\\d+)/(\\d+)\\))?$");

    private static final Path CONFIG_DIR = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("skydiao/accessory-collection");

    private final Map<Integer, Set<String>> pages = new TreeMap<>();
    private String playerId;
    private String profileId;
    private Path loadedFile;
    private volatile boolean loaded;
    private volatile boolean dirty;
    private long lastSaveTime;

    private AccessoryCollectionCache() {
    }

    /**
     * 由聊天栏的 {@code Profile ID: <uuid>} 调用，切换存档时加载对应的收集缓存。
     */
    public void setProfileId(String newProfileId) {
        if (newProfileId == null || newProfileId.isBlank()) {
            return;
        }
        ensureIdentity();

        String normalized = newProfileId.toLowerCase(Locale.ROOT);
        if (normalized.equals(profileId)) {
            return;
        }

        if (dirty && ToolList.mc.level != null) {
            save();
        }

        boolean previousUnknown = profileId == null || "unknown".equals(profileId);
        Map<Integer, Set<String>> previousPages = previousUnknown ? copyPages() : Map.of();

        profileId = normalized;
        pages.clear();
        loaded = false;
        loadedFile = currentFile();
        dirty = false;
        ensureLoaded();

        if (!previousPages.isEmpty()) {
            previousPages.forEach((page, ids) -> pages.computeIfAbsent(page, k -> new HashSet<>()).addAll(ids));
            dirty = true;
        }
    }

    /**
     * 每 tick 调用：如果当前打开的是 Accessory Bag 页，就把该页的配件记录下来。
     */
    public void captureCurrentScreen() {
        ensureLoaded();
        Screen screen = ToolList.mc.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?> container)) {
            return;
        }
        String title = ToolList.getInstance()
                .deleteColorCode(container.getTitle().getString()).trim();
        Matcher matcher = BAG_TITLE.matcher(title);
        if (!matcher.matches()) {
            return;
        }
        if (!(container.getMenu() instanceof ChestMenu menu)) {
            return;
        }

        int page = 1;
        if (matcher.group(1) != null) {
            page = parseInt(matcher.group(1), 1);
        } else if (matcher.group(3) != null) {
            page = parseInt(matcher.group(3), 1);
        }

        int slotCount = Math.min(menu.slots.size(), menu.getRowCount() * 9);
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < slotCount; i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (stack.isEmpty()) {
                continue;
            }
            String id = ToolList.getInstance().tryGetSkyblockItemId(stack);
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }

        Set<String> existing = pages.get(page);
        if (existing != null && existing.equals(ids)) {
            return;
        }
        pages.put(page, ids);
        dirty = true;
    }

    public void ensureLoaded() {
        ensureIdentity();
        if (loaded || ToolList.mc.level == null) {
            return;
        }
        Path file = currentFile();
        if (!file.equals(loadedFile)) {
            pages.clear();
            loadedFile = file;
        }
        if (!Files.exists(file)) {
            loaded = true;
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonObject pageObject = root.getAsJsonObject("pages");
            if (pageObject != null) {
                for (Map.Entry<String, JsonElement> entry : pageObject.entrySet()) {
                    int page = parseInt(entry.getKey(), -1);
                    if (page < 0) continue;
                    Set<String> ids = new HashSet<>();
                    JsonArray array = entry.getValue().getAsJsonArray();
                    for (JsonElement element : array) {
                        if (element.isJsonPrimitive()) {
                            ids.add(element.getAsString());
                        }
                    }
                    pages.put(page, ids);
                }
            }
            loaded = true;
            LOGGER.info("已加载配件收集缓存: {} 页", pages.size());
        } catch (Exception e) {
            loaded = true;
            LOGGER.warn("读取配件收集缓存失败: {}", file, e);
        }
    }

    private void ensureIdentity() {
        String currentPlayer = currentPlayerId();
        if (!Objects.equals(playerId, currentPlayer)) {
            playerId = currentPlayer;
            profileId = null;
            pages.clear();
            loaded = false;
            loadedFile = null;
        }
    }

    private static String currentPlayerId() {
        return ToolList.mc.getUser() == null
                ? null
                : ToolList.mc.getUser().getProfileId().toString();
    }

    private Path currentFile() {
        String player = playerId == null || playerId.isBlank() ? "unknown-player" : playerId;
        String profile = profileId == null || profileId.isBlank() ? "unknown" : profileId;
        return CONFIG_DIR.resolve(player).resolve(profile + ".json");
    }

    /** 这个存档是否至少扫到过一页；没有数据时不显示 tooltip，避免把全部配件误报为 Missing。 */
    public boolean hasData() {
        ensureLoaded();
        return !pages.isEmpty();
    }

    public boolean isCollected(String internalName) {
        if (internalName == null || internalName.isEmpty()) {
            return false;
        }
        for (Set<String> ids : pages.values()) {
            if (ids.contains(internalName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 已收集的同 family 配件中的最高档位；没有收集到返回 0。
     */
    public int maxOwnedTier(String family) {
        if (family == null || family.isBlank()) {
            return 0;
        }
        int max = 0;
        for (Set<String> ids : pages.values()) {
            for (String id : ids) {
                AccessoryCatalog.Entry entry = AccessoryCatalog.get(id);
                if (entry != null && entry.hasFamily() && family.equals(entry.family())) {
                    max = Math.max(max, entry.tier());
                }
            }
        }
        return max;
    }

    public void flushIfDirty() {
        if (!dirty || ToolList.mc.level == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSaveTime < 1_000L) {
            return;
        }
        lastSaveTime = now;
        save();
    }

    private Map<Integer, Set<String>> copyPages() {
        Map<Integer, Set<String>> copy = new LinkedHashMap<>();
        pages.forEach((page, ids) -> copy.put(page, Set.copyOf(ids)));
        return copy;
    }

    private void save() {
        try {
            JsonObject pageObject = new JsonObject();
            for (Map.Entry<Integer, Set<String>> entry : pages.entrySet()) {
                JsonArray array = new JsonArray();
                List<String> sorted = new ArrayList<>(entry.getValue());
                sorted.sort(String::compareTo);
                for (String id : sorted) {
                    array.add(id);
                }
                pageObject.add(Integer.toString(entry.getKey()), array);
            }
            JsonObject root = new JsonObject();
            root.add("pages", pageObject);

            Path file = currentFile();
            Files.createDirectories(file.getParent());
            Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
            dirty = false;
        } catch (Exception e) {
            LOGGER.warn("保存配件收集缓存失败: {}", currentFile(), e);
        }
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return fallback;
        }
    }
}
