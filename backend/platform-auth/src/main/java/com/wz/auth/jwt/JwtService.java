package com.wz.auth.jwt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.auth.TokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 极简 HS256 JWT：header.payload.signature，签名用 HMAC-SHA256，比较用常量时间。
 */
@Service
public class JwtService implements TokenService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final String HEADER_B64 = ENCODER.encodeToString(
            "{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecretKeySpec keySpec;
    private final ThreadLocal<Mac> macLocal;
    private final long ttlMillis;

    public JwtService(@Value("${platform.auth.secret:}") String secret,
                      @Value("${platform.auth.ttl-hours:72}") long ttlHours,
                      Environment environment) {
        boolean devProfile = environment.acceptsProfiles(Profiles.of("dev", "test", "local"));
        if (secret == null || secret.isBlank()) {
            if (!devProfile) {
                throw new IllegalStateException(
                        "生产环境必须配置 platform.auth.secret（至少 32 字符的随机值）");
            }
            secret = "wz-dev-secret-change-me";
            log.warn("未配置 platform.auth.secret，使用开发默认密钥，生产环境禁止使用");
        }
        if (!devProfile && secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("platform.auth.secret 长度必须不少于 32 字节");
        }
        this.keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.macLocal = ThreadLocal.withInitial(() -> {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(this.keySpec);
                return mac;
            } catch (Exception e) {
                throw new IllegalStateException("初始化 JWT 签名器失败", e);
            }
        });
        this.ttlMillis = ttlHours * 3_600_000L;
    }

    @Override
    public String issue(long userId, String nickname, String role) {
        try {
            long nowMillis = System.currentTimeMillis();
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sub", String.valueOf(userId));
            claims.put("nick", nickname == null ? "" : nickname);
            claims.put("role", role == null ? "PLAYER" : role);
            claims.put("iat", nowMillis / 1000);
            claims.put("iatMs", nowMillis);
            claims.put("exp", (nowMillis + ttlMillis) / 1000);
            String payload = ENCODER.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = HEADER_B64 + "." + payload;
            return signingInput + "." + ENCODER.encodeToString(sign(signingInput));
        } catch (Exception e) {
            throw new IllegalStateException("签发令牌失败", e);
        }
    }

    @Override
    public Optional<Identity> verify(String token) {
        if (token == null) {
            return Optional.empty();
        }
        int dot1 = token.indexOf('.');
        if (dot1 <= 0) {
            return Optional.empty();
        }
        int dot2 = token.indexOf('.', dot1 + 1);
        if (dot2 <= dot1 + 1 || dot2 >= token.length() - 1 || token.indexOf('.', dot2 + 1) >= 0) {
            return Optional.empty();
        }
        String headerPart = token.substring(0, dot1);
        String payloadPart = token.substring(dot1 + 1, dot2);
        String sigPart = token.substring(dot2 + 1);

        byte[] expected = sign(token.substring(0, dot2));
        byte[] actual;
        try {
            actual = DECODER.decode(sigPart);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            return Optional.empty();
        }
        try {
            if (!HEADER_B64.equals(headerPart)) {
                @SuppressWarnings("unchecked")
                Map<String, Object> header = objectMapper.readValue(DECODER.decode(headerPart), Map.class);
                if (!"HS256".equals(header.get("alg"))) {
                    return Optional.empty();
                }
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> claims = objectMapper.readValue(DECODER.decode(payloadPart), Map.class);
            Object expObj = claims.get("exp");
            if (!(expObj instanceof Number expNum)) {
                return Optional.empty();
            }
            long exp = expNum.longValue();
            if (exp * 1000 < System.currentTimeMillis()) {
                return Optional.empty();
            }
            long userId = Long.parseLong(String.valueOf(claims.get("sub")));
            Object nickObj = claims.get("nick");
            String nickname = nickObj == null ? "" : String.valueOf(nickObj);
            Object roleObj = claims.get("role");
            String role = roleObj == null ? "PLAYER" : String.valueOf(roleObj);
            long issuedAtMillis = 0L;
            if (claims.get("iatMs") instanceof Number iatMs) {
                issuedAtMillis = iatMs.longValue();
            } else if (claims.get("iat") instanceof Number iatSec) {
                issuedAtMillis = iatSec.longValue() * 1000L;
            }
            return Optional.of(new Identity(userId, nickname, role, issuedAtMillis));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private byte[] sign(String input) {
        return macLocal.get().doFinal(input.getBytes(StandardCharsets.UTF_8));
    }
}
