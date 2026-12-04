package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.profit.IProfitTracker;

import java.util.Map;

/**
 * 把 {@link CustomFabricEvents#ON_RARE_ITEM_DROP} 显示到聊天栏和 BigTitle：
 * {@code [小沙雕] <带品质颜色的物品名> (价格)}。
 */
public class RareDropChatListener extends AbstractListener {

    private static final Map<Integer, String> LEGACY_COLORS = Map.ofEntries(
            Map.entry(0x000000, "§0"),
            Map.entry(0x0000AA, "§1"),
            Map.entry(0x00AA00, "§2"),
            Map.entry(0x00AAAA, "§3"),
            Map.entry(0xAA0000, "§4"),
            Map.entry(0xAA00AA, "§5"),
            Map.entry(0xFFAA00, "§6"),
            Map.entry(0xAAAAAA, "§7"),
            Map.entry(0x555555, "§8"),
            Map.entry(0x5555FF, "§9"),
            Map.entry(0x55FF55, "§a"),
            Map.entry(0x55FFFF, "§b"),
            Map.entry(0xFF5555, "§c"),
            Map.entry(0xFF55FF, "§d"),
            Map.entry(0xFFFF55, "§e"),
            Map.entry(0xFFFFFF, "§f"));

    @Override
    public String getListenerName() {
        return "RareDropChatListener";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.ON_RARE_ITEM_DROP.register(this::onRareItemDrop);
    }

    private void onRareItemDrop(String dropFrom, String itemId, String itemDisplayName, ItemStack exampleItem, double price) {
        Component itemName = displayName(itemId, itemDisplayName, exampleItem);
        String priceText = IProfitTracker.formatNumber(price);
        String priceSuffix = " §7(§6+" + priceText + " Coins§7)";

        Component message = Component.literal("§a[小沙雕] ")
                .append(itemName)
                .append(Component.literal(priceSuffix));
        ToolList.printChatMessage(message);

        String title = legacyColor(itemName) + itemName.getString() + priceSuffix;
        XSDHUD.bigTitle.updateTitleMsg(title, 5000);
    }

    private static Component displayName(String itemId, String itemDisplayName, ItemStack exampleItem) {
        if (exampleItem != null && !exampleItem.isEmpty()) {
            return exampleItem.getHoverName();
        }
        ItemStack template = IProfitTracker.createExampleItem(itemId);
        if (!template.isEmpty()) {
            return template.getHoverName();
        }
        return Component.literal(itemDisplayName == null ? itemId : itemDisplayName);
    }

    private static String legacyColor(Component component) {
        String color = findLegacyColor(component);
        return color == null ? "§f" : color;
    }

    private static String findLegacyColor(Component component) {
        TextColor color = component.getStyle().getColor();
        if (color != null) {
            String legacy = LEGACY_COLORS.get(color.getValue());
            if (legacy != null) return legacy;
        }
        for (Component sibling : component.getSiblings()) {
            String nested = findLegacyColor(sibling);
            if (nested != null) return nested;
        }
        return null;
    }
}
