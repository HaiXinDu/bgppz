package com.wz.score.recharge;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 合作方签名：bodyHash = SHA256_HEX(body)，
 * stringToSign = METHOD + "\n" + PATH + "\n" + timestamp + "\n" + nonce + "\n" + bodyHash，
 * signature = HMAC_SHA256_HEX(appSecret, stringToSign)。
 */
public final class PartnerSignature {

    private PartnerSignature() {
    }

    public static String sign(String secret, String method, String path, String timestamp,
                              String nonce, String body) {
        String bodyHash = sha256Hex(body == null ? "" : body);
        String stringToSign = method.toUpperCase() + "\n" + path + "\n" + timestamp
                + "\n" + nonce + "\n" + bodyHash;
        return hmacHex(secret, stringToSign);
    }

    public static boolean verify(String secret, String method, String path, String timestamp,
                                 String nonce, String body, String signature) {
        if (signature == null || signature.isBlank()) {
            return false;
        }
        String expected = sign(secret, method, path, timestamp, nonce, body);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 计算失败", e);
        }
    }

    private static String hmacHex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 签名失败", e);
        }
    }
}
