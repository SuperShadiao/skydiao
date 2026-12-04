package pers.XiaoShadiao.skydiao.utils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 通用内容签名工具。
 * 把任意字符串内容绑定到 6 位数字签名上，接收方可以校验内容是否被篡改以及消息是否过期。
 */
public final class Sign {

    /** SkyDiao 客户端之间共享的签名密钥。 */
    private static final byte[] SECRET = "SkyDiao-Content-Sign-v1".getBytes(StandardCharsets.UTF_8);
    private static final String HMAC_ALGORITHM = "HmacSHA1";
    private static final long STEP_MILLIS = 30_000L;
    /** 允许前后各 2 个时间步的误差，即 ±60 秒，用来抵消网络延迟和系统时钟偏差。 */
    private static final int ALLOWED_STEPS = 2;
    private static final int MOD = 1_000_000;

    private Sign() {
    }

    /**
     * 生成 6 位数字签名，范围 000000 ~ 999999。
     */
    public static int gen(String content) {
        return code(content, System.currentTimeMillis() / STEP_MILLIS);
    }

    public static boolean verify(String content, int sign) {
        long currentStep = System.currentTimeMillis() / STEP_MILLIS;
        for (long step = currentStep - ALLOWED_STEPS; step <= currentStep + ALLOWED_STEPS; step++) {
            if (code(content, step) == sign) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把签名格式化成 6 位字符串，保留前导零。
     */
    public static String format(int sign) {
        return String.format(Locale.ROOT, "%06d", sign);
    }

    private static int code(String content, long timeStep) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(SECRET, HMAC_ALGORITHM));
            mac.update(content.getBytes(StandardCharsets.UTF_8));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(timeStep).array());

            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            return binary % MOD;
        } catch (Exception e) {
            return -1;
        }
    }
}
