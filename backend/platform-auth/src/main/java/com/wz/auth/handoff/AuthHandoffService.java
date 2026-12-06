package com.wz.auth.handoff;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * 门户跳牌桌的一次性交接码。URL 中只出现短命、只能用一次的 code，
 * 不再把 JWT 暴露在浏览器历史和代理日志里。
 */
@Service
public class AuthHandoffService {

    private static final String PREFIX = "wz:auth:handoff:";
    private static final Duration TTL = Duration.ofSeconds(30);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DefaultRedisScript<String> CONSUME = new DefaultRedisScript<>(
            "local value = redis.call('get', KEYS[1]); "
                    + "if value then redis.call('del', KEYS[1]) end; "
                    + "return value",
            String.class);

    private final StringRedisTemplate redisTemplate;

    public AuthHandoffService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String issue(long userId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redisTemplate.opsForValue().set(PREFIX + code, String.valueOf(userId), TTL);
        return code;
    }

    public Optional<Long> consume(String code) {
        if (code == null || code.isBlank() || code.length() > 64) {
            return Optional.empty();
        }
        String value = redisTemplate.execute(CONSUME, List.of(PREFIX + code));
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(value));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    public long ttlSeconds() {
        return TTL.toSeconds();
    }
}
