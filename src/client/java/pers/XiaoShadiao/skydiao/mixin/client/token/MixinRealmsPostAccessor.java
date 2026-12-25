package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.mojang.realmsclient.client.Request;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Request.Post.class)
public interface MixinRealmsPostAccessor {

    @Accessor("content")
    String xsdContent();
}
