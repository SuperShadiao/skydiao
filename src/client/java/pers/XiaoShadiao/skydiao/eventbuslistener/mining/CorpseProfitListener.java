package pers.XiaoShadiao.skydiao.eventbuslistener.mining;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.profit.IProfitTracker;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Glacite Mineshaft 尸体利润追踪。
 *
 * <p>解析聊天栏的 {@code LAPIS/UMBER/TUNGSTEN/VANGUARD CORPSE LOOT!} 消息，收集每行掉落，
 * 用 NEU 仓库把显示名反查成内部名后按 Bazaar/Lowest BIN 计价，最后减去开尸体消耗的钥匙。
 */
public class CorpseProfitListener extends AbstractMiningListener implements IProfitTracker {

    private static final Pattern START_PATTERN = Pattern.compile("^ {2}(LAPIS|UMBER|TUNGSTEN|VANGUARD) CORPSE LOOT! *$");
    private static final Pattern END_PATTERN = Pattern.compile("^\\s*▬{20,}\\s*$");
    private static final Pattern LOOT_PATTERN = Pattern.compile("^ {4}(.+?)(?: x([\\d,]+))?\\s*$");
    private static final Pattern HOTM_XP_PATTERN = Pattern.compile("^ {4}\\+[\\d,]+ HOTM Experience$");
    private static final Pattern RESOURCEFUL_PATTERN = Pattern.compile("LUCKY! Your Resourceful perk saved your key from being consumed!");

    private CorpseType pendingCorpse;
    private List<LootEntry> pendingLoot;
    private boolean pendingKeySaved;

    @Override
    public String getListenerName() {
        return "CorpseProfitListener";
    }

    @Override
    public String getTrackerName() {
        return "Corpse Profit";
    }

    @Override
    public void registerListeners() {
        ClientReceiveMessageEvents.ALLOW_GAME.register(this::onChat);
        if (!NeuItemRepository.INSTANCE.isLoaded()) {
            NeuItemRepository.INSTANCE.refreshAsync(false);
        }
    }

    private boolean onChat(Component text, boolean overlay) {
        if (overlay || !ConfigManager.corpseProfitTracker.getValue() || !isInMineshaft()) return true;

        String message = text.getString();

        // Resourceful 天赋可能保住钥匙，这条消息可能出现在尸体消息头之前
        if (RESOURCEFUL_PATTERN.matcher(message).matches()) {
            pendingKeySaved = true;
            return true;
        }

        if (pendingCorpse != null && END_PATTERN.matcher(message).matches()) {
            finishCorpse();
            return true;
        }

        Matcher startMatcher = START_PATTERN.matcher(message);
        if (startMatcher.matches()) {
            pendingCorpse = CorpseType.valueOf(startMatcher.group(1));
            pendingLoot = new ArrayList<>();
            return true;
        }

        if (pendingCorpse == null || pendingLoot == null) return true;
        if (HOTM_XP_PATTERN.matcher(message).matches()) return true;

        Matcher lootMatcher = LOOT_PATTERN.matcher(message);
        if (!lootMatcher.matches()) return true;

        String itemName = lootMatcher.group(1).trim();
        int amount = lootMatcher.group(2) == null
                ? 1
                : Integer.parseInt(lootMatcher.group(2).replace(",", ""));
        if (!itemName.isEmpty() && amount > 0) {
            pendingLoot.add(new LootEntry(itemName, amount));
        }
        return true;
    }

    private void finishCorpse() {
        List<LootEntry> loot = pendingLoot;
        CorpseType corpse = pendingCorpse;
        boolean keySaved = pendingKeySaved;
        pendingCorpse = null;
        pendingLoot = null;
        pendingKeySaved = false;

        if (loot.isEmpty()) {
            IProfitTracker.sendMessage(MESSAGE_PREFIX + corpse.color + corpse.displayName
                    + " Corpse §c没有解析到掉落物", List.of());
            return;
        }

        double itemsValue = 0;
        boolean priceDataComplete = true;
        List<String> hoverLines = new ArrayList<>();

        for (LootEntry entry : loot) {
            String itemId = IProfitTracker.resolveItemId(entry.name);
            if (itemId == null) {
                if (entry.name.equalsIgnoreCase("Glacite Powder")) {
                    hoverLines.add("§7" + entry.name + " §8x" + entry.amount + " §7- §8无市场价");
                } else {
                    priceDataComplete = false;
                    hoverLines.add("§7" + entry.name + " §8x" + entry.amount + " §7- §c未知物品ID");
                }
                continue;
            }
            if (IProfitTracker.PRICELESS_ITEMS.contains(itemId)) {
                hoverLines.add("§7" + entry.name + " §8x" + entry.amount + " §7- §8无市场价");
                continue;
            }

            OptionalDouble price = IProfitTracker.getItemPrice(itemId);
            if (price.isEmpty()) {
                priceDataComplete = false;
                hoverLines.add("§7" + entry.name + " §8x" + entry.amount + " §7- §c无价格数据");
                continue;
            }

            double unitPrice = price.getAsDouble();
            double value = unitPrice * entry.amount;
            itemsValue += value;
            hoverLines.add("§7" + entry.name + " §8x" + entry.amount
                    + " §7- §6" + IProfitTracker.formatNumber(value) + " Coins");

            CustomFabricEvents.fireRareItemDropIfRare("Corpse", itemId, entry.name,
                    IProfitTracker.createExampleItem(itemId), unitPrice);
        }

        double keyCost = 0;
        if (corpse.keyItemId != null && keySaved) {
            hoverLines.add("§a钥匙被 Resourceful 天赋保住 §7- §a0 Coins");
        } else if (corpse.keyItemId != null) {
            OptionalDouble keyPrice = IProfitTracker.getItemPrice(corpse.keyItemId);
            if (keyPrice.isEmpty()) {
                priceDataComplete = false;
                hoverLines.add("§c钥匙 " + corpse.keyItemId + " §7- §c无价格数据");
            } else {
                keyCost = keyPrice.getAsDouble();
                hoverLines.add("§c钥匙 " + corpse.keyItemId + " §8x1 §7- §c-"
                        + IProfitTracker.formatNumber(keyCost) + " Coins");
            }
        }

        double profit = itemsValue - keyCost;
        hoverLines.add("");
        hoverLines.add("§7物品总价值: §6" + IProfitTracker.formatNumber(itemsValue) + " Coins");
        hoverLines.add("§7钥匙成本: §c" + IProfitTracker.formatNumber(keyCost) + " Coins");
        hoverLines.add("§7利润: " + (profit >= 0 ? "§a" : "§c")
                + IProfitTracker.formatNumber(profit) + " Coins");

        String content = MESSAGE_PREFIX + corpse.color + corpse.displayName + " Corpse §a利润 "
                + (profit >= 0 ? "§a+" : "§c") + IProfitTracker.formatNumber(profit) + " Coins"
                + " §7(物品 §6" + IProfitTracker.formatNumber(itemsValue)
                + " §7- 钥匙 §c" + IProfitTracker.formatNumber(keyCost) + "§7)";
        if (!priceDataComplete) {
            content += " §c(价格数据不完整)";
        }

        IProfitTracker.sendMessage(content, hoverLines);
    }

    private record LootEntry(String name, int amount) {
    }

    private enum CorpseType {
        LAPIS("Lapis", ChatFormatting.BLUE, null),
        UMBER("Umber", ChatFormatting.GOLD, "UMBER_KEY"),
        TUNGSTEN("Tungsten", ChatFormatting.GRAY, "TUNGSTEN_KEY"),
        VANGUARD("Vanguard", ChatFormatting.WHITE, "SKELETON_KEY");

        private final String displayName;
        private final ChatFormatting color;
        private final String keyItemId;

        CorpseType(String displayName, ChatFormatting color, String keyItemId) {
            this.displayName = displayName;
            this.color = color;
            this.keyItemId = keyItemId;
        }
    }
}
