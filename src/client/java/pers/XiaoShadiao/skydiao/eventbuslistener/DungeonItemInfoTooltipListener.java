package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.ArrayList;
import java.util.List;

/**
 * 地牢怪物掉落物 tooltip（参考 SBA 的 SHOW_BASE_STAT_BOOST_PERCENTAGE / SHOW_ITEM_DUNGEON_FLOOR）：
 * <ul>
 *     <li>{@code baseStatBoostPercentage} → {@code Item Quality: 50/50}，按品质档位上色；</li>
 *     <li>{@code item_tier} → {@code Drop From Floor: F7/M4}。</li>
 * </ul>
 *
 * <p>楼层换算：item_tier 是“层数”，普通模式只到 7 层，之后继续递增的大师模式从 4 开始对应 M1，
 * 所以 4~7 同时可以从 F(n) 和 M(n-3) 获得，8~10 只有大师模式（M5~M7）。</p>
 */
public class DungeonItemInfoTooltipListener extends AbstractListener {

    /** 品质 / 10 之后对应的稀有度颜色：COMMON ~ MYTHIC */
    private static final int[] QUALITY_COLORS = {
            0xFFFFFF, // COMMON
            0x55FF55, // UNCOMMON
            0x5555FF, // RARE
            0xAA00AA, // EPIC
            0xFFAA00, // LEGENDARY
            0xFF55FF  // MYTHIC
    };

    private static final int FLOOR_COLOR = 0x55FFFF;

    @Override
    public String getListenerName() {
        return "DungeonItemInfoTooltipListener";
    }

    @Override
    public void registerListeners() {
        ItemTooltipCallback.EVENT.register(this::onItemTooltip);
    }

    private void onItemTooltip(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
        if (lines.size() < 2 || stack.isEmpty()) return;
        if (!ConfigManager.dungeonItemInfoTooltip.getValue()) return;
        if (!ToolList.isInSkyblock()) return;

        CompoundTag tag = stack.getComponents()
                .getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag();
        if (tag.keySet().isEmpty()) return;

        List<Component> extra = null;

        if (ConfigManager.dungeonItemQualityTooltip.getValue() && tag.contains("baseStatBoostPercentage")) {
            int quality = tag.getIntOr("baseStatBoostPercentage", 0);
            int colorIndex = Math.max(0, Math.min(QUALITY_COLORS.length - 1, quality / 10));

            extra = new ArrayList<>(2);
            extra.add(Component.literal("Item Quality: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(quality + "/50").withColor(QUALITY_COLORS[colorIndex])));
        }

        if (ConfigManager.dungeonItemFloorTooltip.getValue() && tag.contains("item_tier")) {
            int tier = tag.getIntOr("item_tier", 0);
            if (extra == null) extra = new ArrayList<>(1);
            extra.add(Component.literal("Drop From Floor: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(formatFloor(tier)).withColor(FLOOR_COLOR)));
        }

        if (extra != null && !extra.isEmpty()) {
            // 直接放到 tooltip 最后面
            lines.addAll(extra);
        }
    }

    /**
     * item_tier → {@code F7/M4} 这种普通/大师模式楼层表示。
     */
    private static String formatFloor(int tier) {
        if (tier <= 0) return "Entrance";

        List<String> parts = new ArrayList<>(2);
        if (tier <= 7) {
            parts.add("F" + tier);
        }
        int masterFloor = tier - 3;
        if (masterFloor >= 1 && masterFloor <= 7) {
            parts.add("M" + masterFloor);
        }
        if (parts.isEmpty()) {
            return Integer.toString(tier);
        }
        return String.join("/", parts);
    }
}
