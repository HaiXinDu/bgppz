package com.wz.room.service;

import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.PolicyContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 Redis 的用户维度策略计数，确保换桌、重连、多实例下局数、冷却窗口和当日配额准确。
 */
@Component
@Primary
public class RedisUserPolicyStatsStore implements UserPolicyStatsStore {

    private static final Logger log = LoggerFactory.getLogger(RedisUserPolicyStatsStore.class);
    private static final String GAMES_PREFIX = "wz:policy:games:";
    private static final String RECENT_PREFIX = "wz:policy:recent:";
    private static final String DAY_PREFIX = "wz:policy:day:";
    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int MAX_HISTORY = 1_000;
    private static final Duration DAY_TTL = Duration.ofDays(3);

    private final StringRedisTemplate redisTemplate;
    private final InMemoryUserPolicyStatsStore fallback = new InMemoryUserPolicyStatsStore();

    public RedisUserPolicyStatsStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public PolicyContext contextOf(long userId, List<DealPolicy> activePolicies) {
        if (userId <= 0) {
            return PolicyContext.of(0);
        }
        try {
            String gamesVal = redisTemplate.opsForValue().get(GAMES_PREFIX + userId);
            int totalGames = gamesVal == null ? 0 : Integer.parseInt(gamesVal);

            int maxWindow = activePolicies.stream()
                    .mapToInt(DealPolicy::cooldownWindow)
                    .max()
                    .orElse(0);
            List<String> recentVals = maxWindow > 0
                    ? redisTemplate.opsForList().range(RECENT_PREFIX + userId, 0, maxWindow - 1L)
                    : List.of();
            Map<Object, Object> dayMap = redisTemplate.opsForHash().entries(dayKey(userId));

            Map<Long, Integer> recent = new HashMap<>();
            Map<Long, Integer> today = new HashMap<>();
            for (DealPolicy policy : activePolicies) {
                String pid = String.valueOf(policy.id());
                int hits = 0;
                if (recentVals != null) {
                    int limit = Math.min(policy.cooldownWindow(), recentVals.size());
                    for (int i = 0; i < limit; i++) {
                        if (pid.equals(recentVals.get(i))) {
                            hits++;
                        }
                    }
                }
                recent.put(policy.id(), hits);
                Object dayVal = dayMap.get(pid);
                today.put(policy.id(), dayVal == null ? 0 : Integer.parseInt(String.valueOf(dayVal)));
            }
            return new PolicyContext(totalGames, recent, today);
        } catch (RuntimeException e) {
            log.debug("读取 Redis 用户策略计数失败 user={}: {}", userId, e.getMessage());
            return fallback.contextOf(userId, activePolicies);
        }
    }

    @Override
    public void recordGame(long userId, long hitPolicyId) {
        if (userId <= 0) {
            return;
        }
        fallback.recordGame(userId, hitPolicyId);
        try {
            redisTemplate.opsForValue().increment(GAMES_PREFIX + userId);
            String recentKey = RECENT_PREFIX + userId;
            redisTemplate.opsForList().leftPush(recentKey, String.valueOf(hitPolicyId));
            redisTemplate.opsForList().trim(recentKey, 0, MAX_HISTORY - 1L);
            if (hitPolicyId > 0) {
                String dKey = dayKey(userId);
                redisTemplate.opsForHash().increment(dKey, String.valueOf(hitPolicyId), 1);
                redisTemplate.expire(dKey, DAY_TTL);
            }
        } catch (RuntimeException e) {
            log.debug("写入 Redis 用户策略计数失败 user={}: {}", userId, e.getMessage());
        }
    }

    private String dayKey(long userId) {
        String day = LocalDate.now(ZoneOffset.UTC).format(DAY_FMT);
        return DAY_PREFIX + day + ":" + userId;
    }
}
