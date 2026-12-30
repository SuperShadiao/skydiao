package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.client.input.KeyEvent;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.mixin.client.MixinAbstractSignEditScreenAccessor;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.calc.Calc;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 告示牌数值输入：Bank 存取款、Bazaar 下单数量/单价等 Hypixel 的「输入牌」。
 *
 * <p>判定方式和 Skyblocker 一致：看告示牌第二行的标记行（{@code ^^^^^^^^^^^^^^^} 等），
 * 不看容器标题。界面关闭（Done 按钮 / Esc / 回车）时把第一行改成换算后的数字，
 * 再交给原版 {@code AbstractSignEditScreen#removed()} 发包，因此不会产生额外的数据包。
 *
 * <p>换算复用 {@link ToolList#ezStringToNumber(String)}（1k/1m/1w/1y ...）和 {@link Calc}
 * （算式），价格类输入保留两位小数，数量类输入取整。
 */
public class SignNumberInputListener extends AbstractListener {

    /** 普通数值输入牌（Bank 存取款、Bazaar 数量/单价、超级合成等） */
    private static final String INPUT_MARKER = "^^^^^^^^^^^^^^^";
    /** 部分界面用的短标记（超级合成等） */
    private static final String ALT_INPUT_MARKER = "^^^^^^";
    /** Bazaar 挂单输入 */
    private static final String FLIP_MARKER = "^^Flipping^^";

    /** 数字 + 数量级后缀，例如 1.23m、5k、2w */
    private static final Pattern NUMBER_WITH_SUFFIX = Pattern.compile("(\\d+(?:\\.\\d+)?)([kKmMbBtTwWyY])");
    private static final Pattern PURE_NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern EXPRESSION_CHARS = Pattern.compile("[0-9+\\-*/^().]+");
    private static final String SUFFIX_CHARS = "kKmMbBtTwWyY";

    private SignEditScreen activeScreen;
    private String[] activeMessages;
    /** Bazaar 单价牌第二行含 price，需要保留两位小数 */
    private boolean price;
    private String lastPreviewInput;
    private String lastPreviewText;

    @Override
    public String getListenerName() {
        return "SignNumberInput";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.REPLACE_SCREEN.register(this::onSetScreen);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen != activeScreen) {
                return;
            }
            ScreenKeyboardEvents.beforeKeyPress(screen).register(this::onBeforeKeyPress);
            ScreenEvents.afterExtract(screen).register(this::onAfterExtract);
        });
    }

    private Screen onSetScreen(Screen newScreen) {
        Screen current = ToolList.mc.gui.screen();
        // 正在关闭数值输入牌：先把第一行换成换算结果，随后原版 removed() 发包时就是数字
        if (activeScreen != null && current == activeScreen) {
            applyConversion();
            reset();
        }
        if (newScreen instanceof SignEditScreen signScreen) {
            track(signScreen);
        }
        return null;
    }

    private void track(SignEditScreen screen) {
        reset();
        if (!ConfigManager.signNumberInput.getValue() || ToolList.mc.player == null) {
            return;
        }
        if (!(screen instanceof MixinAbstractSignEditScreenAccessor accessor)) {
            return;
        }
        String[] messages = accessor.getMessages();
        if (messages == null || messages.length != 4 || !isInputSign(messages)) {
            return;
        }
        activeScreen = screen;
        activeMessages = messages;
        price = messages[2] != null && messages[2].contains("price");
    }

    private static boolean isInputSign(String[] messages) {
        String marker = messages[1] == null ? "" : messages[1];
        String prompt = messages[2] == null ? "" : messages[2];
        if (INPUT_MARKER.equals(marker)) {
            // 排除 /recipes、/shards 这类带同样标记的搜索牌
            return !prompt.endsWith("your") && !prompt.endsWith("query");
        }
        if (ALT_INPUT_MARKER.equals(marker) || FLIP_MARKER.equals(marker)) {
            return !prompt.endsWith("your") && !prompt.equals("Enter name");
        }
        return false;
    }

    private void onBeforeKeyPress(Screen screen, KeyEvent event) {
        if (screen == activeScreen && event.isConfirmation()) {
            screen.onClose();
        }
    }

    private void onAfterExtract(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (screen != activeScreen || activeMessages == null) {
            return;
        }
        String raw = activeMessages[0] == null ? "" : activeMessages[0].trim();
        if (!raw.equals(lastPreviewInput)) {
            lastPreviewInput = raw;
            Double value = raw.isEmpty() ? null : compute(raw);
            lastPreviewText = value == null ? null : raw + " = " + formatPreview(value);
        }
        if (lastPreviewText != null) {
            graphics.centeredText(ToolList.mc.font, lastPreviewText, screen.width / 2, 55, 0xFFFFFFFF);
        }
    }

    /** 界面关闭时把换算结果写回第一行；失败则保持用户原样输入。 */
    private void applyConversion() {
        if (activeMessages == null || !ConfigManager.signNumberInput.getValue()) {
            return;
        }
        String raw = activeMessages[0] == null ? "" : activeMessages[0].trim();
        if (raw.isEmpty()) {
            return;
        }
        Double value = compute(raw);
        if (value == null) {
            return;
        }
        String formatted = format(value);
        if (formatted.length() > 15) {
            formatted = formatted.substring(0, 15);
        }
        activeMessages[0] = formatted;
    }

    /**
     * 解析输入并求值，非法输入返回 null（保持原样，不转换）。
     */
    private Double compute(String raw) {
        String cleaned = raw.replace(",", "").replace("_", "").replace(" ", "").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.startsWith(".")) {
            cleaned = "0" + cleaned;
        }
        // 输入过程中（例如刚打了个 +）先不转换，避免报错刷屏
        char last = cleaned.charAt(cleaned.length() - 1);
        if (!Character.isDigit(last) && last != ')' && SUFFIX_CHARS.indexOf(last) < 0) {
            return null;
        }
        try {
            String expanded = expandSuffixes(cleaned);
            if (!EXPRESSION_CHARS.matcher(expanded).matches() || !parenthesesBalanced(expanded)) {
                return null;
            }
            double value = PURE_NUMBER.matcher(expanded).matches()
                    ? Double.parseDouble(expanded)
                    : new Calc(expanded).result;
            if (!Double.isFinite(value) || value < 0) {
                return null;
            }
            return value;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 把 1.23m / 5k / 2w 这类后缀换成纯数字，剩下的算式交给 Calc。 */
    private static String expandSuffixes(String value) {
        Matcher matcher = NUMBER_WITH_SUFFIX.matcher(value);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            double number = ToolList.getInstance().ezStringToNumber(matcher.group());
            String plain = BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
            matcher.appendReplacement(builder, Matcher.quoteReplacement(plain));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    private static boolean parenthesesBalanced(String value) {
        int depth = 0;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '(') {
                depth++;
            } else if (ch == ')' && --depth < 0) {
                return false;
            }
        }
        return depth == 0;
    }

    /** 单价保留两位小数，数量/金额取整。写回告示牌用，不能带千分位。 */
    private String format(double value) {
        if (price) {
            double rounded = Math.round(value * 100d) / 100d;
            if (rounded == Math.rint(rounded)) {
                return Long.toString((long) rounded);
            }
            return BigDecimal.valueOf(rounded).stripTrailingZeros().toPlainString();
        }
        return Long.toString(Math.round(value));
    }

    /** 屏幕上方预览用：金额/数量取整，单价保留两位小数，统一加千分位。 */
    private String formatPreview(double value) {
        NumberFormat formatter = NumberFormat.getNumberInstance(Locale.ROOT);
        formatter.setGroupingUsed(true);
        formatter.setMaximumFractionDigits(price ? 2 : 0);
        formatter.setMinimumFractionDigits(0);
        double rounded = price ? Math.round(value * 100d) / 100d : Math.round(value);
        return formatter.format(rounded);
    }

    private void reset() {
        activeScreen = null;
        activeMessages = null;
        price = false;
        lastPreviewInput = null;
        lastPreviewText = null;
    }
}
