package pers.XiaoShadiao.skydiao.utils.profit;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.itemprice.PriceDataManager;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 利润追踪器的公共能力：统一消息前缀、物品显示名反查、取价和聊天栏输出。
 *
 * <p>实现类只需要关心自己的数据来源（聊天消息、箱子物品等），物品名 → ID → 价格的逻辑走这里。
 */
public interface IProfitTracker {

    String MESSAGE_PREFIX = "§a[小沙雕] ";

    Pattern ENCHANTED_BOOK_PATTERN = Pattern.compile("^Enchanted Book \\((.+) ([IVXLCDM]+)\\)$");

    /** NEU 里有条目但没有市场价格的物品，按 0 计算且不算“价格数据缺失”。 */
    Set<String> PRICELESS_ITEMS = Set.of(
            "GLACITE_POWDER", "SKYBLOCK_POWDER_GLACITE",
            "OPAL_CRYSTAL", "ONYX_CRYSTAL", "AQUAMARINE_CRYSTAL", "PERIDOT_CRYSTAL",
            "CITRINE_CRYSTAL", "RUBY_CRYSTAL", "JASPER_CRYSTAL");

    String getTrackerName();

    static String resolveItemId(String itemName) {
        String bookId = resolveEnchantedBookId(itemName);
        if (bookId != null) return bookId;

        Optional<String> internalName = NeuItemRepository.INSTANCE.findInternalNameByDisplayName(itemName);
        if (internalName.isPresent()) return internalName.get();

        // 聊天栏有时只给附魔名，例如 “Mana Steal I”，按附魔书再试一次
        return resolveEnchantedBookId("Enchanted Book (" + itemName + ")");
    }

    static OptionalDouble getItemPrice(String itemId) {
        Double price = PriceDataManager.getPrice(itemId, false, false);
        return price == null ? OptionalDouble.empty() : OptionalDouble.of(price);
    }

    static String formatNumber(double value) {
        return NumberFormat.getIntegerInstance(Locale.US).format(value);
    }

    /**
     * 给事件订阅者生成一个展示用物品模板；附魔书的价格 id 会先转成 NEU 的 {@code NAME;level}。
     */
    static ItemStack createExampleItem(String itemId) {
        Optional<NeuItemRepository.NeuItem> item = NeuItemRepository.INSTANCE.find(itemId);
        if (item.isEmpty() && itemId.startsWith("ENCHANTMENT_")) {
            String enchantment = itemId.substring("ENCHANTMENT_".length());
            int levelSeparator = enchantment.lastIndexOf('_');
            if (levelSeparator > 0) {
                String name = enchantment.substring(0, levelSeparator);
                String level = enchantment.substring(levelSeparator + 1);
                item = NeuItemRepository.INSTANCE.find(name + ";" + level);
            }
        }
        return item.map(NeuItemRepository.INSTANCE::createDisplayStack).orElse(ItemStack.EMPTY);
    }

    static void sendMessage(String text, List<String> hoverLines) {
        MutableComponent message = Component.literal(text);
        if (hoverLines != null && !hoverLines.isEmpty()) {
            Component hover = Component.literal(String.join("\n", hoverLines));
            message = message.withStyle(Style.EMPTY.withHoverEvent(new HoverEvent.ShowText(hover)));
        }
        ToolList.printChatMessage(message);
    }

    /**
     * 附魔书在 NEU 里全部叫 “Enchanted Book”，无法靠显示名区分，按 “附魔名 + 等级” 拼出 Bazaar id。
     * 部分附魔（如 Chimera）在价格接口里带 ULTIMATE_ 前缀，这里按价格是否存在自动选择。
     */
    private static String resolveEnchantedBookId(String itemName) {
        Matcher matcher = ENCHANTED_BOOK_PATTERN.matcher(itemName);
        if (!matcher.matches()) return null;

        int level = romanToInt(matcher.group(2));
        if (level <= 0) return null;

        String enchantment = matcher.group(1).toUpperCase(Locale.ROOT)
                .replace("'", "")
                .replace("-", "_")
                .replace(" ", "_");
        String baseId = "ENCHANTMENT_" + enchantment + "_" + level;
        if (getItemPrice(baseId).isPresent()) return baseId;

        if (!enchantment.startsWith("ULTIMATE_")) {
            String ultimateId = "ENCHANTMENT_ULTIMATE_" + enchantment + "_" + level;
            if (getItemPrice(ultimateId).isPresent()) return ultimateId;
        }
        return baseId;
    }

    private static int romanToInt(String roman) {
        int total = 0;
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
                total -= value;
            } else {
                total += value;
                previous = value;
            }
        }
        return total;
    }
}
