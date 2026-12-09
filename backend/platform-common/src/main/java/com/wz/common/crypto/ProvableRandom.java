package com.wz.common.crypto;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 通用承诺-揭示公平随机数工具：
 * 先生成随机 serverSeed 并给出 SHA-256 commit，再用 HMAC-SHA256 按上下文派生确定性结果。
 */
public final class ProvableRandom {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private ProvableRandom() {
    }

    public static String newServerSeed() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }

    public static String commit(String serverSeedHex) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(HEX.parseHex(serverSeedHex));
            return HEX.formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    public static boolean verify(String serverSeedHex, String commitHex) {
        if (serverSeedHex == null || commitHex == null) {
            return false;
        }
        try {
            byte[] expected = commit(serverSeedHex).toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
            byte[] actual = commitHex.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(expected, actual);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static byte[] deriveBytes(String serverSeedHex, String context) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(HEX.parseHex(serverSeedHex), "HmacSHA256"));
            return mac.doFinal(context.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("派生随机数失败", e);
        }
    }

    public static int nextInt(String serverSeedHex, String context, int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound 必须大于 0");
        }
        byte[] bytes = deriveBytes(serverSeedHex, context);
        int raw = ((bytes[0] & 0xFF) << 24)
                | ((bytes[1] & 0xFF) << 16)
                | ((bytes[2] & 0xFF) << 8)
                | (bytes[3] & 0xFF);
        return Integer.remainderUnsigned(raw, bound);
    }
}
