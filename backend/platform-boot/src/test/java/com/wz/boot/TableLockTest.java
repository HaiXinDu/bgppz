package com.wz.boot;

import com.wz.room.cluster.TableLock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 锁的看门狗行为需要真实 Redis 与真实时间，放在集成测试里验证。
 */
@SpringBootTest
class TableLockTest {

    private static final long TABLE_ID = 987_654_321L;

    @Autowired
    private TableLock tableLock;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    @DisplayName("持锁时间超过 TTL 仍不会被其他实例抢占，释放后可再次获取")
    void watchdogRenewsBeyondTtl() {
        String key = "wz:lock:table:" + TABLE_ID;
        AtomicBoolean stolen = new AtomicBoolean(true);

        tableLock.withLock(TABLE_ID, () -> {
            try {
                // TTL 是 5 秒，这里故意睡 7 秒，没有看门狗就会被抢走
                Thread.sleep(7_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(key, "intruder", Duration.ofSeconds(1));
            stolen.set(Boolean.TRUE.equals(acquired));
            return null;
        });

        assertThat(stolen).isFalse();

        Boolean afterRelease = redisTemplate.opsForValue()
                .setIfAbsent(key, "after-release", Duration.ofSeconds(1));
        assertThat(afterRelease).isTrue();
        redisTemplate.delete(key);
    }
}
