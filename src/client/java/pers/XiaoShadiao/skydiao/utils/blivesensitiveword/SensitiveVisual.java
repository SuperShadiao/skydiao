package pers.XiaoShadiao.skydiao.utils.blivesensitiveword;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * 只在“视觉边界”做敏感词替换，内容（getString / 序列化 / 普通 visit）保持原文。
 */
public final class SensitiveVisual {

    private static final Object NONE = new Object();
    private static final Map<FormattedText, Object> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    private SensitiveVisual() {
    }

    /** 含标记才返回替换后的文本，否则原样返回（带缓存） */
    public static FormattedText censor(FormattedText text) {
        Object cached = CACHE.get(text);
        if (cached != null) {
            return cached == NONE ? text : (FormattedText) cached;
        }
        boolean[] flags = flagsOf(text);
        if (flags == null) {
            CACHE.put(text, NONE);
            return text;
        }
        FormattedText result = censorText(text, flags[0], flags[1]);
        CACHE.put(text, result == text ? NONE : result);
        return result;
    }

    /** 组件树里第一个标记的扫描参数；没有标记返回 null */
    public static boolean[] flagsOf(FormattedText text) {
        return text instanceof Component component ? flagsOf(component) : null;
    }

    private static boolean[] flagsOf(Component component) {
        if (component.getContents() instanceof SensitiveMarked marked) {
            return new boolean[]{marked.scanEnglish(), marked.scanChinese()};
        }
        for (Component sibling : component.getSiblings()) {
            boolean[] flags = flagsOf(sibling);
            if (flags != null) {
                return flags;
            }
        }
        return null;
    }

    /** FormattedText：拼接成整行 -> 扫描 -> 按原 Style 逐字符回填 */
    private static FormattedText censorText(FormattedText text, boolean scanEnglish, boolean scanChinese) {
        StringBuilder line = new StringBuilder();
        List<Style> charStyles = new ArrayList<>();
        text.visit((style, contents) -> {
            line.append(contents);
            for (int i = 0; i < contents.length(); i++) {
                charStyles.add(style);
            }
            return Optional.empty();
        }, Style.EMPTY);

        String transfered = scan(line.toString(), scanEnglish, scanChinese);
        if (transfered == null) {
            return text;
        }

        List<FormattedText> parts = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= transfered.length(); i++) {
            if (i == transfered.length() || !charStyles.get(i).equals(charStyles.get(start))) {
                parts.add(FormattedText.of(transfered.substring(start, i), charStyles.get(start)));
                start = i;
            }
        }
        return FormattedText.composite(parts);
    }

    /** FormattedCharSequence：按码点重建，保持 Style 和 position 连续 */
    public static FormattedCharSequence censor(FormattedCharSequence sequence, boolean scanEnglish, boolean scanChinese) {
        StringBuilder line = new StringBuilder();
        List<Integer> codepoints = new ArrayList<>();
        List<Style> styles = new ArrayList<>();
        sequence.accept((position, style, codepoint) -> {
            codepoints.add(codepoint);
            styles.add(style);
            line.appendCodePoint(codepoint);
            return true;
        });

        String transfered = scan(line.toString(), scanEnglish, scanChinese);
        if (transfered == null) {
            return sequence;
        }

        List<Integer> replaced = new ArrayList<>(codepoints.size());
        int charIndex = 0;
        for (int codepoint : codepoints) {
            int count = Character.charCount(codepoint);
            if (count == 1) {
                replaced.add((int) transfered.charAt(charIndex));
            } else {
                for (int i = 0; i < count; i++) {
                    if (transfered.charAt(charIndex + i) != line.charAt(charIndex + i)) {
                        return sequence; // 命中落在代理对中间，放弃本次替换
                    }
                }
                replaced.add(codepoint);
            }
            charIndex += count;
        }

        return sink -> {
            for (int i = 0; i < replaced.size(); i++) {
                if (!sink.accept(i, styles.get(i), replaced.get(i))) {
                    return false;
                }
            }
            return true;
        };
    }

    /** 扫描并做安全检查；无敏感词/长度不匹配/命中代理对时返回 null */
    private static String scan(String line, boolean scanEnglish, boolean scanChinese) {
        if (line.isEmpty()) {
            return null;
        }
        IllegalWordResult result = IDetectorAccessor.getInstance().scanIllegalWords(line, scanEnglish, scanChinese);
        String transfered = result.transfered;
        if (!result.isIllegal || transfered == null || transfered.length() != line.length()) {
            return null;
        }
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) != transfered.charAt(i) && Character.isSurrogate(line.charAt(i))) {
                return null;
            }
        }
        return transfered;
    }
}
