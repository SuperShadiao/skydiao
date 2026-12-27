package pers.XiaoShadiao.skydiao.utils.blivesensitiveword;

import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * 只作为“敏感词渲染标记”的文本节点：
 * 内容读取（text/visit/getString/序列化）一律返回原文，
 * 替换只在渲染/测量阶段进行（见 SensitiveVisual）。
 */
public class SensitiveWordLiteralContents implements PlainTextContents, SensitiveMarked {

    private final String text;
    private final boolean scanEnglish;
    private final boolean scanChinese;

    public SensitiveWordLiteralContents(PlainTextContents plainTextContents, boolean scanEnglish, boolean scanChinese) {
        this(plainTextContents.text(), scanEnglish, scanChinese);
    }

    public SensitiveWordLiteralContents(String text, boolean scanEnglish, boolean scanChinese) {
        this.text = text;
        this.scanEnglish = scanEnglish;
        this.scanChinese = scanChinese;
    }

    @Override
    public <T> Optional<T> visit(FormattedText.ContentConsumer<T> contentConsumer) {
        return contentConsumer.accept(this.text);
    }

    @Override
    public <T> Optional<T> visit(FormattedText.StyledContentConsumer<T> styledContentConsumer, Style style) {
        return styledContentConsumer.accept(style, this.text);
    }

    @Override
    public @NotNull String text() {
        return this.text;
    }

    public String getOriginalText() {
        return this.text;
    }

    @Override
    public boolean scanEnglish() {
        return this.scanEnglish;
    }

    @Override
    public boolean scanChinese() {
        return this.scanChinese;
    }

    @Override
    public String toString() {
        return "literal{" + this.text + "}";
    }
}
