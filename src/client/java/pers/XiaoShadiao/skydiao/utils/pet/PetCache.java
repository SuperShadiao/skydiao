package pers.XiaoShadiao.skydiao.utils.pet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.PlayerProfileStore;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.equipment.EquipmentCache;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 缓存玩家的宠物列表和当前宠物，供背包宠物槽和宠物 HUD 使用。
 *
 * <p>宠物数据来自 {@code /pets}、{@code /stats}、{@code /loadouts} 界面，之后用聊天栏的
 * 召唤 / 收回 / Autopet / 升级 / 更换宠物物品提示保持同步。功能参考 SkyblockAddons 的 Pet Display。</p>
 *
 * <p>裂隙和 Safari 使用独立的宠物，在这两个地方不读取也不显示，避免弄乱主世界的数据。</p>
 */
public final class PetCache implements PlayerProfileStore.ProfileAwareCache {

    public static final PetCache INSTANCE = new PetCache();

    private static final Logger LOGGER = LogManager.getLogger("XSD Pet");
    private static final String CACHE_FOLDER = "pets";
    private static final Pattern PETS_MENU = Pattern.compile("^(?:\\(\\d+/\\d+\\)\\s*)?Pets$");
    /** 和装备缓存一样，Loadouts 只有第 1 页显示当前数据。 */
    private static final Pattern LOADOUTS_MENU = Pattern.compile("^(?:\\(1/\\d+\\)\\s*)?Loadouts$");
    private static final String STATS_MENU = "Stats & Equipment";
    private static final int STATS_PET_SLOT = 47;
    private static final int LOADOUTS_PET_SLOT = 21;
    /** Pets 菜单顶部的骨头，lore 里有 {@code Selected pet: ...}。 */
    private static final int SELECTED_PET_SLOT = 4;
    private static final String SELECTED_PET_PREFIX = "Selected pet:";
    private static final int MENU_SIZE = 54;
    /** 聊天提示后的一小段时间内，菜单里可能还是点击前的旧物品。 */
    private static final long CHAT_PRIORITY_MILLIS = 2_000L;
    private static final long CLICK_VALID_MILLIS = 5_000L;

    private final Map<String, Pet> pets = new LinkedHashMap<>();
    private @Nullable String currentKey;
    private boolean loaded;
    private boolean dirty;
    private boolean initialized;

    private Screen lastScreen;
    private String lastTitle = "";
    private final ItemStack[] seenStacks = new ItemStack[MENU_SIZE];

    private long lastChatMillis;
    private String clickedKey;
    private long clickedMillis;

    private PetCache() {
        PlayerProfileStore.register(this);
    }

    /** 单只宠物；除 {@code stack} 外的字段都由它解析而来。 */
    public record Pet(String key, ItemStack stack, String encoded, Component displayName,
                      String name, int color, int level, double exp, String heldItem, boolean active) {

        static @Nullable Pet of(ItemStack stack) {
            if (stack.isEmpty()) {
                return null;
            }
            String json = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getStringOr("petInfo", "");
            if (json.isEmpty()) {
                return null;
            }
            PetText.PetName petName = PetText.parsePetName(stack.getHoverName());
            if (petName == null) {
                return null;
            }
            try {
                JsonObject info = JsonParser.parseString(json).getAsJsonObject();
                String key = string(info, "uniqueId");
                if (key.isEmpty()) key = string(info, "uuid");
                if (key.isEmpty()) key = string(info, "type") + ":" + string(info, "tier") + ":" + petName.name();
                double exp = info.has("exp") ? info.get("exp").getAsDouble() : 0;
                boolean active = info.has("active") && info.get("active").getAsBoolean();
                ItemStack copy = stack.copy();
                return new Pet(key, copy, EquipmentCache.encodeStack(copy), copy.getHoverName(),
                        petName.name(), petName.color(), petName.level(), exp, string(info, "heldItem"), active);
            } catch (Exception exception) {
                LOGGER.warn("解析宠物失败: {}", json, exception);
                return null;
            }
        }

        private static String string(JsonObject object, String key) {
            JsonElement element = object.get(key);
            return element == null || element.isJsonNull() ? "" : element.getAsString();
        }
    }

    public void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
        CustomFabricEvents.CLIENT_SEND_PACKET_EVENT.register(this::onSendPacket);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(this::saveIfDirty));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> saveIfDirty());
    }

    /** 当前宠物；没有召唤、尚未同步或处于裂隙 / Safari 时返回 null。 */
    public @Nullable Pet current() {
        if (!isAvailable()) {
            return null;
        }
        ensureLoaded();
        return currentKey == null ? null : pets.get(currentKey);
    }

    public static boolean isAvailable() {
        StatusManager status = StatusManager.get();
        return status.isInSkyblock() && !"rift".equals(status.getMode()) && !status.isInSafari();
    }

    // ---------- 界面 ----------

    private void tick() {
        if (!isAvailable()) {
            return;
        }
        ensureLoaded();
        if (!loaded) {
            return;
        }
        Screen screen = ToolList.mc.gui == null ? null : ToolList.mc.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?> container)) {
            lastScreen = null;
            saveIfDirty();
            return;
        }

        String title = ToolList.getInstance().deleteColorCode(container.getTitle().getString()).trim();
        if (screen != lastScreen || !title.equals(lastTitle)) {
            lastScreen = screen;
            lastTitle = title;
            Arrays.fill(seenStacks, null);
        }

        List<Slot> slots = container.getMenu().slots;
        if (slots.size() < MENU_SIZE) {
            return;
        }
        if (PETS_MENU.matcher(title).matches()) {
            scanPetsMenu(slots);
        } else if (STATS_MENU.equals(title)) {
            scanEquippedSlot(slots, STATS_PET_SLOT);
        } else if (LOADOUTS_MENU.matcher(title).matches()) {
            scanEquippedSlot(slots, LOADOUTS_PET_SLOT);
        }
    }

    /** 服务器更新槽位时会换成新的 ItemStack 实例，引用没变就不用重复解析。 */
    private boolean isUnchanged(int index, ItemStack stack) {
        if (seenStacks[index] == stack) {
            return true;
        }
        seenStacks[index] = stack;
        return false;
    }

    private void scanPetsMenu(List<Slot> slots) {
        boolean trustMenu = System.currentTimeMillis() - lastChatMillis > CHAT_PRIORITY_MILLIS;
        for (int i = 10; i < 44; i++) {
            ItemStack stack = slots.get(i).getItem();
            if (isUnchanged(i, stack)) {
                continue;
            }
            Pet pet = Pet.of(stack);
            if (pet == null) {
                continue;
            }
            put(pet);
            if (!trustMenu) {
                continue;
            }
            if (pet.active()) {
                setCurrent(pet.key());
            } else if (pet.key().equals(currentKey)) {
                setCurrent(null);
            }
        }

        ItemStack bone = slots.get(SELECTED_PET_SLOT).getItem();
        if (!isUnchanged(SELECTED_PET_SLOT, bone) && trustMenu) {
            readSelectedPet(bone);
        }
    }

    private void readSelectedPet(ItemStack bone) {
        for (Component line : bone.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) {
            String text = ToolList.getInstance().deleteColorCode(line.getString()).trim();
            if (!text.startsWith(SELECTED_PET_PREFIX)) {
                continue;
            }
            String name = text.substring(SELECTED_PET_PREFIX.length()).replace("✦", "").trim();
            if ("None".equals(name)) {
                setCurrent(null);
                return;
            }
            Pet current = currentKey == null ? null : pets.get(currentKey);
            if (current == null || !current.name().equals(name)) {
                Pet match = find(name, -1, -1);
                setCurrent(match == null ? null : match.key());
            }
            return;
        }
    }

    private void scanEquippedSlot(List<Slot> slots, int index) {
        ItemStack stack = slots.get(index).getItem();
        if (isUnchanged(index, stack)) {
            return;
        }
        Pet pet = Pet.of(stack);
        if (pet != null) {
            put(pet);
            setCurrent(pet.key());
        } else if (stack.is(Items.STAINED_GLASS_PANE.lightGray())) {
            setCurrent(null);
        }
    }

    /** 记录在 Pets 菜单里点了哪只，用来区分名字和稀有度都相同的宠物。 */
    private void onSendPacket(Packet<?> packet) {
        if (!(packet instanceof ServerboundContainerClickPacket click) || !ToolList.mc.isSameThread()) {
            return;
        }
        int index = click.slotNum();
        if (lastScreen == null || index < 0 || index >= MENU_SIZE || !PETS_MENU.matcher(lastTitle).matches()) {
            return;
        }
        // 发包时客户端已经预测性地拿起了物品，槽位是空的，所以读上次扫描到的物品
        ItemStack stack = seenStacks[index];
        Pet pet = stack == null ? null : Pet.of(stack);
        if (pet != null) {
            clickedKey = pet.key();
            clickedMillis = System.currentTimeMillis();
        }
    }

    // ---------- 聊天栏 ----------

    private void onChat(Component message, boolean overlay) {
        if (overlay || !isAvailable()) {
            return;
        }
        PetText.ChatEvent event = PetText.parseChat(message);
        if (event == null) {
            return;
        }
        ensureLoaded();
        if (!loaded) {
            return;
        }
        switch (event.type()) {
            case EQUIP -> {
                lastChatMillis = System.currentTimeMillis();
                // 没缓存过的宠物宁可不显示，也不要继续显示上一只
                Pet pet = find(event.name(), event.color(), event.level());
                setCurrent(pet == null ? null : pet.key());
            }
            case DESPAWN -> {
                lastChatMillis = System.currentTimeMillis();
                setCurrent(null);
            }
            case LEVEL_UP -> onLevelUp(event);
            case HELD_ITEM -> onHeldItemChanged(event);
        }
        clickedKey = null;
    }

    private void onLevelUp(PetText.ChatEvent event) {
        // 经验共享会让没召唤的宠物也升级，优先当前宠物，其次是等级最接近的同名宠物
        Pet pet = pets.values().stream()
                .filter(p -> matches(p, event.name(), event.color()) && p.level() < event.level())
                .max(Comparator.<Pet, Boolean>comparing(p -> p.key().equals(currentKey))
                        .thenComparingInt(Pet::level))
                .orElse(null);
        if (pet == null) {
            return;
        }
        ItemStack stack = pet.stack().copy();
        stack.set(DataComponents.CUSTOM_NAME, PetText.withLevel(stack.getHoverName(), event.level()));
        put(Pet.of(stack));
    }

    private void onHeldItemChanged(PetText.ChatEvent event) {
        Pet pet = currentKey == null ? null : pets.get(currentKey);
        if (pet == null) {
            return;
        }
        String heldItem = findHeldItemId(event.name(), event.color());
        ItemStack stack = pet.stack().copy();
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            JsonObject info = JsonParser.parseString(tag.getStringOr("petInfo", "{}")).getAsJsonObject();
            info.addProperty("heldItem", heldItem);
            tag.putString("petInfo", info.toString());
        });
        put(Pet.of(stack));
    }

    /** 同名宠物物品有多个稀有度，用颜色区分；NEU 数据里查不到时按名字拼一个 id，至少名称能正确显示。 */
    private static String findHeldItemId(String name, int color) {
        List<String> ids = NeuItemRepository.INSTANCE.findInternalNamesByDisplayName(name);
        for (String id : ids) {
            boolean sameColor = NeuItemRepository.INSTANCE.find(id)
                    .map(item -> PetText.lastColor(Component.literal(item.displayName())) == color)
                    .orElse(false);
            if (sameColor) {
                return id;
            }
        }
        return ids.isEmpty() ? name.toUpperCase(Locale.ROOT).replace(' ', '_') : ids.getFirst();
    }

    // ---------- 数据 ----------

    private static boolean matches(Pet pet, String name, int color) {
        return pet.name().equals(name) && (color < 0 || pet.color() < 0 || pet.color() == color);
    }

    /** @param level 未知时为 -1；缓存的等级可能落后，所以等级只用来排序，不用来排除 */
    private @Nullable Pet find(String name, int color, int level) {
        List<Pet> candidates = pets.values().stream().filter(pet -> matches(pet, name, color)).toList();
        if (clickedKey != null && System.currentTimeMillis() - clickedMillis < CLICK_VALID_MILLIS) {
            for (Pet pet : candidates) {
                if (pet.key().equals(clickedKey)) {
                    return pet;
                }
            }
        }
        return candidates.stream()
                .max(Comparator.<Pet, Boolean>comparing(pet -> pet.level() == level)
                        .thenComparingDouble(Pet::exp))
                .orElse(null);
    }

    private void put(@Nullable Pet pet) {
        if (pet == null) {
            return;
        }
        Pet previous = pets.put(pet.key(), pet);
        if (previous == null || !ItemStack.matches(previous.stack(), pet.stack())) {
            dirty = true;
        }
    }

    private void setCurrent(@Nullable String key) {
        if (key == null ? currentKey != null : !key.equals(currentKey)) {
            currentKey = key;
            dirty = true;
        }
    }

    // ---------- 存储 ----------

    @Override
    public void flushBeforeProfileChange() {
        saveIfDirty();
    }

    @Override
    public void reloadForProfile(boolean migrateUnknownData) {
        Map<String, Pet> previous = migrateUnknownData ? new LinkedHashMap<>(pets) : Map.of();
        String previousKey = currentKey;
        pets.clear();
        currentKey = null;
        loaded = false;
        dirty = false;
        ensureLoaded();
        if (loaded && pets.isEmpty() && !previous.isEmpty()) {
            pets.putAll(previous);
            currentKey = previousKey;
            dirty = true;
            saveIfDirty();
        }
    }

    private void ensureLoaded() {
        // 解码物品需要世界的注册表
        if (loaded || ToolList.mc.level == null) {
            return;
        }
        loaded = true;
        Path file = PlayerProfileStore.currentFile(CACHE_FOLDER);
        if (!Files.exists(file)) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement element : root.getAsJsonArray("pets")) {
                Pet pet = Pet.of(EquipmentCache.decodeStack(element.getAsString()));
                if (pet != null) {
                    pets.put(pet.key(), pet);
                }
            }
            if (root.has("current")) {
                currentKey = root.get("current").getAsString();
            }
        } catch (Exception exception) {
            LOGGER.warn("读取宠物缓存失败: {}", file, exception);
        }
    }

    private void saveIfDirty() {
        if (!dirty || !loaded) {
            return;
        }
        dirty = false;
        Path file = PlayerProfileStore.currentFile(CACHE_FOLDER);
        try {
            JsonArray array = new JsonArray();
            pets.values().forEach(pet -> array.add(pet.encoded()));
            JsonObject root = new JsonObject();
            if (currentKey != null) {
                root.addProperty("current", currentKey);
            }
            root.add("pets", array);
            Files.createDirectories(file.getParent());
            Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            LOGGER.warn("保存宠物缓存失败: {}", file, exception);
        }
    }
}
