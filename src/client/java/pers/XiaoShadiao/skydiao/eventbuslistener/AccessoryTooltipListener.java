package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.accessory.AccessoryCatalog;
import pers.XiaoShadiao.skydiao.utils.accessory.AccessoryCollectionCache;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 配件 tooltip：显示该护符是否已收集、是否可升级、是否会被降级。
 *
 * <p>状态语义与 Skyblocker 一致：
 * <ul>
 *   <li>✔ Collected：你已拥有该 family 的最高档；</li>
 *   <li>✦ Upgrade：这件比你现有的同 family 配件档位更高；</li>
 *   <li>↑ Upgradable：你已有的档位，但家族里还有更高档可以换；</li>
 *   <li>↓ Downgrade：你已经拥有同 family 的更高档；</li>
 *   <li>✖ Missing：该 family 一件都没收集过。</li>
 * </ul>
 *
 * <p>“已收集”数据来自 {@link AccessoryCollectionCache}：玩家打开 Accessory Bag 时扫描并本地保存。
 * 没有扫描过任何一页时整个 tooltip 不显示，避免把全部配件误报为 Missing。
 */
public class AccessoryTooltipListener extends AbstractListener {

    private static final Pattern PROFILE_ID = Pattern.compile(
            "(?i)Profile ID:\\s*([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})");

    private static final int LABEL_COLOR = 0xF57542;
    private static final int UPGRADE_COLOR = 0x218BFF;
    private static final int UPGRADABLE_COLOR = 0xF8D048;
    private static final int DOWNGRADE_COLOR = 0xFFAAAAAA;
    private static final int VALUE_COLOR = 0xF8F8FF;

    @Override
    public String getListenerName() {
        return "AccessoryTooltipListener";
    }

    @Override
    public void registerListeners() {
        ItemTooltipCallback.EVENT.register(this::onItemTooltip);
        ClientReceiveMessageEvents.GAME.register(this::onMessage);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onMessage);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!ToolList.isInSkyblock()) {
                return;
            }
            AccessoryCollectionCache.INSTANCE.captureCurrentScreen();
            AccessoryCollectionCache.INSTANCE.flushIfDirty();
        });
    }

    private void onMessage(Component message, boolean overlay) {
        if (overlay) {
            return;
        }
        String text = ToolList.getInstance().deleteColorCode(message.getString());
        Matcher matcher = PROFILE_ID.matcher(text);
        if (matcher.find()) {
            AccessoryCollectionCache.INSTANCE.setProfileId(matcher.group(1));
        }
    }

    private void onItemTooltip(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
        if (!ConfigManager.accessoryTooltip.getValue()) return;
        if (stack.isEmpty() || !ToolList.isInSkyblock()) return;

        AccessoryCatalog.ensureLoaded();
        if (!AccessoryCatalog.isReady()) return;

        String itemId = ToolList.getInstance().tryGetSkyblockItemId(stack);
        if (itemId.isEmpty()) return;

        AccessoryCatalog.Entry entry = AccessoryCatalog.get(itemId);
        if (entry == null || entry.isRift()) return;

        AccessoryCollectionCache collection = AccessoryCollectionCache.INSTANCE;
        if (!collection.hasData()) return;

        boolean collected = collection.isCollected(itemId);
        Component status = buildStatus(entry, collected, collection);

        lines.add(Component.literal("Accessory: ").withColor(LABEL_COLOR).append(status));
    }

    private static Component buildStatus(AccessoryCatalog.Entry entry, boolean collected,
                                         AccessoryCollectionCache collection) {
        if (!entry.hasFamily() || entry.tier() <= 0) {
            return collected ? collectedText() : missingText("");
        }

        String family = entry.family();
        int tier = entry.tier();
        int maxTier = AccessoryCatalog.maxTier(family);
        int ownedTier = collection.maxOwnedTier(family);

        if (maxTier <= 0) {
            return collected ? collectedText() : missingText("");
        }
        if (ownedTier <= 0) {
            return missingText(String.format("(%d/%d)", tier, maxTier));
        }
        if (tier == maxTier && ownedTier == maxTier) {
            return collectedText();
        }
        if (tier > ownedTier) {
            return stateText("✦ Upgrade ", UPGRADE_COLOR,
                    String.format("(%d→%d/%d)", ownedTier, tier, maxTier));
        }
        if (tier < ownedTier) {
            return stateText("↓ Downgrade ", DOWNGRADE_COLOR,
                    String.format("(%d→%d/%d)", ownedTier, tier, maxTier));
        }
        if (tier < maxTier) {
            return stateText("↑ Upgradable ", UPGRADABLE_COLOR,
                    String.format("(%d/%d)", ownedTier, maxTier));
        }
        return missingText(String.format("(%d/%d)", tier, maxTier));
    }

    private static MutableComponent collectedText() {
        return Component.literal("✔ Collected").withStyle(ChatFormatting.GREEN);
    }

    private static MutableComponent missingText(String suffix) {
        MutableComponent text = Component.literal("✖ Missing").withStyle(ChatFormatting.RED);
        if (!suffix.isEmpty()) {
            text.append(Component.literal(" " + suffix).withColor(VALUE_COLOR));
        }
        return text;
    }

    private static MutableComponent stateText(String label, int color, String suffix) {
        return Component.literal(label).withColor(color)
                .append(Component.literal(suffix).withColor(VALUE_COLOR));
    }
}
