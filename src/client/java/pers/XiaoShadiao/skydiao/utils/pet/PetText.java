package pers.XiaoShadiao.skydiao.utils.pet;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 宠物相关文本解析：物品名、聊天栏提示。
 *
 * <p>Hypixel 的颜色可能写成 § 颜色码，也可能放在 Component 的 Style 里，
 * 所以统一展开成“纯文本 + 每个字符的颜色”再匹配。颜色即稀有度，用来区分同名宠物。</p>
 */
public final class PetText {

    /** 例如 {@code ⭐ [Lvl 100] [4✦] Golden Dragon ✦}。 */
    private static final Pattern PET_NAME = Pattern.compile(
            "^(?:⭐\\s*)?\\[Lvl (\\d+)]\\s*(?:\\[\\d*✦]\\s*)?(.+?)(?:\\s*✦)?$");
    private static final Pattern AUTOPET = Pattern.compile(
            "^Autopet equipped your \\[Lvl (?<level>\\d+)]\\s*(?:\\[\\d*✦]\\s*)?(?<name>.+?)(?:\\s*✦)?! VIEW RULE$");
    private static final Pattern SUMMON = Pattern.compile("^You summoned your (?<name>.+?)(?:\\s*✦)?!$");
    private static final Pattern DESPAWN = Pattern.compile("^You despawned your (?<name>.+?)(?:\\s*✦)?!$");
    private static final Pattern LEVEL_UP = Pattern.compile(
            "^Your (?<name>.+?)(?:\\s*✦)? leveled up to level (?<level>\\d+)!$");
    private static final Pattern HELD_ITEM = Pattern.compile("^Your pet is now holding (?<name>.+?)\\.$");
    private static final Pattern RAW_LEVEL = Pattern.compile("\\[Lvl (\\d+)]");

    private PetText() {
    }

    public enum ChatType { EQUIP, DESPAWN, LEVEL_UP, HELD_ITEM }

    /** @param level 消息里没有等级时为 -1；@param color 名称颜色，未知时为 -1 */
    public record ChatEvent(ChatType type, String name, int color, int level) {
    }

    public record PetName(String name, int color, int level) {
    }

    record Flat(String text, int[] colors) {
    }

    public static PetName parsePetName(Component component) {
        Flat flat = flatten(component);
        Matcher matcher = PET_NAME.matcher(flat.text);
        if (!matcher.matches()) {
            return null;
        }
        return new PetName(matcher.group(2), flat.colors[matcher.end(2) - 1], Integer.parseInt(matcher.group(1)));
    }

    public static ChatEvent parseChat(Component component) {
        Flat flat = flatten(component);
        if (!flat.text.startsWith("You") && !flat.text.startsWith("Autopet")) {
            return null;
        }
        ChatEvent event = match(flat, AUTOPET, ChatType.EQUIP, true);
        if (event == null) event = match(flat, SUMMON, ChatType.EQUIP, false);
        if (event == null) event = match(flat, DESPAWN, ChatType.DESPAWN, false);
        if (event == null) event = match(flat, LEVEL_UP, ChatType.LEVEL_UP, true);
        if (event == null) event = match(flat, HELD_ITEM, ChatType.HELD_ITEM, false);
        return event;
    }

    private static ChatEvent match(Flat flat, Pattern pattern, ChatType type, boolean hasLevel) {
        Matcher matcher = pattern.matcher(flat.text);
        if (!matcher.matches()) {
            return null;
        }
        return new ChatEvent(type, matcher.group("name"), flat.colors[matcher.end("name") - 1],
                hasLevel ? Integer.parseInt(matcher.group("level")) : -1);
    }

    /** 最后一个可见字符的颜色，未知时为 -1。 */
    public static int lastColor(Component component) {
        Flat flat = flatten(component);
        return flat.colors.length == 0 ? -1 : flat.colors[flat.colors.length - 1];
    }

    /** 替换 {@code [Lvl N]} 里的等级，保留其余文本和样式。 */
    public static Component withLevel(Component component, int level) {
        Matcher matcher = RAW_LEVEL.matcher(component.getString());
        if (!matcher.find()) {
            return component;
        }
        int start = matcher.start(1);
        int end = matcher.end(1);
        MutableComponent result = Component.empty();
        int[] offset = {0};
        component.visit((style, text) -> {
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                int position = offset[0] + i;
                if (position == start) {
                    builder.append(level);
                }
                if (position < start || position >= end) {
                    builder.append(text.charAt(i));
                }
            }
            offset[0] += text.length();
            result.append(Component.literal(builder.toString()).withStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    static Flat flatten(Component component) {
        StringBuilder builder = new StringBuilder();
        int[][] colors = {new int[64]};
        component.visit((style, text) -> {
            int base = style.getColor() == null ? -1 : style.getColor().getValue();
            int color = base;
            for (int i = 0; i < text.length(); i++) {
                char current = text.charAt(i);
                if (current == '§' && i + 1 < text.length()) {
                    ChatFormatting format = ChatFormatting.getByCode(text.charAt(++i));
                    if (format == ChatFormatting.RESET) {
                        color = base;
                    } else if (format != null) {
                        TextColor textColor = TextColor.fromLegacyFormat(format);
                        if (textColor != null) color = textColor.getValue();
                    }
                    continue;
                }
                if (builder.length() == colors[0].length) {
                    colors[0] = Arrays.copyOf(colors[0], colors[0].length * 2);
                }
                colors[0][builder.length()] = color;
                builder.append(current);
            }
            return Optional.empty();
        }, Style.EMPTY);

        String text = builder.toString();
        int from = 0;
        int to = text.length();
        while (from < to && Character.isWhitespace(text.charAt(from))) from++;
        while (to > from && Character.isWhitespace(text.charAt(to - 1))) to--;
        return new Flat(text.substring(from, to), Arrays.copyOfRange(colors[0], from, to));
    }
}
