package pers.XiaoShadiao.skydiao.eventbuslistener.dungeon;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.itemprice.AttributeShardRegistry;
import pers.XiaoShadiao.skydiao.utils.itemprice.PriceDataManager;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 地牢奖励箱 / Kuudra 箱子的利润显示。
 *
 * <p>打开 Wood/Gold/Diamond/Emerald/Obsidian/Bedrock 奖励箱或 Free/Paid Chest 时，
 * 遍历箱内物品，用 Bazaar 卖价 / Lowest BIN 估算收入，减去开箱金币或钥匙成本，
 * 在界面右上角显示 {@code +12,345 Coins}。判定方式和 Skyblocker 的 ChestValue 一致。
 */
public class DungeonChestProfitListener extends AbstractListener {

    private static final Set<String> DUNGEON_CHESTS = Set.of(
            "Wood Chest", "Wood", "Gold Chest", "Gold", "Diamond Chest", "Diamond",
            "Emerald Chest", "Emerald", "Obsidian Chest", "Obsidian", "Bedrock Chest", "Bedrock");
    private static final Set<String> KUUDRA_CHESTS = Set.of(
            "Free Chest", "Free Chest Chest", "Paid Chest", "Paid Chest Chest");
    private static final Pattern COIN_COST = Pattern.compile("^([0-9,]+) Coins$");
    static final Pattern ESSENCE = Pattern.compile("(?<type>[A-Za-z]+) Essence(?: x(?<amount>\\d+))?");
    static final Pattern SHARD = Pattern.compile("([A-Za-z ]+) Shard(?: x(?<amount>\\d+))?");
    static final NumberFormat NUMBER = NumberFormat.getIntegerInstance(Locale.US);

    /** 永远没有市场价格、不应该算进利润的物品。 */
    static final Set<String> WORTHLESS_ITEMS = Set.of(
            "DUNGEON_DISC_1", "DUNGEON_DISC_2", "DUNGEON_DISC_3", "DUNGEON_DISC_4", "DUNGEON_DISC_5",
            "MAXOR_THE_FISH", "STORM_THE_FISH", "GOLDOR_THE_FISH",
            "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_1", "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_2",
            "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_3", "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_4",
            "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_5",
            "ENCHANTMENT_ULTIMATE_COMBO_1", "ENCHANTMENT_ULTIMATE_COMBO_2", "ENCHANTMENT_ULTIMATE_COMBO_3",
            "ENCHANTMENT_ULTIMATE_COMBO_4", "ENCHANTMENT_ULTIMATE_COMBO_5",
            "ENCHANTMENT_ULTIMATE_BANK_1", "ENCHANTMENT_ULTIMATE_BANK_2", "ENCHANTMENT_ULTIMATE_BANK_3",
            "ENCHANTMENT_ULTIMATE_BANK_4", "ENCHANTMENT_ULTIMATE_BANK_5",
            "ENCHANTMENT_ULTIMATE_JERRY_1", "ENCHANTMENT_ULTIMATE_JERRY_2", "ENCHANTMENT_ULTIMATE_JERRY_3",
            "ENCHANTMENT_ULTIMATE_JERRY_4", "ENCHANTMENT_ULTIMATE_JERRY_5",
            "ENCHANTMENT_FEATHER_FALLING_6", "ENCHANTMENT_FEATHER_FALLING_7",
            "ENCHANTMENT_FEATHER_FALLING_8", "ENCHANTMENT_FEATHER_FALLING_9",
            "ENCHANTMENT_FEATHER_FALLING_10",
            "ENCHANTMENT_INFINITE_QUIVER_6", "ENCHANTMENT_INFINITE_QUIVER_7",
            "ENCHANTMENT_INFINITE_QUIVER_8", "ENCHANTMENT_INFINITE_QUIVER_9",
            "ENCHANTMENT_INFINITE_QUIVER_10");

    private static final Map<String, String> KUUDRA_KEY_NAMES = Map.of(
            "Kuudra Key", "KUUDRA_TIER_KEY",
            "Hot Kuudra Key", "KUUDRA_HOT_TIER_KEY",
            "Burning Kuudra Key", "KUUDRA_BURNING_TIER_KEY",
            "Fiery Kuudra Key", "KUUDRA_FIERY_TIER_KEY",
            "Infernal Kuudra Key", "KUUDRA_INFERNAL_TIER_KEY");
    /** 钥匙的金币成本；没打开过阵营商店时用 Skyblocker 的默认值。 */
    private static final Map<String, Integer> KUUDRA_KEY_COIN_COST = Map.of(
            "KUUDRA_TIER_KEY", 200_000,
            "KUUDRA_HOT_TIER_KEY", 400_000,
            "KUUDRA_BURNING_TIER_KEY", 750_000,
            "KUUDRA_FIERY_TIER_KEY", 1_500_000,
            "KUUDRA_INFERNAL_TIER_KEY", 3_000_000);
    /** 钥匙需要的阵营材料数量；默认按 Mage 的 Enchanted Mycelium 计算。 */
    private static final Map<String, Integer> KUUDRA_KEY_INGREDIENT = Map.of(
            "KUUDRA_TIER_KEY", 2,
            "KUUDRA_HOT_TIER_KEY", 4,
            "KUUDRA_BURNING_TIER_KEY", 16,
            "KUUDRA_FIERY_TIER_KEY", 40,
            "KUUDRA_INFERNAL_TIER_KEY", 80);
    private static final String KUUDRA_INGREDIENT = "ENCHANTED_MYCELIUM";

    private enum ChestType {
        DUNGEON, KUUDRA
    }

    /** 当前屏幕要显示的利润文字；每 tick 重算一次。 */
    private Component profit;

    @Override
    public String getListenerName() {
        return "DungeonChestProfit";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::afterInit);
    }

    private void afterInit(Minecraft mc, Screen screen, int scaledWidth, int scaledHeight) {
        if (!(screen instanceof ContainerScreen container)) return;
        if (!ConfigManager.dungeonChestProfit.getValue() || !ToolList.isInSkyblock()) return;
        ChestType type = chestType(container.getTitle().getString().trim());
        if (type == null) return;

        profit = null;
        ScreenEvents.afterTick(screen).register(ignored -> profit = compute(container, type));
        ScreenEvents.afterExtract(screen).register((ignored, graphics, mouseX, mouseY, delta) ->
                draw(screen, graphics));
        ScreenEvents.remove(screen).register(ignored -> profit = null);
    }

    private static ChestType chestType(String title) {
        if (DUNGEON_CHESTS.contains(title)) return ChestType.DUNGEON;
        if (KUUDRA_CHESTS.contains(title)) return ChestType.KUUDRA;
        return null;
    }

    private Component compute(ContainerScreen container, ChestType type) {
        try {
            ChestMenu menu = container.getMenu();
            int rows = menu.getRowCount();
            if (rows * 9 <= 50) return null;
            List<Slot> slots = menu.slots.subList(0, rows * 9);
            // 内容包还没到：第 31 格是开箱按钮，第 50 格是重roll按钮
            if (slots.get(31).getItem().isEmpty() || slots.get(50).getItem().isEmpty()) return null;

            double total = 0;
            boolean incomplete = false;
            for (Slot slot : slots) {
                ItemStack stack = slot.getItem();
                if (stack.isEmpty()) continue;
                String name = stack.getHoverName().getString();
                String apiId = ToolList.getInstance().tryGetSkyblockItemApiId(stack);

                // 普通物品按 Bazaar 卖价 / Lowest BIN 计价
                if (!apiId.isEmpty() && !name.contains("Essence") && !name.contains("Shard")) {
                    if (WORTHLESS_ITEMS.contains(apiId)) continue;
                    Double price = PriceDataManager.getPrice(apiId, false, false);
                    if (price == null) incomplete = true;
                    else total += price * stack.getCount();
                    continue;
                }

                // Essence 的数量在名字里，物品本身可能不是 1 个
                if (name.contains("Essence")) {
                    Matcher matcher = ESSENCE.matcher(name);
                    if (matcher.matches()) {
                        int amount = amount(matcher);
                        String id = apiId.isEmpty()
                                ? "ESSENCE_" + matcher.group("type").toUpperCase(Locale.ENGLISH) : apiId;
                        Double price = PriceDataManager.getPrice(id, false, false);
                        if (price == null) incomplete = true;
                        else total += price * amount;
                        continue;
                    }
                }

                // Shard 用展示名反查 Bazaar id，排除 Kuudra 箱子里的 Reroll Shard
                if (name.contains("Shard") && !name.contains("Reroll")) {
                    Matcher matcher = SHARD.matcher(name);
                    if (matcher.matches()) {
                        int amount = amount(matcher);
                        String id = apiId;
                        if (id.isEmpty()) id = PriceDataManager.getShardBazaarIdByDisplayName(matcher.group(1));
                        if (id == null || id.isEmpty()) {
                            id = AttributeShardRegistry.getBazaarNameByDisplayName(matcher.group(1).trim());
                        }
                        Double price = (id == null || id.isEmpty()) ? null
                                : PriceDataManager.getPrice(id, false, false);
                        if (price == null) incomplete = true;
                        else total += price * amount;
                        continue;
                    }
                }

                // 开箱成本：地牢扣金币，Kuudra 扣钥匙
                if (name.contains("Open Reward Chest")) {
                    if (type == ChestType.DUNGEON) {
                        Matcher cost = matchCoinCost(stack);
                        if (cost != null) total -= Integer.parseInt(cost.group(1).replaceAll("\\D", ""));
                    } else {
                        KuudraCost cost = kuudraKeyCost(stack);
                        total -= cost.value();
                        incomplete |= !cost.complete();
                    }
                }
            }
            return profitComponent(total, incomplete);
        } catch (Exception e) {
            logger.warn("计算箱子利润失败", e);
            return null;
        }
    }

    static int amount(Matcher matcher) {
        String amount = matcher.group("amount");
        return amount == null || amount.isEmpty() ? 1 : Integer.parseInt(amount);
    }

    private static Matcher matchCoinCost(ItemStack stack) {
        for (Component line : loreLines(stack)) {
            Matcher matcher = COIN_COST.matcher(strip(line));
            if (matcher.matches()) return matcher;
        }
        return null;
    }

    record KuudraCost(double value, boolean complete) {
    }

    private KuudraCost kuudraKeyCost(ItemStack openButton) {
        for (Component line : loreLines(openButton)) {
            KuudraCost cost = kuudraKeyCost(strip(line));
            if (cost != null) return cost;
        }
        // 免费箱子没有钥匙
        return new KuudraCost(0, true);
    }

    /** 按 lore 里的完整钥匙名计算开一次 Kuudra 箱子的成本；不是钥匙名时返回 null。 */
    static KuudraCost kuudraKeyCost(String keyName) {
        String keyId = KUUDRA_KEY_NAMES.get(keyName);
        if (keyId == null) return null;

        double value = KUUDRA_KEY_COIN_COST.getOrDefault(keyId, 0);
        boolean complete = true;

        Double ingredientPrice = PriceDataManager.getPrice(KUUDRA_INGREDIENT, false, false);
        if (ingredientPrice == null) complete = false;
        else value += ingredientPrice * KUUDRA_KEY_INGREDIENT.getOrDefault(keyId, 0);

        Double netherStarPrice = PriceDataManager.getPrice("CORRUPTED_NETHER_STAR", false, false);
        if (netherStarPrice == null) complete = false;
        else value += netherStarPrice * 2;

        return new KuudraCost(value, complete);
    }

    static List<Component> loreLines(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        return lore == null ? List.of() : lore.lines();
    }

    static String strip(Component line) {
        return ToolList.getInstance().deleteColorCode(line.getString()).trim();
    }

    private static Component profitComponent(double profit, boolean incomplete) {
        long rounded = Math.round(profit);
        String text = (rounded > 0 ? " +" : " ") + NUMBER.format(rounded) + " Coins";
        int color;
        if (incomplete) color = 0xFFFFFF55;
        else if (rounded > 0) color = 0xFF55FF55;
        else if (rounded < 0) color = 0xFFFF5555;
        else color = 0xFFAAAAAA;
        return Component.literal(text).withColor(color);
    }

    /** 箱子界面左上角是 (width-176)/2，高度公式和原版 ContainerScreen 一致。 */
    private void draw(Screen screen, GuiGraphicsExtractor graphics) {
        Component text = profit;
        if (text == null) return;
        int rows = ((ContainerScreen) screen).getMenu().getRowCount();
        int imageHeight = 114 + rows * 18;
        int left = (screen.width - 176) / 2;
        int top = (screen.height - imageHeight) / 2;
        int x = left + 176 - 4 - mc.font.width(text);
        graphics.text(mc.font, text, x, top + 6, 0xFFFFFFFF);
    }
}
