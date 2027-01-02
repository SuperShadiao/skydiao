package pers.XiaoShadiao.skydiao.utils.equipment;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.RegistryOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.PlayerProfileStore;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 缓存玩家的 4 件装备（项链 / 斗篷 / 腰带 / 手套），供背包界面的装备栏显示。
 *
 * <p>Hypixel 不提供装备接口，只能在玩家打开 {@code /stats} 或 {@code /equipment} 时
 * 扫描容器第 1 列并本地保存。缓存按 玩家 UUID / Profile ID 分开，和
 * {@link pers.XiaoShadiao.skydiao.utils.storage.ContainerStorageCache} 一致。</p>
 */
public final class EquipmentCache implements PlayerProfileStore.ProfileAwareCache {

    public static final EquipmentCache INSTANCE = new EquipmentCache();
    public static final int SLOT_COUNT = 4;

    private static final String CACHE_FOLDER = "equipment";
    private static final Logger LOGGER = LogManager.getLogger("XSD Equipment");
    /**
     * {@code /stats} 的 {@code Stats & Equipment} 与 {@code /ld} 的 {@code Loadouts}
     * 都在第 1 列显示当前真正装备的物品（空槽是 {@code Empty ...} 浅灰玻璃板）。
     * {@code Loadouts} 第 2/3 页是套装预览列表，装备列会变，只读第 1 页。
     */
    private static final Pattern EQUIPMENT_MENU = Pattern.compile(
            "^(?:\\((\\d+)/\\d+\\)\\s*)?(?:Stats & Equipment|Loadouts)$");
    /**
     * {@code /eq} 打开的 {@code Equipment Sets} 是套装编辑器：底部 9 个染料中绿色表示当前装备的套装，
     * 该列上方 4 行就是已装备的 4 件物品。
     */
    private static final Pattern EQUIPMENT_SETS_MENU = Pattern.compile(
            "^(?:\\(\\d+/\\d+\\)\\s*)?Equipment Sets$");
    private static final String[] SLOT_NAMES = {"项链", "斗篷", "腰带", "手套"};

    private final ItemStack[] items = new ItemStack[SLOT_COUNT];
    private Path loadedFile;
    private volatile boolean loaded;
    /** /eq 界面的状态检测：只有同一界面内绿色染料消失才算解除装备。 */
    private AbstractContainerScreen<?> lastSetsScreen;
    private String lastSetsTitle = "";
    private int lastEquippedColumn = -1;

    private EquipmentCache() {
        Arrays.fill(items, ItemStack.EMPTY);
        PlayerProfileStore.register(this);
    }

    public static String slotName(int index) {
        return index >= 0 && index < SLOT_NAMES.length ? SLOT_NAMES[index] : "";
    }

    public ItemStack get(int index) {
        ensureLoaded();
        if (index < 0 || index >= items.length) {
            return ItemStack.EMPTY;
        }
        return items[index];
    }

    public ItemStack[] snapshot() {
        ensureLoaded();
        return items.clone();
    }

    @Override
    public void flushBeforeProfileChange() {
        if (ConfigManager.equipmentDisplay.getValue() && loaded && ToolList.mc.level != null) {
            save();
        }
    }

    @Override
    public void reloadForProfile(boolean migrateUnknownData) {
        resetScreen();
        ItemStack[] previous = migrateUnknownData && loaded && ConfigManager.equipmentDisplay.getValue()
                ? snapshot() : null;
        Arrays.fill(items, ItemStack.EMPTY);
        loaded = false;
        loadedFile = currentFile();
        if (previous == null) return;
        ensureLoaded();
        if (!hasAny(items) && hasAny(previous)) {
            System.arraycopy(previous, 0, items, 0, SLOT_COUNT);
            save();
        }
    }

    public void resetScreen() {
        lastSetsScreen = null;
        lastSetsTitle = "";
        lastEquippedColumn = -1;
    }

    /**
     * 每 tick 调用：{@code /stats} 读第 1 列；{@code /eq} 读当前已装备套装所在列。
     */
    public void captureCurrentScreen() {
        Screen screen = ToolList.mc.gui == null ? null : ToolList.mc.gui.screen();
        if (lastSetsScreen != null && lastSetsScreen != screen) resetScreen();
        if (!(screen instanceof AbstractContainerScreen<?> container)) {
            return;
        }
        String title = ToolList.getInstance()
                .deleteColorCode(container.getTitle().getString()).trim();
        Matcher menu = EQUIPMENT_MENU.matcher(title);
        if (menu.matches()) {
            String page = menu.group(1);
            if (page == null || "1".equals(page)) {
                ensureLoaded();
                readColumn(container, 1);
            }
        } else if (EQUIPMENT_SETS_MENU.matcher(title).matches()) {
            ensureLoaded();
            captureEquipmentSets(container, title);
        }
    }

    /**
     * {@code /eq} 的 {@code Equipment Sets} 界面：底部一行是 9 个套装染料，
     * 绿色染料表示当前已装备的套装，其列索引对应上方 4 行里的装备。
     *
     * <p>解除装备时 Hypixel 会把绿色染料变成灰色。这里通过“同一个界面内从有绿色
     * 变成没有绿色”来检测解除，并立即清空，不依赖点击事件或界面刷新时机。
     * 翻页时标题的页码会变化，此时重置状态，避免把另一页没有绿色误判成解除。</p>
     */
    private void captureEquipmentSets(AbstractContainerScreen<?> container, String title) {
        if (container != lastSetsScreen) {
            lastSetsScreen = container;
            lastSetsTitle = title;
            lastEquippedColumn = -1;
        } else if (!title.equals(lastSetsTitle)) {
            lastSetsTitle = title;
            lastEquippedColumn = -1;
            return;
        }

        List<Slot> slots = container.getMenu().slots;
        int equippedColumn = -1;
        for (int i = 36; i < Math.min(slots.size(), 45); i++) {
            if (slots.get(i).getItem().is(Items.DYE.lime())) {
                equippedColumn = i % 9;
                break;
            }
        }
        if (equippedColumn < 0) {
            if (lastEquippedColumn >= 0) {
                clearAll();
            }
            lastEquippedColumn = -1;
            return;
        }
        lastEquippedColumn = equippedColumn;

        List<ItemStack> columnItems = new ArrayList<>(SLOT_COUNT);
        for (int row = 0; row < SLOT_COUNT; row++) {
            int index = row * 9 + equippedColumn;
            if (index >= slots.size()) {
                return;
            }
            ItemStack stack = slots.get(index).getItem();
            if (stack.isEmpty() || stack.is(Items.STAINED_GLASS_PANE.black())) {
                columnItems.add(ItemStack.EMPTY);
                continue;
            }
            String name = ToolList.getInstance()
                    .deleteColorCode(stack.getHoverName().getString()).trim().toLowerCase(Locale.ROOT);
            boolean empty = name.startsWith("empty") || name.startsWith("slot ");
            columnItems.add(empty ? ItemStack.EMPTY : stack.copy());
        }
        applyColumn(columnItems);
    }

    private void readColumn(AbstractContainerScreen<?> container, int column) {
        List<Slot> slots = container.getMenu().slots;
        List<ItemStack> columnItems = new ArrayList<>(SLOT_COUNT);
        // 装备列跨第 1-4 行（索引 1、10、19、28、37），菜单共 6 行，所以扫满 54 格。
        for (int i = 0; i < Math.min(slots.size(), 54); i++) {
            if (i % 9 != column) {
                continue;
            }
            ItemStack stack = slots.get(i).getItem();
            if (stack.isEmpty() || stack.is(Items.STAINED_GLASS_PANE.black())) {
                continue;
            }
            String name = ToolList.getInstance()
                    .deleteColorCode(stack.getHoverName().getString()).trim().toLowerCase(Locale.ROOT);
            boolean empty = name.startsWith("empty") || name.startsWith("slot ");
            columnItems.add(empty ? ItemStack.EMPTY : stack.copy());
        }
        // 列内槽位数量对不上说明不是装备界面（或界面还没加载完），不要覆盖已有数据。
        if (columnItems.size() < SLOT_COUNT) {
            return;
        }
        applyColumn(columnItems);
    }

    private void applyColumn(List<ItemStack> columnItems) {
        boolean changed = false;
        for (int i = 0; i < SLOT_COUNT; i++) {
            ItemStack next = columnItems.get(i);
            if (!ItemStack.matches(items[i], next)) {
                items[i] = next;
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    /**
     * 清空 4 个装备槽（解除装备时使用）。
     */
    public void clearAll() {
        boolean changed = false;
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (!items[i].isEmpty()) {
                items[i] = ItemStack.EMPTY;
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    private static boolean hasAny(ItemStack[] stacks) {
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static Path currentFile() {
        return PlayerProfileStore.currentFile(CACHE_FOLDER);
    }

    private void ensureLoaded() {
        if (loaded || ToolList.mc.level == null) {
            return;
        }
        Path file = currentFile();
        if (!file.equals(loadedFile)) {
            loadedFile = file;
            Arrays.fill(items, ItemStack.EMPTY);
        }
        if (!Files.exists(file)) {
            loaded = true;
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonArray array = root.getAsJsonArray("items");
            if (array != null) {
                for (var element : array) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject entry = element.getAsJsonObject();
                    int slot = entry.get("slot").getAsInt();
                    if (slot < 0 || slot >= SLOT_COUNT || !entry.has("data")) {
                        continue;
                    }
                    items[slot] = decodeStack(entry.get("data").getAsString());
                }
            }
            loaded = true;
        } catch (Exception exception) {
            LOGGER.warn("读取装备缓存失败: {}", file, exception);
            loaded = true;
        }
    }

    private void save() {
        try {
            RegistryOps<Tag> ops = ops();
            JsonArray array = new JsonArray();
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (items[i].isEmpty()) {
                    continue;
                }
                JsonObject entry = new JsonObject();
                entry.addProperty("slot", i);
                entry.addProperty("data", encodeStack(items[i], ops));
                array.add(entry);
            }
            JsonObject root = new JsonObject();
            root.add("items", array);

            Path file = currentFile();
            Files.createDirectories(file.getParent());
            Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            LOGGER.warn("保存装备缓存失败: {}", currentFile(), exception);
        }
    }

    private static String encodeStack(ItemStack stack, RegistryOps<Tag> ops) {
        Tag tag = ItemStack.CODEC.encodeStart(ops, stack).getOrThrow();
        CompoundTag root = new CompoundTag();
        root.put("item", tag);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            NbtIo.writeCompressed(root, output);
        } catch (Exception exception) {
            throw new IllegalStateException("写入装备物品 NBT 失败", exception);
        }
        return Base64.getEncoder().encodeToString(output.toByteArray());
    }

    private static ItemStack decodeStack(String base64) {
        try {
            byte[] bytes = Base64.getDecoder().decode(base64);
            CompoundTag root = NbtIo.readCompressed(
                    new ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
            Tag tag = root.get("item");
            if (tag == null) {
                return ItemStack.EMPTY;
            }
            return ItemStack.CODEC.parse(ops(), tag).getOrThrow();
        } catch (Exception exception) {
            LOGGER.warn("读取缓存的装备物品失败", exception);
            return ItemStack.EMPTY;
        }
    }

    private static RegistryOps<Tag> ops() {
        return RegistryOps.create(NbtOps.INSTANCE, ToolList.mc.level.registryAccess());
    }
}
