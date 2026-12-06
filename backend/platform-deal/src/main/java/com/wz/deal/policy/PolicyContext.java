package com.wz.deal.policy;

import java.util.Map;

/**
 * 策略匹配所需的运行态数据，由调用方从存储层查出后传入，便于纯逻辑单测。
 */
public record PolicyContext(int totalGames, Map<Long, Integer> recentHits, Map<Long, Integer> todayHits) {

    public PolicyContext {
        if (totalGames < 0) {
            throw new IllegalArgumentException("totalGames 不能为负数");
        }
        recentHits = recentHits == null ? Map.of() : Map.copyOf(recentHits);
        todayHits = todayHits == null ? Map.of() : Map.copyOf(todayHits);
    }

    public static PolicyContext of(int totalGames) {
        return new PolicyContext(totalGames, Map.of(), Map.of());
    }

    public int recentHits(long policyId) {
        return recentHits.getOrDefault(policyId, 0);
    }

    public int todayHits(long policyId) {
        return todayHits.getOrDefault(policyId, 0);
    }
}
