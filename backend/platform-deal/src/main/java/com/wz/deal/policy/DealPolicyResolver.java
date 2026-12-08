package com.wz.deal.policy;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 策略解析。硬约束写在这里而不是交给配置：开关关闭、冷却未到、当日配额用尽都不会命中。
 */
public final class DealPolicyResolver {

    private final List<DealPolicy> policies;
    private final KillSwitch killSwitch;

    public DealPolicyResolver(List<DealPolicy> policies, KillSwitch killSwitch) {
        this.policies = List.copyOf(policies);
        this.killSwitch = killSwitch;
    }

    public Optional<DealPolicy> resolve(long userId, PolicyContext context) {
        if (!killSwitch.enabled()) {
            return Optional.empty();
        }
        return policies.stream()
                .filter(policy -> policy.active())
                .filter(policy -> policy.cooldownWindow() > 0
                        && policy.cooldownMax() >= 0 && policy.cooldownMax() <= policy.cooldownWindow())
                .filter(policy -> policy.dailyQuota() >= 0)
                .filter(policy -> policy.maxSwaps() >= 0 && policy.maxSwaps() <= 17)
                .filter(policy -> policy.matchesUser(userId) || policy.matchesNewbie(context.totalGames()))
                .filter(policy -> context.recentHits(policy.id()) < policy.cooldownMax())
                .filter(policy -> context.todayHits(policy.id()) < policy.dailyQuota())
                .filter(policy -> policy.targetWinrateMin() < policy.targetWinrateMax())
                .sorted(Comparator.comparingInt(DealPolicy::priority))
                .findFirst();
    }
}
