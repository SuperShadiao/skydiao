package pers.XiaoShadiao.skydiao.eventbuslistener;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.enchant.EnchantData;

import java.awt.Color;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 附魔 tooltip（参考 SBA 的 EnchantManager）：
 * <ul>
 *     <li>按等级给附魔着色：满级彩虹、次高级/达标级/低级各自颜色；终极附魔固定淡紫色加粗；</li>
 *     <li>按住 Shift 在附魔段落后插入该物品缺失的附魔列表。</li>
 * </ul>
 *
 * <p>Hypixel 的附魔行是 {@code §7Growth V, Protection VI} 这种一行多个的形式，
 * 所以这里直接按 lore 文本解析，而不是用 NBT 里的等级（NBT 里没有 maxLevel 信息）。</p>
 *
 * <p>彩虹是逐字符按时间取色的动画。tooltip 每帧都会重建，这里把解析结果和字符组件缓存起来，
 * 每帧只做颜色原地更新，避免重复解析和反复创建对象。</p>
 */
public class EnchantTooltipListener extends AbstractListener {

    private static final Pattern ENCHANT_PATTERN = Pattern.compile(
            "(?<enchant>[A-Za-z][A-Za-z '-]+) (?<levelNumeral>(?=[MDCLXVI])M{0,3}(?:CM|CD|D?C{0,3})(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3}))(?=, |$| [\\d,]+$)");

    private static final Pattern ITEM_TYPE_PATTERN = Pattern.compile(
            "(?<rarity>[A-Z]+(?: SPECIAL)?)\\s*(?<dungeon>DUNGEON\\b)?\\s*(?<type>[A-Z]+(?: [A-Z]+)*)?");

    private static final Pattern SEPARATOR_PATTERN = Pattern.compile("^[,\\s]*$");

    /** 满级但关闭彩虹时使用的颜色（淡紫） */
    private static final int PERFECT_FALLBACK_COLOR = 0xFF55FF;
    /** 终极附魔固定颜色（淡紫），与 SBA 默认一致 */
    private static final int ULTIMATE_COLOR = 0xFF55FF;
    /** 缺失附魔里“任意终极附魔”占位项的显示名 */
    private static final String ULTIMATE_PLACEHOLDER_NAME = "Ultimate Enchant";

    private static final int MISSING_ENCHANTS_PER_LINE = 3;
    private static final int RAINBOW_STEPS = 256;
    private static final int RAINBOW_SPREAD = 8;
    private static final long RAINBOW_TICK_MILLIS = 30L;

    private static final int[] RAINBOW_PALETTE = new int[RAINBOW_STEPS];

    static {
        for (int i = 0; i < RAINBOW_STEPS; i++) {
            RAINBOW_PALETTE[i] = Color.HSBtoRGB(i / (float) RAINBOW_STEPS, 1.0F, 1.0F) & 0xFFFFFF;
        }
    }

    private static final Cache<ItemStack, ParsedLore> LORE_CACHE = CacheBuilder.newBuilder()
            .weakKeys()
            .maximumSize(512)
            .expireAfterAccess(Duration.ofMinutes(3))
            .build();

    @Override
    public String getListenerName() {
        return "EnchantTooltipListener";
    }

    @Override
    public void registerListeners() {
        ItemTooltipCallback.EVENT.register(this::onItemTooltip);
    }

    private void onItemTooltip(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
        if (lines.size() < 2 || stack.isEmpty()) return;
        if (!ConfigManager.enchantTooltip.getValue()) return;
        if (!ToolList.isInSkyblock()) return;

        ParsedLore parsed = LORE_CACHE.getIfPresent(stack);
        if (parsed != null && !parsed.matches(lines)) {
            LORE_CACHE.invalidate(stack);
            parsed = null;
        }
        if (parsed == null) {
            parsed = parse(stack, lines);
            if (parsed == null) return;
            LORE_CACHE.put(stack, parsed);
        }

        long rainbowTick = System.currentTimeMillis() / RAINBOW_TICK_MILLIS;
        if (parsed.rainbowTick != rainbowTick) {
            updateRainbow(parsed, rainbowTick);
        }

        for (int i = 0; i < parsed.lineIndexes.length; i++) {
            lines.set(parsed.lineIndexes[i], parsed.replacements[i]);
        }

        if (!parsed.missingLines.isEmpty()
                && ConfigManager.enchantTooltipShowMissing.getValue()
                && isShiftDown()) {
            int insertAt = Math.min(parsed.missingInsertIndex, lines.size());
            lines.add(insertAt++, Component.empty());
            lines.add(insertAt++, Component.literal("Missing: ").withStyle(ChatFormatting.RED));
            for (Component missingLine : parsed.missingLines) {
                lines.add(insertAt++, missingLine);
            }
        }
    }

    /**
     * 解析一次物品 tooltip，把可替换的附魔行和缺失附魔列表都算好并缓存。
     */
    private ParsedLore parse(ItemStack stack, List<Component> lines) {
        Object2IntMap<String> nbtEnchants = ToolList.getInstance().tryGetSkyblockItemEnchantments(stack);

        List<Integer> lineIndexes = new ArrayList<>();
        List<Component> originals = new ArrayList<>();
        List<Component> replacements = new ArrayList<>();
        List<MutableComponent> rainbowChars = new ArrayList<>();

        for (int i = 1; i < lines.size(); i++) {
            Component original = lines.get(i);
            MutableComponent replacement = buildEnchantLine(original.getString(), nbtEnchants, rainbowChars);
            if (replacement == null) continue;
            lineIndexes.add(i);
            originals.add(original);
            replacements.add(replacement);
        }

        ItemTypeInfo typeInfo = detectItemType(lines);
        // 既没有可着色的附魔行、也没有稀有度行时没有任何可做的事（这类 tooltip 也不适合缓存）
        if (lineIndexes.isEmpty() && typeInfo == null) return null;

        int missingInsertIndex = lineIndexes.isEmpty()
                ? (typeInfo == null ? lines.size() : typeInfo.lineIndex() + 1)
                : lineIndexes.get(lineIndexes.size() - 1) + 1;

        List<Component> missingLines = buildMissingEnchants(typeInfo, nbtEnchants);

        int[] indexes = new int[lineIndexes.size()];
        for (int i = 0; i < indexes.length; i++) {
            indexes[i] = lineIndexes.get(i);
        }
        int typeLineIndex = typeInfo == null ? -1 : typeInfo.lineIndex();
        Component typeLine = typeLineIndex < 0 ? null : lines.get(typeLineIndex);
        return new ParsedLore(indexes, originals.toArray(new Component[0]),
                replacements.toArray(new Component[0]), rainbowChars, missingLines, missingInsertIndex,
                typeLineIndex, typeLine);
    }

    /**
     * 把一行附魔文本重建为按等级着色的组件；不是纯附魔行时返回 {@code null}（保持原样）。
     */
    private MutableComponent buildEnchantLine(String rawLine, Object2IntMap<String> nbtEnchants,
                                              List<MutableComponent> rainbowChars) {
        String line = ToolList.getInstance().deleteColorCode(rawLine);
        if (line == null || line.isBlank()) return null;

        Matcher matcher = ENCHANT_PATTERN.matcher(line);
        List<EnchantToken> tokens = new ArrayList<>(3);
        boolean containsNbtEnchant = false;
        StringBuilder leftover = new StringBuilder(line);

        while (matcher.find()) {
            EnchantData.Enchant enchant = EnchantData.getByLoreName(matcher.group("enchant"));
            if (enchant == null) return null;
            if (nbtEnchants.containsKey(enchant.getNbtName())) {
                containsNbtEnchant = true;
            }
            tokens.add(new EnchantToken(enchant, matcher.group("levelNumeral")));
            // 把匹配到的部分抹掉，最后用剩余内容判断这一行是否只有附魔
            for (int i = matcher.start(); i < matcher.end(); i++) {
                leftover.setCharAt(i, ' ');
            }
        }

        if (tokens.isEmpty() || !containsNbtEnchant) return null;
        if (!SEPARATOR_PATTERN.matcher(leftover).matches()) return null;

        MutableComponent root = Component.empty();
        int rainbowIndex = rainbowChars.size();
        for (int i = 0; i < tokens.size(); i++) {
            EnchantToken token = tokens.get(i);
            String text = token.enchant.getLoreName() + " " + token.levelText;
            int color = colorFor(token.enchant, parseRoman(token.levelText));

            int separatorColor;
            if (color == -1) {
                // 满级彩虹：每个字符单独一个组件，后续按 tick 原地改色
                boolean bold = token.enchant.isUltimate();
                for (int c = 0; c < text.length(); c++) {
                    MutableComponent charComponent = Component.literal(String.valueOf(text.charAt(c)));
                    if (bold) charComponent.withStyle(ChatFormatting.BOLD);
                    charComponent.withColor(RAINBOW_PALETTE[(rainbowIndex * RAINBOW_SPREAD) & 0xFF]);
                    root.append(charComponent);
                    rainbowChars.add(charComponent);
                    rainbowIndex++;
                }
                separatorColor = RAINBOW_PALETTE[((rainbowIndex - 1) * RAINBOW_SPREAD) & 0xFF];
            } else {
                MutableComponent part = Component.literal(text).withColor(color);
                if (token.enchant.isUltimate()) part.withStyle(ChatFormatting.BOLD);
                root.append(part);
                separatorColor = color;
            }

            if (i < tokens.size() - 1) {
                root.append(Component.literal(", ").withColor(separatorColor));
            }
        }
        return root;
    }

    /**
     * 按物品 lore 末行的 “稀有度 + 类型” 计算缺失附魔（互斥池与终极附魔只算一个）。
     */
    private List<Component> buildMissingEnchants(ItemTypeInfo typeInfo, Object2IntMap<String> nbtEnchants) {
        if (typeInfo == null) return List.of();
        EnchantData.ItemType itemType = typeInfo.type();
        if (itemType == null) return List.of();

        Set<String> present = new HashSet<>(nbtEnchants.size());
        boolean hasUltimate = false;
        for (String nbtName : nbtEnchants.keySet()) {
            present.add(nbtName);
            if (!hasUltimate && nbtName.startsWith("ultimate_")) {
                hasUltimate = true;
            }
        }

        Set<String> blockedByPool = new HashSet<>();
        for (List<String> pool : EnchantData.getEnchantPools()) {
            for (String nbtName : pool) {
                if (present.contains(nbtName)) {
                    blockedByPool.addAll(pool);
                    break;
                }
            }
        }

        List<MissingEntry> missing = new ArrayList<>();
        EnchantData.Enchant singleUltimate = null;
        int applicableUltimates = 0;
        for (EnchantData.Enchant enchant : EnchantData.getAllEnchants()) {
            List<String> appliedTo = enchant.getAppliedTo();
            if (appliedTo.isEmpty() || !appliedTo.contains(itemType.name())) continue;
            if (present.contains(enchant.getNbtName())) continue;
            if (blockedByPool.contains(enchant.getNbtName())) continue;
            if (enchant.isUltimate()) {
                applicableUltimates++;
                singleUltimate = enchant;
                continue;
            }
            missing.add(new MissingEntry(enchant.getLoreName(), false));
        }

        if (!hasUltimate && applicableUltimates > 0) {
            // 只有一个终极附魔时直接显示它，多个时只显示占位名（不能同时附多个终极附魔）
            missing.add(new MissingEntry(applicableUltimates > 1 ? ULTIMATE_PLACEHOLDER_NAME : singleUltimate.getLoreName(), true));
        }
        if (missing.isEmpty()) return List.of();

        missing.sort(Comparator.comparing(MissingEntry::name, String.CASE_INSENSITIVE_ORDER));

        List<Component> result = new ArrayList<>(Math.max(1, (missing.size() + MISSING_ENCHANTS_PER_LINE - 1) / MISSING_ENCHANTS_PER_LINE));
        MutableComponent currentLine = null;
        for (int i = 0; i < missing.size(); i++) {
            MissingEntry entry = missing.get(i);
            if (i % MISSING_ENCHANTS_PER_LINE == 0) {
                currentLine = Component.empty().withStyle(ChatFormatting.GRAY);
                result.add(currentLine);
            } else {
                currentLine.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
            }
            MutableComponent nameComponent = Component.literal(entry.name()).withStyle(ChatFormatting.GRAY);
            if (entry.bold()) nameComponent.withStyle(ChatFormatting.BOLD);
            currentLine.append(nameComponent);
        }
        return result;
    }

    /**
     * 从 tooltip 里找 “§6§lLEGENDARY DUNGEON CHESTPLATE” 这类稀有度行，取出物品类型和行号。
     */
    private ItemTypeInfo detectItemType(List<Component> lines) {
        for (int i = lines.size() - 1; i >= 1; i--) {
            String text = ToolList.getInstance().deleteColorCode(lines.get(i).getString());
            if (text == null || text.isBlank()) continue;
            text = text.trim();

            Matcher matcher = ITEM_TYPE_PATTERN.matcher(text);
            while (matcher.find()) {
                String rarity = matcher.group("rarity");
                if (!EnchantData.isKnownRarity(rarity)) continue;
                EnchantData.ItemType type = EnchantData.ItemType.fromLoreType(matcher.group("type"));
                if (type == null) continue;
                return new ItemTypeInfo(type, i);
            }
        }
        return null;
    }

    /**
     * 返回 -1 表示需要彩虹着色，其余为对应等级颜色的 RGB。
     */
    private static int colorFor(EnchantData.Enchant enchant, int level) {
        // 终极附魔固定淡紫加粗，不参与等级着色和彩虹
        if (enchant.isUltimate()) return ULTIMATE_COLOR;
        EnchantData.Tier tier = EnchantData.getTier(enchant, level);
        if (tier == EnchantData.Tier.PERFECT) {
            return ConfigManager.enchantTooltipRainbow.getValue() ? -1 : PERFECT_FALLBACK_COLOR;
        }
        return switch (tier) {
            case GREAT -> ConfigManager.enchantTooltipGreatColor.getValue();
            case GOOD -> ConfigManager.enchantTooltipGoodColor.getValue();
            default -> ConfigManager.enchantTooltipPoorColor.getValue();
        };
    }

    private static void updateRainbow(ParsedLore parsed, long tick) {
        parsed.rainbowTick = tick;
        List<MutableComponent> chars = parsed.rainbowChars;
        int offset = (int) (tick & 0xFF);
        for (int i = 0; i < chars.size(); i++) {
            chars.get(i).withColor(RAINBOW_PALETTE[(offset + i * RAINBOW_SPREAD) & 0xFF]);
        }
    }

    private static boolean isShiftDown() {
        return InputConstants.isKeyDown(InputConstants.KEY_LSHIFT)
                || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
    }

    private static int parseRoman(String roman) {
        int result = 0;
        int previous = 0;
        for (int i = roman.length() - 1; i >= 0; i--) {
            int value = switch (roman.charAt(i)) {
                case 'I' -> 1;
                case 'V' -> 5;
                case 'X' -> 10;
                case 'L' -> 50;
                case 'C' -> 100;
                case 'D' -> 500;
                case 'M' -> 1000;
                default -> 0;
            };
            if (value < previous) {
                result -= value;
            } else {
                result += value;
                previous = value;
            }
        }
        return result;
    }

    private record EnchantToken(EnchantData.Enchant enchant, String levelText) {
    }

    private record MissingEntry(String name, boolean bold) {
    }

    private record ItemTypeInfo(EnchantData.ItemType type, int lineIndex) {
    }

    private static final class ParsedLore {
        private final int[] lineIndexes;
        private final Component[] originals;
        private final Component[] replacements;
        private final List<MutableComponent> rainbowChars;
        private final List<Component> missingLines;
        private final int missingInsertIndex;
        private final int typeLineIndex;
        private final Component typeLine;
        private long rainbowTick = Long.MIN_VALUE;

        private ParsedLore(int[] lineIndexes, Component[] originals, Component[] replacements,
                           List<MutableComponent> rainbowChars, List<Component> missingLines,
                           int missingInsertIndex, int typeLineIndex, Component typeLine) {
            this.lineIndexes = lineIndexes;
            this.originals = originals;
            this.replacements = replacements;
            this.rainbowChars = rainbowChars;
            this.missingLines = missingLines;
            this.missingInsertIndex = missingInsertIndex;
            this.typeLineIndex = typeLineIndex;
            this.typeLine = typeLine;
        }

        /**
         * 用原组件对象是否为同一实例来判断缓存是否还有效，避免每帧解析和字符串比较。
         * 物品 lore 变化时 Component 树会整体替换，这里就会失败并触发重新解析。
         */
        private boolean matches(List<Component> lines) {
            for (int i = 0; i < lineIndexes.length; i++) {
                int index = lineIndexes[i];
                if (index >= lines.size() || lines.get(index) != originals[i]) {
                    return false;
                }
            }
            if (typeLineIndex >= 0) {
                if (typeLineIndex >= lines.size() || lines.get(typeLineIndex) != typeLine) {
                    return false;
                }
            }
            return true;
        }
    }
}
