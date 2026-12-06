package com.wz.auth.web;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 登录失败限流：同一账号 10 分钟内失败 5 次后锁定，避免暴力破解。
 */
@Service
public class LoginThrottle {

    private static final String PREFIX = "wz:login:fail:";
    private static final int MAX_FAILURES = 5;
    private static final Duration WINDOW = Duration.ofMinutes(10);

    private final StringRedisTemplate redisTemplate;

    public LoginThrottle(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void check(String account) {
        String value = redisTemplate.opsForValue().get(PREFIX + normalize(account));
        if (value != null && Integer.parseInt(value) >= MAX_FAILURES) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS,
                    "尝试次数过多，请 10 分钟后再试");
        }
    }

    public void recordFailure(String account) {
        String key = PREFIX + normalize(account);
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, WINDOW);
        }
    }

    public void clear(String account) {
        redisTemplate.delete(PREFIX + normalize(account));
    }

    private String normalize(String account) {
        return account == null ? "" : account.trim().toLowerCase();
    }
}
