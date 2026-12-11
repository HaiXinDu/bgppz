package com.wz.score.open;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.score.recharge.PartnerSignature;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 开放接口验签：appId + 时间戳 + Nonce + HMAC-SHA256，签名路径包含 query。
 * Nonce 在 Redis 中保留 5 分钟，与时间戳窗口一致，防止重放。
 */
@Service
public class OpenApiAuthService {

    private static final String NONCE_PREFIX = "wz:open:nonce:";
    private static final long MAX_SKEW_MS = 5 * 60 * 1000L;
    private static final int MAX_NONCE_LENGTH = 128;

    private final OpenApiProperties properties;
    private final StringRedisTemplate redisTemplate;

    public OpenApiAuthService(OpenApiProperties properties, StringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
    }

    public String verify(HttpServletRequest request, String rawBody, String appId,
                         String timestamp, String nonce, String signature) {
        if (!properties.isEnabled()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "开放充值接口未开启");
        }
        if (isBlank(appId) || isBlank(timestamp) || isBlank(nonce) || isBlank(signature)) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "缺少签名请求头");
        }
        if (nonce.length() > MAX_NONCE_LENGTH) {
            throw new BizException(ErrorCode.BAD_REQUEST, "Nonce 过长");
        }
        OpenApiProperties.App app = properties.app(appId);
        if (app == null || isBlank(app.getSecret())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "合作方不存在或未配置密钥");
        }

        long requestTime;
        try {
            requestTime = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "时间戳格式不正确");
        }
        long now = System.currentTimeMillis();
        if (requestTime < now - MAX_SKEW_MS || requestTime > now + MAX_SKEW_MS) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "时间戳已过期");
        }

        Boolean firstSeen = redisTemplate.opsForValue().setIfAbsent(
                NONCE_PREFIX + appId + ":" + nonce, "1", Duration.ofMinutes(5));
        if (!Boolean.TRUE.equals(firstSeen)) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "重复的签名随机串");
        }

        String path = request.getRequestURI();
        String query = request.getQueryString();
        if (query != null && !query.isBlank()) {
            path = path + "?" + query;
        }
        if (!PartnerSignature.verify(app.getSecret(), request.getMethod(), path, timestamp, nonce,
                rawBody == null ? "" : rawBody, signature)) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "签名校验失败");
        }
        return appId;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
