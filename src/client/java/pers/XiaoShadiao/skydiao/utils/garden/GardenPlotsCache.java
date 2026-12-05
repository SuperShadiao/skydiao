package pers.XiaoShadiao.skydiao.utils.garden;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import pers.XiaoShadiao.skydiao.utils.PlayerProfileStore;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * 花园地皮缓存：记录 Configure Plots 菜单里的地皮名称/图标，并按 玩家 UUID / Profile ID 落盘。
 *
 * <p>面板槽位顺序与 Configure Plots 菜单的行优先顺序一致；害虫从 Tab 列表的
 * {@code Plots: 1, 2} 行解析后通过 {@link #slotForPlot(int)} 映射到面板槽位。
 */
public final class GardenPlotsCache {

    public static final GardenPlotsCache INSTANCE = new GardenPlotsCache();

    public static final int SLOT_COUNT = 25;
    /** 面板中的 Barn 槽位，显示磁石并固定传送 /plottp barn。 */
    public static final int BARN_SLOT = 12;

    /** 地皮编号（0 = Barn）→ 面板槽位，布局与 Skyblocker 一致。 */
    private static final int[] PLOT_TO_SLOT = {
            12, 7, 11, 13, 17,
            6, 8, 16, 18, 2,
            10, 14, 22, 1, 3,
            5, 9, 15, 19, 21,
            23, 0, 4, 20, 24
    };

    private static final Logger LOGGER = LogManager.getLogger("XSD GardenPlots");

    private final PlayerProfileStore profiles = new PlayerProfileStore("garden-plots");
    private final GardenPlot[] plots = new GardenPlot[SLOT_COUNT];
    private Path loadedFile;
    private volatile boolean loaded;
    private volatile boolean dirty;
    private long lastSaveTime;
    private int revision;

    private GardenPlotsCache() {
    }

    /**
     * @param name       地皮名，用于 /plottp
     * @param icon       Configure Plots 菜单里的 Skyblock 物品 id（可能为空）
     * @param iconItem   原版物品注册名，NEU 数据不可用时兜底
     * @param customIcon 玩家右键选择的自定义 NEU 图标；为空时使用默认图标
     */
    public record GardenPlot(String name, String icon, String iconItem, @Nullable String customIcon) {
        public GardenPlot {
            name = name == null ? "" : name;
            icon = icon == null ? "" : icon;
            iconItem = iconItem == null ? "" : iconItem;
        }

        public GardenPlot withCustomIcon(@Nullable String custom) {
            return new GardenPlot(name, icon, iconItem, custom);
        }
    }

    /** 地皮编号 → 面板槽位；未知编号返回 -1。 */
    public static int slotForPlot(int plot) {
        return plot >= 0 && plot < PLOT_TO_SLOT.length ? PLOT_TO_SLOT[plot] : -1;
    }

    @Nullable
    public GardenPlot plot(int slot) {
        ensureLoaded();
        return slot >= 0 && slot < plots.length ? plots[slot] : null;
    }

    public int revision() {
        return revision;
    }

    /** 面板槽位对应要渲染的物品；Barn 固定为磁石，无数据返回空。 */
    public ItemStack itemFor(int slot) {
        if (slot == BARN_SLOT) {
            return new ItemStack(Items.LODESTONE);
        }
        GardenPlot plot = plot(slot);
        if (plot == null) {
            return ItemStack.EMPTY;
        }

        String custom = plot.customIcon();
        String icon = custom != null && !custom.isBlank() ? custom : plot.icon();
        if (!icon.isBlank()) {
            NeuItemRepository.INSTANCE.ensureLoaded();
            ItemStack stack = NeuItemRepository.INSTANCE.createItemStack(icon);
            if (!stack.isEmpty() && !stack.is(Items.BARRIER)) {
                return stack;
            }
        }

        if (!plot.iconItem().isBlank()) {
            try {
                Item item = BuiltInRegistries.ITEM
                        .getOptional(Identifier.parse(plot.iconItem())).orElse(Items.AIR);
                if (item != Items.AIR) {
                    return new ItemStack(item);
                }
            } catch (Exception ignored) {
            }
        }
        return new ItemStack(Items.BARRIER);
    }

    /**
     * 关闭 Configure Plots 菜单时扫描 5×5 地皮图标。
     * 菜单里第 2~6 列是地皮，行优先索引即面板槽位；22 号为 Barn 图标，跳过。
     */
    public void captureConfigurePlots(ChestMenu menu) {
        ensureLoaded();
        boolean changed = false;
        for (int row = 0; row < 5; row++) {
            for (int i = row * 9 + 2; i < row * 9 + 7; i++) {
                if (i == 22 || i >= menu.slots.size()) {
                    continue;
                }
                ItemStack stack = menu.slots.get(i).getItem();
                if (stack.isEmpty()
                        || stack.is(Items.STAINED_GLASS_PANE.red())
                        || stack.is(Items.STAINED_GLASS_PANE.black())
                        || stack.is(Items.OAK_BUTTON)) {
                    continue;
                }
                String rawName = ChatFormatting.stripFormatting(stack.getHoverName().getString());
                String[] parts = rawName.split("-", 2);
                if (parts.length < 2) {
                    continue;
                }
                int slot = (i / 9) * 5 + (i % 9 - 2);
                String icon = ToolList.getInstance().tryGetSkyblockItemId(stack);
                String iconItem = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                GardenPlot previous = plots[slot];
                String custom = previous == null ? null : previous.customIcon();
                GardenPlot plot = new GardenPlot(parts[1].trim(), icon, iconItem, custom);
                if (!plot.equals(previous)) {
                    plots[slot] = plot;
                    changed = true;
                }
            }
        }
        if (changed) {
            revision++;
            dirty = true;
        }
    }

    /** 右键选择图标后保存；传入 null 表示恢复默认图标。 */
    public void setCustomIcon(int slot, @Nullable String internalName) {
        ensureLoaded();
        GardenPlot plot = slot >= 0 && slot < plots.length ? plots[slot] : null;
        if (plot == null) {
            return;
        }
        String normalized = internalName == null || internalName.isBlank() ? null : internalName.trim();
        if (Objects.equals(plot.customIcon(), normalized)) {
            return;
        }
        plots[slot] = plot.withCustomIcon(normalized);
        revision++;
        dirty = true;
    }

    public void setProfileId(String newProfileId) {
        if (newProfileId == null || newProfileId.isBlank()) {
            return;
        }
        ensureIdentity();

        String normalized = newProfileId.toLowerCase(Locale.ROOT);
        if (normalized.equals(profiles.profileId())) {
            return;
        }
        if (dirty && ToolList.mc.level != null) {
            save();
        }

        boolean previousUnknown = profiles.isUnknownProfile();
        GardenPlot[] previous = previousUnknown ? plots.clone() : null;

        profiles.setProfileId(normalized);
        Arrays.fill(plots, null);
        loaded = false;
        loadedFile = profiles.currentFile();
        dirty = false;
        revision++;
        ensureLoaded();

        // 聊天栏 Profile ID 到达前可能已经扫过地皮，迁移到新 profile 文件。
        if (previous != null) {
            boolean migrated = false;
            for (int i = 0; i < plots.length; i++) {
                if (plots[i] == null && previous[i] != null) {
                    plots[i] = previous[i];
                    migrated = true;
                }
            }
            if (migrated) {
                dirty = true;
                revision++;
            }
        }
    }

    private void ensureIdentity() {
        if (profiles.ensureIdentity()) {
            Arrays.fill(plots, null);
            loaded = false;
            loadedFile = null;
            revision++;
        }
    }

    public void ensureLoaded() {
        ensureIdentity();
        if (loaded || ToolList.mc.level == null) {
            return;
        }
        Path file = profiles.currentFile();
        if (!file.equals(loadedFile)) {
            Arrays.fill(plots, null);
            loadedFile = file;
            revision++;
        }
        if (!Files.exists(file)) {
            loaded = true;
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonArray array = root.getAsJsonArray("plots");
            if (array != null) {
                for (int i = 0; i < Math.min(array.size(), plots.length); i++) {
                    JsonElement element = array.get(i);
                    if (element == null || !element.isJsonObject()) {
                        continue;
                    }
                    JsonObject json = element.getAsJsonObject();
                    plots[i] = new GardenPlot(
                            getString(json, "name"),
                            getString(json, "icon"),
                            getString(json, "iconItem"),
                            getStringOrNull(json, "customIcon"));
                }
            }
            loaded = true;
            revision++;
            LOGGER.info("已加载花园地皮缓存: {}", file);
        } catch (Exception exception) {
            loaded = true;
            LOGGER.warn("读取花园地皮缓存失败: {}", file, exception);
        }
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

    private void save() {
        try {
            JsonArray array = new JsonArray();
            for (GardenPlot plot : plots) {
                if (plot == null) {
                    array.add(JsonNull.INSTANCE);
                    continue;
                }
                JsonObject json = new JsonObject();
                json.addProperty("name", plot.name());
                json.addProperty("icon", plot.icon());
                json.addProperty("iconItem", plot.iconItem());
                if (plot.customIcon() != null) {
                    json.addProperty("customIcon", plot.customIcon());
                }
                array.add(json);
            }
            JsonObject root = new JsonObject();
            root.add("plots", array);

            Path file = profiles.currentFile();
            Files.createDirectories(file.getParent());
            Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
            dirty = false;
        } catch (Exception exception) {
            LOGGER.warn("保存花园地皮缓存失败: {}", profiles.currentFile(), exception);
        }
    }

    private static String getString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }

    private static @Nullable String getStringOrNull(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        String value = element.getAsString();
        return value.isBlank() ? null : value;
    }
}
