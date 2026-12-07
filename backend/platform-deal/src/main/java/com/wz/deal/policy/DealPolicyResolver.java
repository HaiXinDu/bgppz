package com.wz.deal.policy;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 策略解析。硬约束写在这里而不是交给配置：开关关闭、冷却未到、当日配额用尽都不会命中；
 * 命中候选后再按 hitRate（触发概率）决定本局是否实际执行换牌。
 */
public final class DealPolicyResolver {

    private final List<DealPolicy> policies;
    private final KillSwitch killSwitch;

    public DealPolicyResolver(List<DealPolicy> policies, KillSwitch killSwitch) {
        this.policies = List.copyOf(policies);
        this.killSwitch = killSwitch;
    }

    public Optional<DealPolicy> resolve(long userId, PolicyContext context) {
        Optional<DealPolicy> candidate = preview(userId, context);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        double rate = candidate.get().hitRate();
        if (rate >= 1.0 || ThreadLocalRandom.current().nextDouble() < rate) {
            return candidate;
        }
        return Optional.empty();
    }

    public Optional<DealPolicy> preview(long userId, PolicyContext context) {
        if (!killSwitch.enabled()) {
            return Optional.empty();
        }
        return policies.stream()
                .filter(DealPolicy::active)
                .filter(policy -> Double.isFinite(policy.hitRate())
                        && policy.hitRate() > 0 && policy.hitRate() <= 1.0)
                .filter(policy -> policy.cooldownWindow() > 0
                        && policy.cooldownMax() >= 0 && policy.cooldownMax() <= policy.cooldownWindow())
                .filter(policy -> policy.dailyQuota() >= 0)
                .filter(policy -> policy.maxSwaps() >= 0 && policy.maxSwaps() <= 17)
                .filter(policy -> policy.matchesUser(userId)
                        || policy.matchesNewbie(context.totalGames())
                        || policy.matchesAll())
                .filter(policy -> context.recentHits(policy.id()) < policy.cooldownMax())
                .filter(policy -> context.todayHits(policy.id()) < policy.dailyQuota())
                .filter(policy -> policy.targetWinrateMin() < policy.targetWinrateMax())
                .sorted(Comparator.comparingInt(DealPolicy::priority))
                .findFirst();
    }
}
