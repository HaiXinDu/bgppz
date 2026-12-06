package com.wz.room.cluster;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 基于 Redis 的牌桌锁：SET NX PX 抢占，Lua 校验持有者后删除/续期。
 * 持锁期间由看门狗每 TTL/3 续期一次，长时间操作不会因 TTL 到期被其他实例抢占。
 */
@Component
public class RedisTableLock implements TableLock {

    private static final Logger log = LoggerFactory.getLogger(RedisTableLock.class);
    private static final String PREFIX = "wz:lock:table:";
    private static final Duration TTL = Duration.ofSeconds(5);
    private static final long RENEW_INTERVAL_MS = TTL.toMillis() / 3;
    private static final int MAX_RETRY = 60;
    private static final long RETRY_INTERVAL_MS = 10;

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);
    private static final DefaultRedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('pexpire', KEYS[1], ARGV[2]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ScheduledExecutorService watchdog = Executors.newScheduledThreadPool(1, runnable -> {
        Thread thread = new Thread(runnable, "table-lock-watchdog");
        thread.setDaemon(true);
        return thread;
    });

    public RedisTableLock(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public <T> T withLock(long tableId, Supplier<T> action) {
        String key = PREFIX + tableId;
        String token = UUID.randomUUID().toString();
        boolean acquired = false;

        for (int attempt = 0; attempt < MAX_RETRY && !acquired; attempt++) {
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(key, token, TTL);
            acquired = Boolean.TRUE.equals(ok);
            if (!acquired) {
                try {
                    Thread.sleep(RETRY_INTERVAL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (!acquired) {
            log.warn("获取牌桌锁超时 table={}", tableId);
            throw new BizException(ErrorCode.ILLEGAL_STATE, "牌桌繁忙，请稍后重试");
        }

        ScheduledFuture<?> renewal = watchdog.scheduleAtFixedRate(
                () -> renew(key, token, tableId), RENEW_INTERVAL_MS, RENEW_INTERVAL_MS, TimeUnit.MILLISECONDS);
        try {
            return action.get();
        } finally {
            renewal.cancel(false);
            release(key, token, tableId);
        }
    }

    private void renew(String key, String token, long tableId) {
        try {
            Long result = redisTemplate.execute(RENEW_SCRIPT, List.of(key), token,
                    String.valueOf(TTL.toMillis()));
            if (result == null || result == 0L) {
                log.warn("续期失败，锁可能已被他人持有 table={}", tableId);
            }
        } catch (RuntimeException e) {
            log.warn("锁续期异常 table={}: {}", tableId, e.getMessage());
        }
    }

    private void release(String key, String token, long tableId) {
        try {
            redisTemplate.execute(RELEASE_SCRIPT, List.of(key), token);
        } catch (RuntimeException e) {
            log.warn("释放牌桌锁失败 table={}: {}", tableId, e.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        watchdog.shutdownNow();
    }
}
