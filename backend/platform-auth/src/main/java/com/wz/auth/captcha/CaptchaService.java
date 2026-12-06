package com.wz.auth.captcha;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 一次性算术验证码。答案存 Redis，两分钟过期，校验时原子取出并删除，
 * 保证同一个验证码不能重复使用。
 *
 * 说明：算术题只能挡住最简单的脚本提交，生产环境应替换为图形/滑块验证码或第三方风控。
 */
@Service
public class CaptchaService {

    private static final String PREFIX = "wz:captcha:";
    private static final Duration TTL = Duration.ofMinutes(2);
    private static final DefaultRedisScript<String> TAKE_SCRIPT = new DefaultRedisScript<>(
            "local v = redis.call('get', KEYS[1]); if v then redis.call('del', KEYS[1]) end; return v",
            String.class);

    private final StringRedisTemplate redisTemplate;
    private final SecureRandom random = new SecureRandom();

    public CaptchaService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public Challenge create() {
        int left = 10 + random.nextInt(80);
        int right = 1 + random.nextInt(9);
        boolean plus = random.nextBoolean();
        int answer = plus ? left + right : left - right;
        String id = UUID.randomUUID().toString();
        redisTemplate.opsForValue().set(PREFIX + id, String.valueOf(answer), TTL);
        String question = left + (plus ? " + " : " - ") + right + " = ?";
        return new Challenge(id, question, TTL.toSeconds());
    }

    public void verify(String captchaId, Integer answer) {
        if (captchaId == null || captchaId.isBlank() || answer == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请先完成验证码");
        }
        String expected = redisTemplate.execute(TAKE_SCRIPT, List.of(PREFIX + captchaId));
        if (expected == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "验证码已过期，请刷新");
        }
        if (!expected.equals(String.valueOf(answer))) {
            throw new BizException(ErrorCode.BAD_REQUEST, "验证码错误");
        }
    }

    public record Challenge(String captchaId, String question, long expiresIn) {
    }
}
