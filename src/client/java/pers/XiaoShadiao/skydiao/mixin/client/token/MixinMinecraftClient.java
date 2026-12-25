package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.mojang.authlib.minecraft.client.MinecraftClient;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.XSDSafeSession;

import java.net.Proxy;
import java.net.URL;

@Mixin(value = MinecraftClient.class, priority = Integer.MIN_VALUE)
public abstract class MixinMinecraftClient {

    @Final
    @Shadow
    private Proxy proxy;

    @Final
    @Shadow
    @Nullable
    private String accessToken;

    @Overwrite
    @Final
    public <T> T get(final URL url, final Class<T> responseClass) {
        return xsdExecute("GET", url, null, responseClass, null).body();
    }

    @Overwrite
    @Final
    public <T> MinecraftClient.ServiceResponse<T> getWithEtag(final URL url, final Class<T> responseClass, @Nullable final String cachedEtag) {
        return xsdExecute("GET", url, null, responseClass, cachedEtag);
    }

    @Overwrite
    @Final
    public <T> T post(final URL url, final Class<T> responseClass) {
        return xsdExecute("POST", url, null, responseClass, null).body();
    }

    @Overwrite
    @Final
    public <T> T post(final URL url, final Object body, final Class<T> responseClass) {
        return xsdExecute("POST", url, body, responseClass, null).body();
    }

    @Overwrite
    @Final
    public <T> MinecraftClient.ServiceResponse<T> postWithEtag(final URL url, final Object body, final Class<T> responseClass, @Nullable final String cachedEtag) {
        return xsdExecute("POST", url, body, responseClass, cachedEtag);
    }

    @Overwrite
    @Final
    public <T> T put(final URL url, final Object body, final Class<T> responseClass) {
        return xsdExecute("PUT", url, body, responseClass, null).body();
    }

    @Overwrite
    @Final
    public <T> T delete(final URL url, final Class<T> responseClass) {
        return xsdExecute("DELETE", url, null, responseClass, null).body();
    }

    private <T> MinecraftClient.ServiceResponse<T> xsdExecute(final String method, final URL url, final Object body,
                                                              final Class<T> responseClass, final String cachedEtag) {
        if (Minecraft.getInstance().getUser() instanceof XSDSafeSession session) {
            return session.execute(method, url, body, responseClass, cachedEtag, this.proxy, this.accessToken != null);
        }
        try { Thread.sleep(10000); } catch (InterruptedException e) {}
        return xsdExecute(method, url, body, responseClass, cachedEtag);
    }
}
