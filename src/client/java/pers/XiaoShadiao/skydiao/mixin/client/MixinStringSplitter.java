package pers.XiaoShadiao.skydiao.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import pers.XiaoShadiao.skydiao.utils.blivesensitiveword.SensitiveVisual;

import java.util.List;

/**
 * 测量/换行按“替换后的视觉文本”计算，保证居中、列宽、换行和实际绘制一致。
 */
@Mixin(StringSplitter.class)
public class MixinStringSplitter {

    @WrapMethod(method = "stringWidth(Lnet/minecraft/network/chat/FormattedText;)F")
    private float sensitiveWidth(FormattedText text, Operation<Float> original) {
        return original.call(SensitiveVisual.censor(text));
    }

    @WrapMethod(method = "splitLines(Lnet/minecraft/network/chat/FormattedText;ILnet/minecraft/network/chat/Style;)Ljava/util/List;")
    private List<FormattedText> sensitiveSplitLines(FormattedText text, int maxWidth, Style initialStyle, Operation<List<FormattedText>> original) {
        return original.call(SensitiveVisual.censor(text), maxWidth, initialStyle);
    }

    @WrapMethod(method = "headByWidth(Lnet/minecraft/network/chat/FormattedText;ILnet/minecraft/network/chat/Style;)Lnet/minecraft/network/chat/FormattedText;")
    private FormattedText sensitiveHeadByWidth(FormattedText text, int width, Style initialStyle, Operation<FormattedText> original) {
        return original.call(SensitiveVisual.censor(text), width, initialStyle);
    }
}
