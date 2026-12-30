package pers.XiaoShadiao.skydiao.utils.enchant;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hypixel SkyBlock 附魔数据表：lore 名 -> nbt 名 / 等级阈值 / 可附魔物品类型，以及互斥附魔池。
 *
 * <p>数据来自 {@code assets/skydiao/enchantments.json}（参考 SBA 的数据表），首次使用时懒加载。
 * 只解析 tooltip 需要用到的最小字段。</p>
 */
public final class EnchantData {

    private static final Logger log = LogManager.getLogger();
    private static final String RESOURCE = "assets/skydiao/enchantments.json";

    private static volatile boolean loaded;

    private static final Map<String, Enchant> BY_LORE_NAME = new HashMap<>();
    private static final List<Enchant> ALL_ENCHANTS = new ArrayList<>();
    private static final List<List<String>> ENCHANT_POOLS = new ArrayList<>();

    private EnchantData() {
    }

    /**
     * 单个附魔的静态数据。
     */
    public static final class Enchant {
        private final String nbtName;
        private final String loreName;
        private final int goodLevel;
        private final int maxLevel;
        private final List<String> appliedTo;
        private final boolean ultimate;

        private Enchant(String nbtName, String loreName, int goodLevel, int maxLevel,
                        List<String> appliedTo, boolean ultimate) {
            this.nbtName = nbtName;
            this.loreName = loreName;
            this.goodLevel = goodLevel;
            this.maxLevel = maxLevel;
            this.appliedTo = appliedTo;
            this.ultimate = ultimate;
        }

        public String getNbtName() {
            return nbtName;
        }

        public String getLoreName() {
            return loreName;
        }

        public int getGoodLevel() {
            return goodLevel;
        }

        public int getMaxLevel() {
            return maxLevel;
        }

        public List<String> getAppliedTo() {
            return appliedTo;
        }

        public boolean isUltimate() {
            return ultimate;
        }
    }

    /**
     * 附魔等级档位，颜色在渲染时决定。
     */
    public enum Tier {
        PERFECT,
        GREAT,
        GOOD,
        POOR
    }

    public static Tier getTier(Enchant enchant, int level) {
        if (level >= enchant.maxLevel) return Tier.PERFECT;
        if (level > enchant.goodLevel) return Tier.GREAT;
        if (level == enchant.goodLevel) return Tier.GOOD;
        return Tier.POOR;
    }

    public static Enchant getByLoreName(String loreName) {
        ensureLoaded();
        return BY_LORE_NAME.get(loreName.toLowerCase(Locale.ENGLISH));
    }

    public static List<Enchant> getAllEnchants() {
        ensureLoaded();
        return ALL_ENCHANTS;
    }

    public static List<List<String>> getEnchantPools() {
        ensureLoaded();
        return ENCHANT_POOLS;
    }

    private static void ensureLoaded() {
        if (loaded) return;
        synchronized (EnchantData.class) {
            if (loaded) return;
            load();
            loaded = true;
        }
    }

    private static void load() {
        try (InputStream is = EnchantData.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (is == null) {
                log.warn("Enchantment data not found: {}", RESOURCE);
                return;
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
            readCategory(root, "NORMAL", false);
            readCategory(root, "ULTIMATE", true);
            readCategory(root, "STACKING", false);

            JsonElement pools = root.get("ENCHANT_POOLS");
            if (pools != null && pools.isJsonArray()) {
                for (JsonElement poolElement : pools.getAsJsonArray()) {
                    if (!poolElement.isJsonArray()) continue;
                    JsonArray poolArray = poolElement.getAsJsonArray();
                    List<String> pool = new ArrayList<>(poolArray.size());
                    for (JsonElement nbtName : poolArray) {
                        pool.add(nbtName.getAsString());
                    }
                    ENCHANT_POOLS.add(Collections.unmodifiableList(pool));
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load enchantment data", e);
        }
    }

    private static void readCategory(JsonObject root, String categoryName, boolean ultimate) {
        JsonElement category = root.get(categoryName);
        if (category == null || !category.isJsonObject()) return;

        for (Map.Entry<String, JsonElement> entry : category.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject json = entry.getValue().getAsJsonObject();

            String loreName = getString(json, "loreName", entry.getKey());
            String nbtName = getString(json, "nbtName", entry.getKey().replace(' ', '_'));
            int goodLevel = getInt(json, "goodLevel", 0);
            int maxLevel = getInt(json, "maxLevel", 0);

            List<String> appliedTo = new ArrayList<>();
            JsonElement applied = json.get("appliedTo");
            if (applied != null && applied.isJsonArray()) {
                for (JsonElement type : applied.getAsJsonArray()) {
                    appliedTo.add(type.getAsString().toUpperCase(Locale.ENGLISH));
                }
            }

            Enchant enchant = new Enchant(nbtName, loreName, goodLevel, maxLevel,
                    Collections.unmodifiableList(appliedTo), ultimate);
            BY_LORE_NAME.put(loreName.toLowerCase(Locale.ENGLISH), enchant);
            ALL_ENCHANTS.add(enchant);
        }
    }

    private static String getString(JsonObject json, String key, String fallback) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static int getInt(JsonObject json, String key, int fallback) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsInt();
    }

    /**
     * SkyBlock 物品类型，名称与数据表 {@code appliedTo} 中的取值保持一致。
     */
    public enum ItemType {
        AXE("AXE"),
        BOW("BOW"),
        DRILL("DRILL"),
        FISHING_ROD("FISHING ROD"),
        GAUNTLET("GAUNTLET"),
        HOE("HOE"),
        LONGSWORD("LONGSWORD"),
        SHEARS("SHEARS"),
        SHOVEL("SHOVEL"),
        SWORD("SWORD"),
        PICKAXE("PICKAXE"),
        WAND("WAND"),
        VACUUM("VACUUM"),
        FARMING_TOOL("FARMING TOOL"),
        CHISEL("CHISEL"),
        FISHING_NET("FISHING NET"),
        LASSO("LASSO"),
        WATERING_CAN("WATERING CAN"),

        HELMET("HELMET"),
        CHESTPLATE("CHESTPLATE"),
        LEGGINGS("LEGGINGS"),
        BOOTS("BOOTS"),
        BRACELET("BRACELET"),
        NECKLACE("NECKLACE"),
        CLOAK("CLOAK"),
        BELT("BELT"),
        GLOVES("GLOVES"),
        CARNIVAL_MASK("CARNIVAL MASK"),

        ACCESSORY("ACCESSORY"),
        COSMETIC("COSMETIC"),
        DEPLOYABLE("DEPLOYABLE"),
        DUNGEON_ITEM("DUNGEON ITEM"),
        HATCESSORY("HATCESSORY"),
        POWER_STONE("POWER STONE"),
        COMBAT_SHARD("COMBAT SHARD"),
        FOREST_SHARD("FOREST SHARD"),
        WATER_SHARD("WATER SHARD"),
        SACK("SACK"),
        ABILITY_SCROLL("ABILITY SCROLL"),
        ARROW_POISON("ARROW POISON"),
        ARROW("ARROW"),
        BAIT("BAIT"),
        BLOCK("BLOCK"),
        BOOSTER("BOOSTER"),
        CAPSULE("CAPSULE"),
        DWARVEN_METAL("DWARVEN METAL"),
        DYE("DYE"),
        GARDEN_CHIP("GARDEN CHIP"),
        GEMSTONE("GEMSTONE"),
        MUTATION("MUTATION"),
        ORE("ORE"),
        PET_ITEM("PET ITEM"),
        PORTAL("PORTAL"),
        REFORGE_STONE("REFORGE STONE"),
        ROD_PART("ROD PART"),
        SALT("SALT"),
        TRAP("TRAP"),
        TRAVEL_SCROLL("TRAVEL SCROLL"),
        TROPHY("TROPHY");

        private static final ItemType[] VALUES = values();

        private final String loreName;

        ItemType(String loreName) {
            this.loreName = loreName;
        }

        public String getLoreName() {
            return loreName;
        }

        /**
         * 与 SBA 一致：取 lore 里出现的最长前缀匹配（"DUNGEON CHESTPLATE" 之类只取类型部分）。
         */
        public static ItemType fromLoreType(String type) {
            if (type == null || type.isBlank()) return null;
            for (ItemType itemType : VALUES) {
                if (itemType.loreName.startsWith(type)) {
                    return itemType;
                }
            }
            return null;
        }
    }

    private static final Set<String> KNOWN_RARITIES = new HashSet<>(List.of(
            "COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE", "SUPREME",
            "SPECIAL", "VERY SPECIAL", "ULTIMATE"
    ));

    public static boolean isKnownRarity(String rarity) {
        return rarity != null && KNOWN_RARITIES.contains(rarity);
    }
}
