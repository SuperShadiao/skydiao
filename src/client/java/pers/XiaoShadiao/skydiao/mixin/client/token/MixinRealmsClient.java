package pers.XiaoShadiao.skydiao.mixin.client.token;

import com.mojang.logging.LogUtils;
import com.mojang.realmsclient.RealmsMainScreen;
import com.mojang.realmsclient.client.RealmsClient;
import com.mojang.realmsclient.client.RealmsError;
import com.mojang.realmsclient.client.Request;
import com.mojang.realmsclient.exception.RealmsHttpException;
import com.mojang.realmsclient.exception.RealmsServiceException;
import com.mojang.realmsclient.exception.RetryCallException;
import net.minecraft.SharedConstants;
import net.minecraft.WorldVersion;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.XSDSafeSession;

@Mixin(value = RealmsClient.class, priority = Integer.MIN_VALUE)
public class MixinRealmsClient {

    @Final
    @Shadow
    private String username;

    @Shadow
    private static final Logger LOGGER = LogUtils.getLogger();

    @Final @Overwrite
    private String execute(final Request<?> request) throws RealmsServiceException {
        // request.cookie("sid", this.sessionId);
        if (ToolList.mc.getUser() instanceof XSDSafeSession xsdSafeSession) {
            xsdSafeSession.applySidReq(request);
        }

        request.cookie("user", this.username);
        WorldVersion version = SharedConstants.getCurrentVersion();
        request.cookie("version", version.name());
        request.addVersionHeaders(version.id(), version.protocolVersion(), RealmsMainScreen.isSnapshot());

        try {
            int responseCode = request.responseCode();
            if (responseCode != 503 && responseCode != 277) {
                String responseText = request.text();
                if (responseCode >= 200 && responseCode < 300) {
                    return responseText;
                }

                if (responseCode == 401) {
                    String authenticationHeader = request.getHeader("WWW-Authenticate");
                    LOGGER.info("Could not authorize you against Realms server: {}", authenticationHeader);
                    throw new RealmsServiceException(new RealmsError.AuthenticationError(authenticationHeader));
                }

                String contentType = request.getHeader("Content-Type");
                if (contentType != null && contentType.startsWith("text/html")) {
                    throw new RealmsServiceException(RealmsError.CustomError.htmlPayload(responseCode, responseText));
                }

                RealmsError error = RealmsError.parse(responseCode, responseText);
                throw new RealmsServiceException(error);
            } else {
                int pauseTime = request.getRetryAfterHeader();
                throw new RetryCallException(pauseTime, responseCode);
            }
        } catch (RealmsHttpException e) {
            throw new RealmsServiceException(RealmsError.CustomError.connectivityError(e));
        }
    }

    @Final
    @Shadow
    public static RealmsClient.Environment ENVIRONMENT;

    @Overwrite @Final
    private static Request<?> frontendV2Request(final Request<?> request, final String accessToken) {
        if (ToolList.mc.getUser() instanceof XSDSafeSession xsdSafeSession) {
            xsdSafeSession.applyMojangAuthReq(request);
        }
        if (ENVIRONMENT == RealmsClient.Environment.LOCAL) {
            ((MixinRealmsRequestAccessor) request).getConnection().setRequestProperty("X-Realms-Platform", "Java");
        }

        return request;
    }

}
