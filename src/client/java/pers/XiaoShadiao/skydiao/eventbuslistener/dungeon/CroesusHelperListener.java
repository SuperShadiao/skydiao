package pers.XiaoShadiao.skydiao.eventbuslistener.dungeon;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.itemprice.AttributeShardRegistry;
import pers.XiaoShadiao.skydiao.utils.itemprice.PriceDataManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Croesus 宝箱助手。
 *
 * <p>打开 Croesus 场次列表时，用半透明颜色标出每个场次是否已经开过箱子；
 * 点进某个场次后，解析每个宝箱 lore 里的 Contents 估价并减去开箱成本，
 * 把利润最高的宝箱标绿（地牢次优宝箱超过 2 把钥匙价值时标黄，和 Skyblocker 一致）。
 */
public class CroesusHelperListener extends AbstractListener {

    private static final Pattern CROESUS_TITLE = Pattern.compile("(?:\\(\\d+/\\d+\\) )?Croesus");
    private static final Pattern RUN_TITLE = Pattern.compile("(?:(?:Master )?Catacombs - Flo.*)|(?:Kuudra - .*)");
    private static final Pattern DUNGEON_CHEST_NAME = Pattern.compile("^(?:Wood|Gold|Diamond|Emerald|Obsidian|Bedrock)$");
    private static final Pattern KUUDRA_CHEST_NAME = Pattern.compile("^(?:Free|Paid) Chest$");

    private static final Pattern OPENED_LORE = Pattern.compile("Opened [cC]hest:.*");
    private static final Pattern KUUDRA_TIER_LORE = Pattern.compile("(?:Basic|Hot|Burning|Fiery|Infernal) Tier");
    private static final Pattern KUUDRA_TEETH = Pattern.compile("Kuudra Teeth(?: x(?<amount>\\d+))?");
    private static final Pattern HEAVY_PEARL = Pattern.compile("Heavy Pearl(?: x(?<amount>\\d+))?");
    private static final Pattern ENCHANTED_BOOK =
            Pattern.compile("Enchanted Book \\((.+) (VIII|VII|VI|IX|IV|III|II|X|V|I)\\)");
    private static final Pattern SPIRIT_PET = Pattern.compile("\\[Lvl \\d+] Spirit");

    /**
     * 已开箱：深青；未开箱：深紫；用了 Kismet Feather 刷新：绿色；用了 Dungeon Key（没有剩余箱子）：红色；
     * 最高利润：绿色；次优利润：黄色。
     * 画在物品下方作为槽位背景；事件可能对同一槽位触发两次，用不透明颜色避免叠加变深。
     */
    private static final int OPENED_COLOR = 0xFF00AAAA;
    private static final int UNOPENED_COLOR = 0xFFAA00AA;
    private static final int KISMET_COLOR = 0xFF55FF55;
    private static final int KEY_USED_COLOR = 0xFFFF5555;
    private static final int BEST_COLOR = 0xFF00FF00;
    private static final int SECOND_COLOR = 0xFFFFFF00;

    /** 槽位相对坐标（Slot.x / Slot.y），在槽位物品绘制前作为背景填充。 */
    private record Highlight(int x, int y, int color) {
    }

    /** 当前界面要绘制的高亮；每 tick 重算一次。 */
    private List<Highlight> highlights = List.of();
    private ContainerScreen activeScreen;

    @Override
    public String getListenerName() {
        return "CroesusHelper";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::afterInit);
        CustomFabricEvents.ON_RENDER_ITEM.register(this::onRenderItem);
        ItemTooltipCallback.EVENT.register(this::onTooltip);
    }

    private void afterInit(Minecraft mc, Screen screen, int scaledWidth, int scaledHeight) {
        if (!(screen instanceof ContainerScreen container)) return;
        if (!ConfigManager.dungeonCroesusHelper.getValue() || !ToolList.isInSkyblock()) return;

        String title = ToolList.getInstance().deleteColorCode(container.getTitle().getString()).trim();
        if (CROESUS_TITLE.matcher(title).matches()) {
            activeScreen = container;
            highlights = List.of();
            ScreenEvents.afterTick(screen).register(ignored -> highlights = computeCroesus(container));
            ScreenEvents.remove(screen).register(ignored -> {
                highlights = List.of();
                activeScreen = null;
            });
        } else if (RUN_TITLE.matcher(title).matches()) {
            activeScreen = container;
            boolean kuudra = title.startsWith("Kuudra");
            highlights = List.of();
            ScreenEvents.afterTick(screen).register(ignored -> highlights = computeRun(container, kuudra));
            ScreenEvents.remove(screen).register(ignored -> {
                highlights = List.of();
                activeScreen = null;
            });
        }
    }

    /** Croesus 场次列表：按 lore 判断每个运行槽位已开 / 未开。 */
    private static List<Highlight> computeCroesus(ContainerScreen container) {
        List<Highlight> result = new ArrayList<>();
        int containerSlots = container.getMenu().getRowCount() * 9;
        for (Slot slot : container.getMenu().slots) {
            if (slot.index >= containerSlots || !isCroesusRunSlot(slot.index)) continue;

            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;

            List<Component> lore = DungeonChestProfitListener.loreLines(stack);
            int color = openStateColor(lore);
            if (color != 0) result.add(new Highlight(slot.x, slot.y, color));
        }
        return result;
    }

    private static boolean isCroesusRunSlot(int index) {
        return (index >= 10 && index <= 16) || (index >= 19 && index <= 25)
                || (index >= 28 && index <= 34) || (index >= 37 && index <= 43);
    }

    private static int openStateColor(List<Component> lore) {
        boolean opened = false;
        boolean unopened = false;
        boolean kuudraTier = false;
        boolean kismetUsed = false;
        boolean keyUsed = false;

        for (Component component : lore) {
            String line = DungeonChestProfitListener.strip(component);
            // "No more chests to open!" 表示已经用 Dungeon Key 开了第二个箱子，没有剩余箱子
            if (line.contains("No more chests to open!")) keyUsed = true;
            if (OPENED_LORE.matcher(line).find()) opened = true;
            if (line.contains("No chests opened yet!")) unopened = true;
            if (KUUDRA_TIER_LORE.matcher(line).find()) kuudraTier = true;
            // 用过的 Kismet Feather 在 lore 里是删除线样式, 和可用的 Kismet 区分
            if (!kismetUsed && hasStrikethrough(component, "Kismet Feather")) kismetUsed = true;
        }

        if (keyUsed) return KEY_USED_COLOR;
        if (kismetUsed) return KISMET_COLOR;
        if (opened) return OPENED_COLOR;
        if (unopened) return UNOPENED_COLOR;
        // Kuudra 的 lore 没有 "No chests opened yet!"，用梯队行判断未开
        return kuudraTier ? UNOPENED_COLOR : 0;
    }

    /** 判断一段 lore 里是否有删除线样式的指定文本（Hypixel 用 §m 标记已经用过的物品）。 */
    private static boolean hasStrikethrough(Component component, String text) {
        return component.visit((style, content) ->
                        content.contains(text) && style.isStrikethrough()
                                ? Optional.of(Boolean.TRUE) : Optional.empty(),
                Style.EMPTY).isPresent();
    }

    /** 场次宝箱预览：计算每个宝箱的利润并选出最高 / 次高。 */
    private static List<Highlight> computeRun(ContainerScreen container, boolean kuudra) {
        int containerSlots = container.getMenu().getRowCount() * 9;
        Slot bestSlot = null;
        double bestValue = 0;
        Slot secondSlot = null;
        double secondValue = 0;

        for (Slot slot : container.getMenu().slots) {
            if (slot.index >= containerSlots) continue;

            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;

            String name = stack.getHoverName().getString().trim();
            boolean match = kuudra ? KUUDRA_CHEST_NAME.matcher(name).matches()
                    : DUNGEON_CHEST_NAME.matcher(name).matches();
            if (!match) continue;

            double value = chestValue(stack);
            if (value <= 0) continue;

            if (value > bestValue) {
                if (!kuudra) {
                    secondSlot = bestSlot;
                    secondValue = bestValue;
                }
                bestSlot = slot;
                bestValue = value;
            } else if (!kuudra && value > secondValue) {
                secondSlot = slot;
                secondValue = value;
            }
        }

        List<Highlight> result = new ArrayList<>(2);
        if (bestSlot != null) result.add(new Highlight(bestSlot.x, bestSlot.y, BEST_COLOR));
        if (!kuudra && secondSlot != null) {
            Double keyPrice = PriceDataManager.getPrice("DUNGEON_CHEST_KEY", false, false);
            double threshold = (keyPrice == null ? 0 : keyPrice) * 2;
            if (secondValue > threshold) result.add(new Highlight(secondSlot.x, secondSlot.y, SECOND_COLOR));
        }
        return result;
    }

    /** 宝箱 lore 里的 Contents 物品总价减去开箱成本。 */
    private static double chestValue(ItemStack chest) {
        double value = 0;
        double cost = 0;
        boolean inContents = false;

        for (Component lineComponent : DungeonChestProfitListener.loreLines(chest)) {
            String line = DungeonChestProfitListener.strip(lineComponent);
            if (line.contains("Contents")) {
                inContents = true;
                continue;
            }
            if (line.isEmpty()) {
                inContents = false;
                continue;
            }

            if (!inContents) {
                if (line.endsWith("Coins")) {
                    cost = coinCost(line);
                } else if (line.endsWith("Kuudra Key")) {
                    DungeonChestProfitListener.KuudraCost keyCost =
                            DungeonChestProfitListener.kuudraKeyCost(line.trim());
                    if (keyCost != null) cost = keyCost.value();
                }
                continue;
            }

            value += itemValue(lineComponent, line);
        }
        return value - cost;
    }

    private static double coinCost(String line) {
        String digits = line.replace(",", "").replaceAll("[^\\d.]", "");
        if (digits.isEmpty()) return 0;
        try {
            return Double.parseDouble(digits);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static double itemValue(Component lineComponent, String line) {
        if (line.contains("Essence")) {
            Matcher matcher = DungeonChestProfitListener.ESSENCE.matcher(line);
            if (matcher.matches()) {
                int amount = DungeonChestProfitListener.amount(matcher);
                String id = "ESSENCE_" + matcher.group("type").toUpperCase(Locale.ENGLISH);
                return price(id) * amount;
            }
        }

        if (line.contains("Shard") && !line.contains("Reroll")) {
            Matcher matcher = DungeonChestProfitListener.SHARD.matcher(line);
            if (matcher.matches()) {
                int amount = DungeonChestProfitListener.amount(matcher);
                String name = matcher.group(1).trim();
                String id = PriceDataManager.getShardBazaarIdByDisplayName(name);
                if (id == null || id.isEmpty()) id = AttributeShardRegistry.getBazaarNameByDisplayName(name);
                return (id == null || id.isEmpty()) ? 0 : price(id) * amount;
            }
        }

        if (line.contains("Kuudra Teeth")) {
            Matcher matcher = KUUDRA_TEETH.matcher(line);
            if (matcher.matches()) return price("KUUDRA_TEETH") * DungeonChestProfitListener.amount(matcher);
        }

        if (line.contains("Heavy Pearl")) {
            Matcher matcher = HEAVY_PEARL.matcher(line);
            if (matcher.matches()) return price("HEAVY_PEARL") * DungeonChestProfitListener.amount(matcher);
        }

        if (SPIRIT_PET.matcher(line).matches()) {
            // 深紫色是 Epic Spirit, 其余按 Legendary 处理, 和 Skyblocker 一致
            TextColor color = lineComponent.getStyle().getColor();
            return price(TextColor.DARK_PURPLE.equals(color) ? "LVL_1_EPIC_SPIRIT" : "LVL_1_LEGENDARY_SPIRIT");
        }

        // 星星不影响实际售价，直接从名字里去掉
        String name = line.replace("✪", "").trim();
        String apiId = DUNGEON_DROPS_NAME_TO_API_ID.get(name);
        if (apiId == null) apiId = KUUDRA_DROPS_NAME_TO_API_ID.get(name);
        if (apiId == null) apiId = enchantedBookId(name);
        if (apiId == null || DungeonChestProfitListener.WORTHLESS_ITEMS.contains(apiId)) return 0;
        return price(apiId);
    }

    private static double price(String apiId) {
        Double price = PriceDataManager.getPrice(apiId, false, false);
        return price == null ? 0 : price;
    }

    /** 附魔书只显示 "Enchanted Book (Ultimate Wise I)" 这种形式，需要还原成 Bazaar / Lowest BIN 的 id。 */
    private static String enchantedBookId(String name) {
        Matcher matcher = ENCHANTED_BOOK.matcher(name);
        if (!matcher.matches()) return null;

        String bookName = matcher.group(1);
        int level = romanToInt(matcher.group(2));
        if (level <= 0) return null;

        String vitality = VITALITY_BOOK_IDS.get(bookName);
        if (vitality != null) return "ENCHANTMENT_" + vitality + "_" + level;

        String base = "ENCHANTMENT_" + bookName.replace(" ", "_").toUpperCase(Locale.ENGLISH) + "_" + level;
        if (PriceDataManager.getPrice(base, false, false) != null) return base;
        // "Bank I" 之类的展示名省略了 Ultimate 前缀
        return "ENCHANTMENT_ULTIMATE_" + bookName.replace(" ", "_").toUpperCase(Locale.ENGLISH) + "_" + level;
    }

    private static int romanToInt(String roman) {
        return switch (roman) {
            case "I" -> 1;
            case "II" -> 2;
            case "III" -> 3;
            case "IV" -> 4;
            case "V" -> 5;
            case "VI" -> 6;
            case "VII" -> 7;
            case "VIII" -> 8;
            case "IX" -> 9;
            case "X" -> 10;
            default -> 0;
        };
    }

    /** 在槽位物品绘制前填充背景；extractSlot 阶段坐标已经平移到容器左上角。 */
    private void onRenderItem(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        if (activeScreen == null || mc.gui.screen() != activeScreen) return;

        List<Highlight> current = highlights;
        if (current.isEmpty()) return;

        for (Highlight highlight : current) {
            if (highlight.x() == x && highlight.y() == y) {
                graphics.fill(x, y, x + 16, y + 16, highlight.color());
                return;
            }
        }
    }

    /** 场次宝箱预览里，把当前悬停箱子的利润附加到物品 tooltip 上。 */
    private void onTooltip(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
        if (!ConfigManager.dungeonCroesusHelper.getValue() || !ToolList.isInSkyblock()) return;
        if (stack.isEmpty()) return;

        Screen screen = mc.gui.screen();
        if (!(screen instanceof ContainerScreen container)) return;

        String title = ToolList.getInstance().deleteColorCode(container.getTitle().getString()).trim();
        if (!RUN_TITLE.matcher(title).matches()) return;

        boolean kuudra = title.startsWith("Kuudra");
        String name = stack.getHoverName().getString().trim();
        boolean match = kuudra ? KUUDRA_CHEST_NAME.matcher(name).matches()
                : DUNGEON_CHEST_NAME.matcher(name).matches();
        if (!match) return;

        long value = Math.round(chestValue(stack));
        ChatFormatting color = value > 0 ? ChatFormatting.GREEN : value < 0 ? ChatFormatting.RED : ChatFormatting.GRAY;
        MutableComponent line = Component.literal("Chest Value: ").withStyle(ChatFormatting.GOLD);
        lines.add(line.append(Component.literal(DungeonChestProfitListener.NUMBER.format(value) + " Coins")
                .withStyle(color)));
    }

    private static final Map<String, String> VITALITY_BOOK_IDS = Map.of(
            "Strong Vitality", "STRONG_MANA",
            "Vivacious Vitality", "FEROCIOUS_MANA",
            "Hardened Vitality", "HARDENED_MANA",
            "Vampiric Vitality", "MANA_VAMPIRE");

    private static final Map<String, String> DUNGEON_DROPS_NAME_TO_API_ID = Map.ofEntries(
            Map.entry("Enchanted Book (Ultimate Jerry I)", "ENCHANTMENT_ULTIMATE_JERRY_1"),
            Map.entry("Enchanted Book (Ultimate Jerry II)", "ENCHANTMENT_ULTIMATE_JERRY_2"),
            Map.entry("Enchanted Book (Ultimate Jerry III)", "ENCHANTMENT_ULTIMATE_JERRY_3"),
            Map.entry("Enchanted Book (Bank I)", "ENCHANTMENT_ULTIMATE_BANK_1"),
            Map.entry("Enchanted Book (Bank II)", "ENCHANTMENT_ULTIMATE_BANK_2"),
            Map.entry("Enchanted Book (Bank III)", "ENCHANTMENT_ULTIMATE_BANK_3"),
            Map.entry("Enchanted Book (Combo I)", "ENCHANTMENT_ULTIMATE_COMBO_1"),
            Map.entry("Enchanted Book (Combo II)", "ENCHANTMENT_ULTIMATE_COMBO_2"),
            Map.entry("Enchanted Book (No Pain No Gain I)", "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_1"),
            Map.entry("Enchanted Book (No Pain No Gain II)", "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_2"),
            Map.entry("Enchanted Book (Ultimate Wise I)", "ENCHANTMENT_ULTIMATE_WISE_1"),
            Map.entry("Enchanted Book (Ultimate Wise II)", "ENCHANTMENT_ULTIMATE_WISE_2"),
            Map.entry("Enchanted Book (Wisdom I)", "ENCHANTMENT_ULTIMATE_WISDOM_1"),
            Map.entry("Enchanted Book (Wisdom II)", "ENCHANTMENT_ULTIMATE_WISDOM_2"),
            Map.entry("Enchanted Book (Last Stand I)", "ENCHANTMENT_ULTIMATE_LAST_STAND_1"),
            Map.entry("Enchanted Book (Last Stand II)", "ENCHANTMENT_ULTIMATE_LAST_STAND_2"),
            Map.entry("Enchanted Book (Rend I)", "ENCHANTMENT_ULTIMATE_REND_1"),
            Map.entry("Enchanted Book (Rend II)", "ENCHANTMENT_ULTIMATE_REND_2"),
            Map.entry("Enchanted Book (Legion I)", "ENCHANTMENT_ULTIMATE_LEGION_1"),
            Map.entry("Enchanted Book (Swarm I)", "ENCHANTMENT_ULTIMATE_SWARM_1"),
            Map.entry("Enchanted Book (One For All I)", "ENCHANTMENT_ULTIMATE_ONE_FOR_ALL_1"),
            Map.entry("Enchanted Book (Soul Eater I)", "ENCHANTMENT_ULTIMATE_SOUL_EATER_1"),
            Map.entry("Enchanted Book (Infinite Quiver VI)", "ENCHANTMENT_INFINITE_QUIVER_6"),
            Map.entry("Enchanted Book (Infinite Quiver VII)", "ENCHANTMENT_INFINITE_QUIVER_7"),
            Map.entry("Enchanted Book (Feather Falling VI)", "ENCHANTMENT_FEATHER_FALLING_6"),
            Map.entry("Enchanted Book (Feather Falling VII)", "ENCHANTMENT_FEATHER_FALLING_7"),
            Map.entry("Enchanted Book (Rejuvenate I)", "ENCHANTMENT_REJUVENATE_1"),
            Map.entry("Enchanted Book (Rejuvenate II)", "ENCHANTMENT_REJUVENATE_2"),
            Map.entry("Enchanted Book (Rejuvenate III)", "ENCHANTMENT_REJUVENATE_3"),
            Map.entry("Enchanted Book (Overload I)", "ENCHANTMENT_OVERLOAD_1"),
            Map.entry("Enchanted Book (Lethality VI)", "ENCHANTMENT_LETHALITY_6"),
            Map.entry("Enchanted Book (Thunderlord VII)", "ENCHANTMENT_THUNDERLORD_7"),

            Map.entry("Hot Potato Book", "HOT_POTATO_BOOK"),
            Map.entry("Fuming Potato Book", "FUMING_POTATO_BOOK"),
            Map.entry("Recombobulator 3000", "RECOMBOBULATOR_3000"),

            Map.entry("Necromancer's Brooch", "NECROMANCER_BROOCH"),

            Map.entry("Bonzo's Staff", "BONZO_STAFF"),
            Map.entry("Master Skull - Tier 1", "MASTER_SKULL_TIER_1"),
            Map.entry("Bonzo's Mask", "BONZO_MASK"),
            Map.entry("Balloon Snake", "BALLOON_SNAKE"),
            Map.entry("Red Nose", "RED_NOSE"),

            Map.entry("Red Scarf", "RED_SCARF"),
            Map.entry("Adaptive Blade", "STONE_BLADE"),
            Map.entry("Master Skull - Tier 2", "MASTER_SKULL_TIER_2"),
            Map.entry("Adaptive Belt", "ADAPTIVE_BELT"),
            Map.entry("Scarf's Studies", "SCARF_STUDIES"),

            Map.entry("First Master Star", "FIRST_MASTER_STAR"),
            Map.entry("Adaptive Helmet", "ADAPTIVE_HELMET"),
            Map.entry("Adaptive Chestplate", "ADAPTIVE_CHESTPLATE"),
            Map.entry("Adaptive Leggings", "ADAPTIVE_LEGGINGS"),
            Map.entry("Adaptive Boots", "ADAPTIVE_BOOTS"),
            Map.entry("Master Skull - Tier 3", "MASTER_SKULL_TIER_3"),
            Map.entry("Suspicious Vial", "SUSPICIOUS_VIAL"),

            Map.entry("Spirit Sword", "SPIRIT_SWORD"),
            Map.entry("Spirit Shortbow", "ITEM_SPIRIT_BOW"),
            Map.entry("Spirit Boots", "THORNS_BOOTS"),
            Map.entry("Spirit Legendary", "LVL_1_LEGENDARY_SPIRIT"),
            Map.entry("Spirit Epic", "LVL_1_EPIC_SPIRIT"),
            Map.entry("Spirit Mask", "SPIRIT_MASK"),
            Map.entry("Second Master Star", "SECOND_MASTER_STAR"),
            Map.entry("Spirit Wing", "SPIRIT_WING"),
            Map.entry("Spirit Bone", "SPIRIT_BONE"),
            Map.entry("Spirit Stone", "SPIRIT_DECOY"),

            Map.entry("Shadow Fury", "SHADOW_FURY"),
            Map.entry("Last Breath", "LAST_BREATH"),
            Map.entry("Third Master Star", "THIRD_MASTER_STAR"),
            Map.entry("Warped Stone", "AOTE_STONE"),
            Map.entry("Livid Dagger", "LIVID_DAGGER"),
            Map.entry("Shadow Assassin Helmet", "SHADOW_ASSASSIN_HELMET"),
            Map.entry("Shadow Assassin Chestplate", "SHADOW_ASSASSIN_CHESTPLATE"),
            Map.entry("Shadow Assassin Leggings", "SHADOW_ASSASSIN_LEGGINGS"),
            Map.entry("Shadow Assassin Boots", "SHADOW_ASSASSIN_BOOTS"),
            Map.entry("Shadow Assassin Cloak", "SHADOW_ASSASSIN_CLOAK"),
            Map.entry("Master Skull - Tier 4", "MASTER_SKULL_TIER_4"),
            Map.entry("Dark Orb", "DARK_ORB"),

            Map.entry("Precursor Eye", "PRECURSOR_EYE"),
            Map.entry("Giant's Sword", "GIANTS_SWORD"),
            Map.entry("Necromancer Lord Helmet", "NECROMANCER_LORD_HELMET"),
            Map.entry("Necromancer Lord Chestplate", "NECROMANCER_LORD_CHESTPLATE"),
            Map.entry("Necromancer Lord Leggings", "NECROMANCER_LORD_LEGGINGS"),
            Map.entry("Necromancer Lord Boots", "NECROMANCER_LORD_BOOTS"),
            Map.entry("Fourth Master Star", "FOURTH_MASTER_STAR"),
            Map.entry("Summoning Ring", "SUMMONING_RING"),
            Map.entry("Fel Skull", "FEL_SKULL"),
            Map.entry("Necromancer Sword", "NECROMANCER_SWORD"),
            Map.entry("Soulweaver Gloves", "SOULWEAVER_GLOVES"),
            Map.entry("Sadan's Brooch", "SADAN_BROOCH"),
            Map.entry("Giant Tooth", "GIANT_TOOTH"),

            Map.entry("Precursor Gear", "PRECURSOR_GEAR"),
            Map.entry("Necron Dye", "DYE_NECRON"),
            Map.entry("Storm the Fish", "STORM_THE_FISH"),
            Map.entry("Maxor the Fish", "MAXOR_THE_FISH"),
            Map.entry("Goldor the Fish", "GOLDOR_THE_FISH"),
            Map.entry("Dark Claymore", "DARK_CLAYMORE"),
            Map.entry("Necron's Handle", "NECRON_HANDLE"),
            Map.entry("Master Skull - Tier 5", "MASTER_SKULL_TIER_5"),
            Map.entry("Shadow Warp", "SHADOW_WARP_SCROLL"),
            Map.entry("Wither Shield", "WITHER_SHIELD_SCROLL"),
            Map.entry("Implosion", "IMPLOSION_SCROLL"),
            Map.entry("Fifth Master Star", "FIFTH_MASTER_STAR"),
            Map.entry("Auto Recombobulator", "AUTO_RECOMBOBULATOR"),
            Map.entry("Wither Helmet", "WITHER_HELMET"),
            Map.entry("Wither Chestplate", "WITHER_CHESTPLATE"),
            Map.entry("Wither Leggings", "WITHER_LEGGINGS"),
            Map.entry("Wither Boots", "WITHER_BOOTS"),
            Map.entry("Wither Catalyst", "WITHER_CATALYST"),
            Map.entry("Wither Cloak Sword", "WITHER_CLOAK"),
            Map.entry("Wither Blood", "WITHER_BLOOD"),

            Map.entry("Shiny Wither Helmet", "SHINY_WITHER_HELMET"),
            Map.entry("Shiny Wither Chestplate", "SHINY_WITHER_CHESTPLATE"),
            Map.entry("Shiny Wither Leggings", "SHINY_WITHER_LEGGINGS"),
            Map.entry("Shiny Wither Boots", "SHINY_WITHER_BOOTS"),
            Map.entry("Shiny Necron's Handle", "SHINY_NECRON_HANDLE"),

            Map.entry("Dungeon Disc", "DUNGEON_DISC_1"),
            Map.entry("Clown Disc", "DUNGEON_DISC_2"),
            Map.entry("Watcher Disc", "DUNGEON_DISC_3"),
            Map.entry("Old Disc", "DUNGEON_DISC_4"),
            Map.entry("Necron Disc", "DUNGEON_DISC_5"),

            Map.entry("Scarf Shard", "SHARD_SCARF"),
            Map.entry("Thorn Shard", "SHARD_THORN"),
            Map.entry("Wither Shard", "SHARD_WITHER"),
            Map.entry("Apex Dragon Shard", "SHARD_APEX_DRAGON"),
            Map.entry("Power Dragon Shard", "SHARD_POWER_DRAGON"));

    private static final Map<String, String> KUUDRA_DROPS_NAME_TO_API_ID = Map.ofEntries(
            Map.entry("Crimson Helmet", "CRIMSON_HELMET"),
            Map.entry("Crimson Chestplate", "CRIMSON_CHESTPLATE"),
            Map.entry("Crimson Leggings", "CRIMSON_LEGGINGS"),
            Map.entry("Crimson Boots", "CRIMSON_BOOTS"),

            Map.entry("Aurora Helmet", "AURORA_HELMET"),
            Map.entry("Aurora Chestplate", "AURORA_CHESTPLATE"),
            Map.entry("Aurora Leggings", "AURORA_LEGGINGS"),
            Map.entry("Aurora Boots", "AURORA_BOOTS"),

            Map.entry("Terror Helmet", "TERROR_HELMET"),
            Map.entry("Terror Chestplate", "TERROR_CHESTPLATE"),
            Map.entry("Terror Leggings", "TERROR_LEGGINGS"),
            Map.entry("Terror Boots", "TERROR_BOOTS"),

            Map.entry("Hollow Helmet", "HOLLOW_HELMET"),
            Map.entry("Hollow Chestplate", "HOLLOW_CHESTPLATE"),
            Map.entry("Hollow Leggings", "HOLLOW_LEGGINGS"),
            Map.entry("Hollow Boots", "HOLLOW_BOOTS"),

            Map.entry("Fervor Helmet", "FERVOR_HELMET"),
            Map.entry("Fervor Chestplate", "FERVOR_CHESTPLATE"),
            Map.entry("Fervor Leggings", "FERVOR_LEGGINGS"),
            Map.entry("Fervor Boots", "FERVOR_BOOTS"),

            Map.entry("Molten Necklace", "MOLTEN_NECKLACE"),
            Map.entry("Molten Cloak", "MOLTEN_CLOAK"),
            Map.entry("Molten Belt", "MOLTEN_BELT"),
            Map.entry("Molten Bracelet", "MOLTEN_BRACELET"),

            Map.entry("Aurora Staff", "RUNIC_STAFF"),
            Map.entry("Hollow Wand", "HOLLOW_WAND"),
            Map.entry("Tormentor", "TORMENTOR"),
            Map.entry("Hellstorm Wand", "HELLSTORM_STAFF"),
            Map.entry("Enrager", "ENRAGER"),

            Map.entry("Enchanted Book (Fatal Tempo I)", "ENCHANTMENT_ULTIMATE_FATAL_TEMPO_1"),
            Map.entry("Enchanted Book (Inferno I)", "ENCHANTMENT_ULTIMATE_INFERNO_1"),
            Map.entry("Enchanted Book (Strong Vitality I)", "ENCHANTMENT_STRONG_MANA_1"),
            Map.entry("Enchanted Book (Strong Vitality II)", "ENCHANTMENT_STRONG_MANA_2"),
            Map.entry("Enchanted Book (Strong Vitality III)", "ENCHANTMENT_STRONG_MANA_3"),
            Map.entry("Enchanted Book (Strong Vitality IV)", "ENCHANTMENT_STRONG_MANA_4"),
            Map.entry("Enchanted Book (Strong Vitality V)", "ENCHANTMENT_STRONG_MANA_5"),
            Map.entry("Enchanted Book (Vivacious Vitality I)", "ENCHANTMENT_FEROCIOUS_MANA_1"),
            Map.entry("Enchanted Book (Vivacious Vitality II)", "ENCHANTMENT_FEROCIOUS_MANA_2"),
            Map.entry("Enchanted Book (Vivacious Vitality III)", "ENCHANTMENT_FEROCIOUS_MANA_3"),
            Map.entry("Enchanted Book (Vivacious Vitality IV)", "ENCHANTMENT_FEROCIOUS_MANA_4"),
            Map.entry("Enchanted Book (Vivacious Vitality V)", "ENCHANTMENT_FEROCIOUS_MANA_5"),
            Map.entry("Enchanted Book (Hardened Vitality I)", "ENCHANTMENT_HARDENED_MANA_1"),
            Map.entry("Enchanted Book (Hardened Vitality II)", "ENCHANTMENT_HARDENED_MANA_2"),
            Map.entry("Enchanted Book (Hardened Vitality III)", "ENCHANTMENT_HARDENED_MANA_3"),
            Map.entry("Enchanted Book (Hardened Vitality IV)", "ENCHANTMENT_HARDENED_MANA_4"),
            Map.entry("Enchanted Book (Hardened Vitality V)", "ENCHANTMENT_HARDENED_MANA_5"),
            Map.entry("Enchanted Book (Vampiric Vitality I)", "ENCHANTMENT_MANA_VAMPIRE_1"),
            Map.entry("Enchanted Book (Vampiric Vitality II)", "ENCHANTMENT_MANA_VAMPIRE_2"),
            Map.entry("Enchanted Book (Vampiric Vitality III)", "ENCHANTMENT_MANA_VAMPIRE_3"),
            Map.entry("Enchanted Book (Vampiric Vitality IV)", "ENCHANTMENT_MANA_VAMPIRE_4"),
            Map.entry("Enchanted Book (Vampiric Vitality V)", "ENCHANTMENT_MANA_VAMPIRE_5"),

            Map.entry("Dusty Travel Scroll to the Kuudra Skull", "NETHER_FORTRESS_BOSS_TRAVEL_SCROLL"),
            Map.entry("Mandraa", "MANDRAA"),
            Map.entry("Kuudra Mandible", "KUUDRA_MANDIBLE"),
            Map.entry("Kuudra Tentacle", "KUUDRA_TENTACLE"),
            Map.entry("Burning Kuudra Core", "BURNING_KUUDRA_CORE"),
            Map.entry("Wheel of Fate", "WHEEL_OF_FATE"),
            Map.entry("Ananke Feather", "ANANKE_FEATHER"),
            Map.entry("Tentacle Dye", "TENTACLE_DYE"));
}
