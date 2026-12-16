package com.wz.room.service;

import com.wz.common.cache.TtlCache;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.PolicyContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 MySQL 的用户维度策略统计，支持 15s 短缓存并在写入新局时即时失效。
 * 统计口令以北京时间（Asia/Shanghai）00:00 为日切界限。
 */
@Component
@Primary
public class JdbcUserPolicyStatsStore implements UserPolicyStatsStore {

    private static final Logger log = LoggerFactory.getLogger(JdbcUserPolicyStatsStore.class);
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final long CACHE_TTL_MS = 15_000L;
    private static final int CACHE_MAX_SIZE = 4_096;

    private final JdbcTemplate jdbcTemplate;
    private final TtlCache<Long, UserHistorySnapshot> cache;
    private final InMemoryUserPolicyStatsStore fallback = new InMemoryUserPolicyStatsStore();
    private final Clock clock;

    @Autowired
    public JdbcUserPolicyStatsStore(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, Clock.system(BEIJING));
    }

    public JdbcUserPolicyStatsStore(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.cache = new TtlCache<>(CACHE_TTL_MS, CACHE_MAX_SIZE);
        this.clock = clock == null ? Clock.system(BEIJING) : clock.withZone(BEIJING);
    }

    @Override
    public PolicyContext contextOf(long userId, List<DealPolicy> activePolicies) {
        if (userId <= 0) {
            return PolicyContext.of(0);
        }
        List<DealPolicy> policies = activePolicies == null ? List.of() : activePolicies;
        try {
            LocalDate bjToday = LocalDate.now(clock.withZone(BEIJING));
            int requestedWindow = Math.max(0, policies.stream()
                    .mapToInt(DealPolicy::cooldownWindow)
                    .max()
                    .orElse(0));

            UserHistorySnapshot snapshot = cache.get(userId,
                    () -> loadSnapshot(userId, bjToday, requestedWindow));
            if (!bjToday.equals(snapshot.bjDate()) || requestedWindow > snapshot.maxWindow()) {
                snapshot = loadSnapshot(userId, bjToday, requestedWindow);
                cache.put(userId, snapshot);
            }

            Map<Long, Integer> recent = new HashMap<>();
            Map<Long, Integer> today = new HashMap<>();
            List<Long> recentIds = snapshot.recentPolicyIds();
            for (DealPolicy policy : policies) {
                int limit = Math.min(Math.max(0, policy.cooldownWindow()), recentIds.size());
                int hits = 0;
                for (int i = 0; i < limit; i++) {
                    if (recentIds.get(i) == policy.id()) {
                        hits++;
                    }
                }
                recent.put(policy.id(), hits);
                today.put(policy.id(), snapshot.todayHits().getOrDefault(policy.id(), 0));
            }
            return new PolicyContext(snapshot.totalGames(), recent, today);
        } catch (RuntimeException e) {
            log.debug("读取 JDBC 用户策略计数失败 user={}: {}", userId, e.getMessage());
            return fallback.contextOf(userId, policies);
        }
    }

    @Override
    public void recordGame(long userId, long hitPolicyId) {
        if (userId <= 0) {
            return;
        }
        fallback.recordGame(userId, hitPolicyId);
        cache.invalidate(userId);
    }

    private UserHistorySnapshot loadSnapshot(long userId, LocalDate bjToday, int maxWindow) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM game_session WHERE user_id = ?",
                Integer.class, userId);
        int totalGames = count == null ? 0 : count;

        List<Long> recentPolicyIds = maxWindow > 0
                ? jdbcTemplate.query(
                        "SELECT CASE "
                                + "WHEN h.policy_id IS NOT NULL THEN "
                                + "CASE WHEN h.policy_target_seat IS NULL OR h.policy_target_seat = s.seat_no "
                                + "THEN h.policy_id ELSE NULL END "
                                + "ELSE s.deal_policy_id END AS effective_policy_id "
                                + "FROM game_session s "
                                + "LEFT JOIN game_hand h ON h.id = s.hand_id "
                                + "WHERE s.user_id = ? "
                                + "ORDER BY s.started_at DESC, s.id DESC "
                                + "LIMIT ?",
                        (rs, rowNum) -> {
                            long pid = rs.getLong("effective_policy_id");
                            return rs.wasNull() ? -1L : pid;
                        },
                        userId, maxWindow)
                : List.of();

        Timestamp bjDayStart = Timestamp.from(bjToday.atStartOfDay(BEIJING).toInstant());
        Map<Long, Integer> todayHits = new HashMap<>();
        jdbcTemplate.query(
                "SELECT COALESCE(h.policy_id, s.deal_policy_id) AS pid, COUNT(*) AS cnt "
                        + "FROM game_session s "
                        + "LEFT JOIN game_hand h ON h.id = s.hand_id "
                        + "WHERE s.user_id = ? "
                        + "AND s.started_at >= ? "
                        + "AND COALESCE(h.policy_id, s.deal_policy_id) IS NOT NULL "
                        + "AND (h.policy_id IS NULL OR h.policy_target_seat IS NULL OR h.policy_target_seat = s.seat_no) "
                        + "GROUP BY COALESCE(h.policy_id, s.deal_policy_id)",
                rs -> {
                    long pid = rs.getLong("pid");
                    if (!rs.wasNull()) {
                        todayHits.put(pid, rs.getInt("cnt"));
                    }
                },
                userId, bjDayStart);

        return new UserHistorySnapshot(bjToday, maxWindow, totalGames,
                List.copyOf(recentPolicyIds), Map.copyOf(todayHits));
    }

    private record UserHistorySnapshot(
            LocalDate bjDate,
            int maxWindow,
            int totalGames,
            List<Long> recentPolicyIds,
            Map<Long, Integer> todayHits) {
    }
}
