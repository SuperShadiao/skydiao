package pers.XiaoShadiao.skydiao.mixin.client;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;

@Mixin(KeyboardHandler.class)
public class MixinKeyboardListenable {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    public void keyPress(long handle, int action, KeyEvent event, CallbackInfo ci) {
        boolean cancelled = CustomFabricEvents.KEYBOARD_PRESS.invoker().onKeyboardPress(handle, CustomFabricEvents.KeyboardAction.from(action), event);
        if (cancelled) {
            ci.cancel();
        }
    }

}
