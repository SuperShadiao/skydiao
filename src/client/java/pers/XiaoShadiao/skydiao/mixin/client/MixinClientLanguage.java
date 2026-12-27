package pers.XiaoShadiao.skydiao.mixin.client;

import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pers.XiaoShadiao.skydiao.utils.blivesensitiveword.SensitiveVisual;

import static pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager.translate;

@Mixin(ClientLanguage.class)
public class MixinClientLanguage {

    @Inject(at = @At("HEAD"), method = "getOrDefault", cancellable = true)
    private static void get(String string, String string2, CallbackInfoReturnable<String> cir) {
        String result = translate(string);
        if(result != string) {
            cir.setReturnValue(result);
        }
    }

    /**
     * 逻辑文本 -> 视觉序的唯一入口（MutableComponent.getVisualOrderText 会缓存结果），
     * 敏感词替换只在这里改“视觉文本”，Component 内容保持原文。
     */
    @Inject(at = @At("RETURN"), method = "getVisualOrder", cancellable = true)
    private void skydiao$sensitiveVisualOrder(FormattedText logicalOrderText, CallbackInfoReturnable<FormattedCharSequence> cir) {
        boolean[] flags = SensitiveVisual.flagsOf(logicalOrderText);
        if (flags != null) {
            cir.setReturnValue(SensitiveVisual.censor(cir.getReturnValue(), flags[0], flags[1]));
        }
    }

}
