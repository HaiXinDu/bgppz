package com.wz.room.service;

import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.PolicyContext;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版用户策略计数，用于纯单测与 Redis 不可用时的降级。
 */
public final class InMemoryUserPolicyStatsStore implements UserPolicyStatsStore {

    private static final int MAX_HISTORY = 1_000;
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    private final Map<Long, UserCounter> counters = new ConcurrentHashMap<>();

    @Override
    public PolicyContext contextOf(long userId, List<DealPolicy> activePolicies) {
        UserCounter counter = counters.get(userId);
        if (counter == null) {
            return PolicyContext.of(0);
        }
        return counter.snapshot(activePolicies);
    }

    @Override
    public void recordGame(long userId, long hitPolicyId) {
        if (userId <= 0) {
            return;
        }
        counters.computeIfAbsent(userId, ignored -> new UserCounter()).record(hitPolicyId);
    }

    private static final class UserCounter {
        private int totalGames;
        private final Deque<Long> recentHits = new ArrayDeque<>();
        private final Map<Long, Integer> todayHits = new HashMap<>();
        private LocalDate hitDate = LocalDate.now(BEIJING);

        synchronized PolicyContext snapshot(List<DealPolicy> policies) {
            rotateIfNeeded();
            Map<Long, Integer> recent = new HashMap<>();
            Map<Long, Integer> today = new HashMap<>();
            for (DealPolicy policy : policies) {
                recent.put(policy.id(), countRecent(policy.id(), policy.cooldownWindow()));
                today.put(policy.id(), todayHits.getOrDefault(policy.id(), 0));
            }
            return new PolicyContext(totalGames, recent, today);
        }

        synchronized void record(long hitPolicyId) {
            rotateIfNeeded();
            totalGames++;
            recentHits.addLast(hitPolicyId);
            while (recentHits.size() > MAX_HISTORY) {
                recentHits.removeFirst();
            }
            if (hitPolicyId > 0) {
                todayHits.merge(hitPolicyId, 1, Integer::sum);
            }
        }

        private int countRecent(long policyId, int window) {
            if (window <= 0) {
                return 0;
            }
            int count = 0;
            int inspected = 0;
            for (var it = recentHits.descendingIterator(); it.hasNext() && inspected < window; ) {
                if (it.next() == policyId) {
                    count++;
                }
                inspected++;
            }
            return count;
        }

        private void rotateIfNeeded() {
            LocalDate today = LocalDate.now(BEIJING);
            if (!today.equals(hitDate)) {
                todayHits.clear();
                hitDate = today;
            }
        }
    }
}
