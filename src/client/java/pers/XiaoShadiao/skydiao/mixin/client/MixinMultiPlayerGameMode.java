package pers.XiaoShadiao.skydiao.mixin.client;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.playerinput.InputSimulator;

@Mixin(MultiPlayerGameMode.class)
public class MixinMultiPlayerGameMode {

    @Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
    public void preCheckReleaseUsingItem(Player player, CallbackInfo ci) {
        if(!ToolList.mc.player.isUsingItem()) {
            InputSimulator.cancelReleaseUsingItem(ci);
        }
    }

}
