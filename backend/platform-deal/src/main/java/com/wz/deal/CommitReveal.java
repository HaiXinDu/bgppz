package com.wz.deal;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * 承诺-揭示：开局公布 SHA-256(serverSeed)，结算后公布 serverSeed 供玩家自行验证。
 * 实际牌堆种子由 serverSeed 与牌桌轮次派生，保证同一局可精确复现。
 */
public final class CommitReveal {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private CommitReveal() {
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
            byte[] expected = commit(serverSeedHex).toLowerCase(java.util.Locale.ROOT)
                    .getBytes(StandardCharsets.UTF_8);
            byte[] actual = commitHex.trim().toLowerCase(java.util.Locale.ROOT)
                    .getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(expected, actual);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 用 HMAC 派生每局的牌堆种子，避免直接复用 serverSeed 导致不同局之间可关联。
     */
    public static byte[] deckSeed(String serverSeedHex, long tableId, int roundNo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(HEX.parseHex(serverSeedHex), "HmacSHA256"));
            String message = tableId + ":" + roundNo;
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("派生牌堆种子失败", e);
        }
    }
}
