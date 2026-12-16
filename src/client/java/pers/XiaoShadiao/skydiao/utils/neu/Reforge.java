package pers.XiaoShadiao.skydiao.utils.neu;

import net.minecraft.ChatFormatting;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * NEU 仓库 {@code constants/reforges.json} 与 {@code constants/reforgestones.json} 里的条目。
 *
 * <p>基础前缀（铁匠处可打）的 {@link #stoneId()} 为 null；石头前缀的 {@code stoneId} 是石头物品的
 * internalName，用于在“用途”视图里从石头反查前缀。</p>
 */
public record Reforge(
        String reforgeName,
        String stoneId,
        String id,
        List<String> requiredRarities,
        List<Eligibility> eligibility,
        Map<String, Double> costs,
        Map<String, String> abilities,
        Map<String, Map<String, Double>> stats
) {

    private static final String ALL_RARITIES = "*";

    public boolean isStone() {
        return stoneId != null;
    }

    /**
     * 指定稀有度下的属性。数据通常按稀有度分组；少数条目直接给一份属性表，统一放在 {@code "*"} 下。
     */
    public Map<String, Double> statsFor(String rarity) {
        if (stats.isEmpty()) {
            return Map.of();
        }
        Map<String, Double> exact = rarity == null
                ? null
                : stats.get(rarity.toUpperCase(Locale.ROOT));
        if (exact != null) {
            return exact;
        }
        return stats.getOrDefault(ALL_RARITIES, Map.of());
    }

    /**
     * 指定稀有度下的说明文本；没有该稀有度时回退到通用文本。
     */
    public String abilityFor(String rarity) {
        if (abilities.isEmpty()) {
            return null;
        }
        String exact = rarity == null ? null : abilities.get(rarity.toUpperCase(Locale.ROOT));
        return exact != null ? exact : abilities.get(ALL_RARITIES);
    }

    public Double costFor(String rarity) {
        return rarity == null ? null : costs.get(rarity.toUpperCase(Locale.ROOT));
    }

    /**
     * 前缀名按物品稀有度着色，和 Hypixel 的物品名颜色一致。
     */
    public static ChatFormatting rarityColor(String rarity) {
        if (rarity == null) {
            return ChatFormatting.WHITE;
        }
        return switch (rarity.toUpperCase(Locale.ROOT)) {
            case "UNCOMMON" -> ChatFormatting.GREEN;
            case "RARE" -> ChatFormatting.BLUE;
            case "EPIC" -> ChatFormatting.DARK_PURPLE;
            case "LEGENDARY" -> ChatFormatting.GOLD;
            case "MYTHIC" -> ChatFormatting.LIGHT_PURPLE;
            case "DIVINE" -> ChatFormatting.AQUA;
            case "SPECIAL", "VERY_SPECIAL" -> ChatFormatting.RED;
            case "SUPREME" -> ChatFormatting.DARK_RED;
            default -> ChatFormatting.WHITE;
        };
    }

    /**
     * 可打该前缀的物品范围。与 NEU 数据里的 {@code itemTypes} / {@code allowOn} 一一对应。
     */
    public sealed interface Eligibility {

        record ItemType(String itemType) implements Eligibility {
        }

        record InternalName(String internalName) implements Eligibility {
        }

        record VanillaItem(String itemId) implements Eligibility {
        }
    }
}
