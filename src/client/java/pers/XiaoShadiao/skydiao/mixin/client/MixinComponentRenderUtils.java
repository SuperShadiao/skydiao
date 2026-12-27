package pers.XiaoShadiao.skydiao.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.ComponentRenderUtils;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import pers.XiaoShadiao.skydiao.utils.blivesensitiveword.SensitiveVisual;

import java.util.List;

/**
 * 聊天分行会先把 Component 拍平成普通 FormattedText（标记丢失），所以要在入口先替换。
 */
@Mixin(ComponentRenderUtils.class)
public class MixinComponentRenderUtils {

    @WrapMethod(method = "wrapComponents")
    private static List<FormattedCharSequence> sensitive(FormattedText message, int maxWidth, Font font, Operation<List<FormattedCharSequence>> original) {
        return original.call(SensitiveVisual.censor(message), maxWidth, font);
    }
}
