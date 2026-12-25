package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.realmsclient.client.Request;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.RealmsTokenRequest;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.XSDSafeSession;

import java.net.HttpURLConnection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Mixin(Request.class)
public abstract class MixinRealmsRequest implements RealmsTokenRequest {

    @Shadow
    protected HttpURLConnection connection;

    @Shadow
    protected String url;

    @Unique
    private Map<String, String> xsdTokenHeaders;

    @Unique
    private boolean xsdSent;

    @Unique
    private XSDSafeSession.RealmsResponse xsdResponse;

    @Override
    public Map<String, String> xsdTokenHeaders() {
        if (xsdTokenHeaders == null) {
            xsdTokenHeaders = new LinkedHashMap<>();
        }
        return xsdTokenHeaders;
    }

    @Override
    public String xsdUrl() {
        return this.url;
    }

    @Override
    public HttpURLConnection xsdConnection() {
        return this.connection;
    }

    @Override
    public String xsdMethod() {
        Object self = (Object) this;
        if (self instanceof Request.Post) {
            return "POST";
        }
        if (self instanceof Request.Put) {
            return "PUT";
        }
        if (self instanceof Request.Delete) {
            return "DELETE";
        }
        return "GET";
    }

    @Override
    public String xsdBody() {
        Object self = (Object) this;
        if (self instanceof Request.Post p) {
            return ((MixinRealmsPostAccessor) p).xsdContent();
        }
        if (self instanceof Request.Put p) {
            return ((MixinRealmsPutAccessor) p).xsdContent();
        }
        return null;
    }

    @WrapMethod(method = "cookie(Ljava/lang/String;Ljava/lang/String;)V")
    private void xsdCookie(String name, String value, Operation<Void> original) {
        if ("sid".equalsIgnoreCase(name) && value != null && value.startsWith("token:")) {
            int last = value.lastIndexOf(':');
            if (last > 6 && last < value.length() - 1) {
                value = "token:{}:" + value.substring(last + 1);
                xsdTokenHeaders().put("Cookie", "{}");
            }
        }
        original.call(name, value);
    }

    @Overwrite
    @Final
    public int responseCode() {
        return xsdEnsure().status();
    }

    @Overwrite
    @Final
    public String text() {
        return xsdEnsure().body();
    }

    @Overwrite
    @Final
    public String getHeader(String key) {
        if (key == null) {
            return null;
        }
        return xsdEnsure().headers().get(key.toLowerCase(Locale.ROOT));
    }

    @Overwrite
    @Final
    public int getRetryAfterHeader() {
        String value = getHeader("Retry-After");
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Unique
    private XSDSafeSession.RealmsResponse xsdEnsure() {
        if (!xsdSent) {
            if (!(Minecraft.getInstance().getUser() instanceof XSDSafeSession session)) {
                throw new IllegalStateException("Service unavailable (Realms)");
            }
            xsdResponse = session.realmsExecute((Request<?>) (Object) this);
            xsdSent = true;
        }
        return xsdResponse;
    }
}
