package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.mojang.realmsclient.client.Request;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.net.HttpURLConnection;

@Mixin(Request.class)
public interface MixinRealmsRequestAccessor {

    @Accessor("connection")
    public HttpURLConnection getConnection();

}
