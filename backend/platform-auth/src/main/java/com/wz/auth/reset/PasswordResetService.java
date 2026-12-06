package com.wz.auth.reset;

import com.wz.auth.mail.MailService;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;

/**
 * 找回密码：向绑定邮箱发送 6 位验证码，10 分钟有效，同账号 60 秒内只能发送一次。
 * 验证码错误会累计次数，连续失败 5 次后验证码直接失效，避免被暴力枚举。
 */
@Service
public class PasswordResetService {

    private static final String CODE_PREFIX = "wz:reset:code:";
    private static final String COOLDOWN_PREFIX = "wz:reset:cd:";
    private static final String FAIL_PREFIX = "wz:reset:fail:";
    private static final String IP_PREFIX = "wz:reset:ip:";
    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final Duration COOLDOWN = Duration.ofSeconds(60);
    private static final int MAX_FAILURES = 5;
    private static final int IP_LIMIT = 20;
    private static final Duration IP_WINDOW = Duration.ofMinutes(10);

    private static final DefaultRedisScript<Long> VERIFY_SCRIPT = new DefaultRedisScript<>(
            "local code = redis.call('get', KEYS[1]); "
                    + "if not code then return -1 end; "
                    + "if code == ARGV[1] then "
                    + "  redis.call('del', KEYS[1]); redis.call('del', KEYS[2]); return 1 "
                    + "end; "
                    + "local fails = redis.call('incr', KEYS[2]); "
                    + "if fails == 1 then redis.call('pexpire', KEYS[2], ARGV[2]) end; "
                    + "if fails >= tonumber(ARGV[3]) then redis.call('del', KEYS[1]); return -2 end; "
                    + "return 0",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final MailService mailService;
    private final SecureRandom random = new SecureRandom();

    public PasswordResetService(StringRedisTemplate redisTemplate, MailService mailService) {
        this.redisTemplate = redisTemplate;
        this.mailService = mailService;
    }

    public void issue(String accountKey, String email) {
        Boolean first = redisTemplate.opsForValue()
                .setIfAbsent(COOLDOWN_PREFIX + accountKey, "1", COOLDOWN);
        if (!Boolean.TRUE.equals(first)) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "验证码已发送，请 60 秒后再试");
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        redisTemplate.opsForValue().set(CODE_PREFIX + accountKey, code, CODE_TTL);
        redisTemplate.delete(FAIL_PREFIX + accountKey);
        try {
            mailService.send(email, "拾光牌桌 · 重置密码验证码", html(code));
        } catch (RuntimeException e) {
            redisTemplate.delete(CODE_PREFIX + accountKey);
            throw e;
        }
    }

    public void verify(String accountKey, String code) {
        if (code == null || !code.matches("\\d{6}")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请输入 6 位数字验证码");
        }
        Long result = redisTemplate.execute(VERIFY_SCRIPT,
                List.of(CODE_PREFIX + accountKey, FAIL_PREFIX + accountKey),
                code, String.valueOf(CODE_TTL.toMillis()), String.valueOf(MAX_FAILURES));
        if (result == null || result == -1L) {
            throw new BizException(ErrorCode.BAD_REQUEST, "验证码已过期，请重新获取");
        }
        if (result == -2L) {
            throw new BizException(ErrorCode.BAD_REQUEST, "验证码错误次数过多，请重新获取");
        }
        if (result != 1L) {
            throw new BizException(ErrorCode.BAD_REQUEST, "验证码错误");
        }
    }

    /**
     * 按来源 IP 做一道粗粒度限流，避免公开接口被用来批量探测账号。
     */
    public void checkRequestAllowed(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        String key = IP_PREFIX + ip;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, IP_WINDOW);
        }
        if (count != null && count > IP_LIMIT) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试");
        }
    }

    public void clearCooldown(String accountKey) {
        redisTemplate.delete(COOLDOWN_PREFIX + accountKey);
        redisTemplate.delete(FAIL_PREFIX + accountKey);
    }

    private String html(String code) {
        return """
                <div style="font-family:-apple-system,'Segoe UI',sans-serif;background:#0b0f15;padding:32px">
                  <div style="max-width:420px;margin:0 auto;background:#141b24;border:1px solid #222b36;border-radius:14px;padding:28px">
                    <p style="margin:0 0 6px;color:#e6b566;font-size:12px;letter-spacing:2px">拾光牌桌</p>
                    <h2 style="margin:0 0 14px;color:#eef2f7;font-size:18px">重置密码验证码</h2>
                    <p style="margin:0 0 18px;color:#9fb0c2;font-size:13px;line-height:1.7">你正在重置账号密码，请在页面中输入下面的验证码。10 分钟内有效，请勿转发给他人。</p>
                    <div style="font-size:30px;letter-spacing:10px;color:#f3d49a;font-weight:700;background:#0d131b;border:1px dashed #3a4352;border-radius:10px;padding:16px;text-align:center">%s</div>
                    <p style="margin:18px 0 0;color:#6f7d8c;font-size:12px">如果这不是你本人的操作，请忽略本邮件，你的密码不会改变。</p>
                  </div>
                </div>
                """.formatted(code);
    }
}
