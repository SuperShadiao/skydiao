package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.mojang.realmsclient.client.Request;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Request.Put.class)
public interface MixinRealmsPutAccessor {

    @Accessor("content")
    String xsdContent();
}
