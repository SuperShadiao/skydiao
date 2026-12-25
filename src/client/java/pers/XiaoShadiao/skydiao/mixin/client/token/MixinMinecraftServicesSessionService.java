package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.services.MinecraftServicesSessionService;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.XSDSafeSession;

import java.util.UUID;

@Mixin(value = MinecraftServicesSessionService.class, priority = Integer.MIN_VALUE)
public class MixinMinecraftServicesSessionService {

    @Overwrite @Final
    public void joinServer(UUID profileId, String authenticationToken, String serverId) throws AuthenticationException {
        if(ToolList.mc.getUser() instanceof XSDSafeSession xsdSafeSession) {
            xsdSafeSession.joinServer(serverId);
        }
    }

}
