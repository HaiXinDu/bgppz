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

    private static final ThreadLocal<MessageDigest> SHA256_LOCAL = ThreadLocal.withInitial(() -> {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    });

    private static final ThreadLocal<CachedMac> MAC_LOCAL = ThreadLocal.withInitial(CachedMac::new);

    private static final class CachedMac {
        final Mac mac;
        String lastSeedHex;

        CachedMac() {
            try {
                this.mac = Mac.getInstance("HmacSHA256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("HmacSHA256 不可用", e);
            }
        }

        byte[] derive(String serverSeedHex, String context) {
            try {
                if (!serverSeedHex.equals(lastSeedHex)) {
                    mac.init(new SecretKeySpec(HEX.parseHex(serverSeedHex), "HmacSHA256"));
                    lastSeedHex = serverSeedHex;
                }
                return mac.doFinal(context.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                lastSeedHex = null;
                throw new IllegalStateException("派生随机数失败", e);
            }
        }
    }

    /**
     * 针对同一种子的高频派生器：复用已初始化的 HMAC-SHA256 实例，避免循环内重复解码密钥与查表。
     * 非线程安全，限单次调用/单线程栈内使用。
     */
    public static final class Deriver {
        private final Mac mac;

        private Deriver(String serverSeedHex) {
            try {
                this.mac = Mac.getInstance("HmacSHA256");
                this.mac.init(new SecretKeySpec(HEX.parseHex(serverSeedHex), "HmacSHA256"));
            } catch (Exception e) {
                throw new IllegalStateException("初始化随机数派生器失败", e);
            }
        }

        public byte[] deriveBytes(String context) {
            return mac.doFinal(context.getBytes(StandardCharsets.UTF_8));
        }

        public int nextInt(String context, int bound) {
            if (bound <= 0) {
                throw new IllegalArgumentException("bound 必须大于 0");
            }
            byte[] bytes = mac.doFinal(context.getBytes(StandardCharsets.UTF_8));
            int raw = ((bytes[0] & 0xFF) << 24)
                    | ((bytes[1] & 0xFF) << 16)
                    | ((bytes[2] & 0xFF) << 8)
                    | (bytes[3] & 0xFF);
            return Integer.remainderUnsigned(raw, bound);
        }
    }

    public static Deriver deriver(String serverSeedHex) {
        return new Deriver(serverSeedHex);
    }

    private ProvableRandom() {
    }

    public static String newServerSeed() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }

    public static String commit(String serverSeedHex) {
        MessageDigest digest = SHA256_LOCAL.get();
        digest.reset();
        byte[] hash = digest.digest(HEX.parseHex(serverSeedHex));
        return HEX.formatHex(hash);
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
        return MAC_LOCAL.get().derive(serverSeedHex, context);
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
