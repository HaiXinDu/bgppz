package com.wz.boot.api;

import com.wz.common.api.ApiResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);
    private static final long CACHE_TTL_MS = 3_000L;

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private volatile CachedHealth cached;

    public HealthController(JdbcTemplate jdbcTemplate, StringRedisTemplate redisTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisTemplate = redisTemplate;
    }

    @GetMapping
    public ResponseEntity<ApiResult<Map<String, Object>>> health() {
        long now = System.currentTimeMillis();
        CachedHealth snapshot = cached;
        if (snapshot == null || now - snapshot.checkedAt > CACHE_TTL_MS) {
            synchronized (this) {
                snapshot = cached;
                if (snapshot == null || now - snapshot.checkedAt > CACHE_TTL_MS) {
                    snapshot = probe(now);
                    cached = snapshot;
                }
            }
        }
        Map<String, Object> body = new LinkedHashMap<>(snapshot.body);
        body.put("serverTime", now);
        HttpStatus status = snapshot.allUp ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(ApiResult.ok(body));
    }

    private CachedHealth probe(long now) {
        Map<String, Object> dependencies = new LinkedHashMap<>();
        dependencies.put("mysql", mysql());
        dependencies.put("redis", redis());
        boolean allUp = dependencies.values().stream().allMatch("UP"::equals);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("app", "wz-platform");
        body.put("status", allUp ? "UP" : "DEGRADED");
        body.put("dependencies", dependencies);
        return new CachedHealth(now, allUp, body);
    }

    private String mysql() {
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return "UP";
        } catch (Exception e) {
            log.warn("MySQL 健康检查失败: {}", e.getMessage());
            return "DOWN";
        }
    }

    private String redis() {
        try {
            String pong = redisTemplate.execute((RedisCallback<String>) connection -> connection.ping());
            return "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN";
        } catch (Exception e) {
            log.warn("Redis 健康检查失败: {}", e.getMessage());
            return "DOWN";
        }
    }

    private record CachedHealth(long checkedAt, boolean allUp, Map<String, Object> body) {
    }
}
