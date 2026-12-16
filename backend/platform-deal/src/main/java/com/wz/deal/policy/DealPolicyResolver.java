package com.wz.deal.policy;

import com.wz.ddzz.hand.GameMode;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * 策略解析。硬约束写在这里而不是交给配置：开关关闭、冷却未到、当日配额用尽、命中率未抽中
 * 都不会命中。随机源可注入以便测试复现。
 */
public final class DealPolicyResolver {

    private final List<DealPolicy> policies;
    private final KillSwitch killSwitch;
    private final DoubleSupplier random;

    public DealPolicyResolver(List<DealPolicy> policies, KillSwitch killSwitch) {
        this(policies, killSwitch, ThreadLocalRandom.current()::nextDouble);
    }

    public DealPolicyResolver(List<DealPolicy> policies, KillSwitch killSwitch, DoubleSupplier random) {
        this.policies = List.copyOf(policies);
        this.killSwitch = killSwitch;
        this.random = random;
    }

    public Optional<DealPolicy> resolve(long userId, PolicyContext context) {
        return resolve(userId, context, GameMode.CLASSIC);
    }

    public Optional<DealPolicy> resolve(long userId, PolicyContext context, GameMode gameMode) {
        if (!killSwitch.enabled()) {
            return Optional.empty();
        }
        GameMode effectiveMode = gameMode == null ? GameMode.CLASSIC : gameMode;
        List<DealPolicy> candidates = policies.stream()
                .filter(DealPolicy::active)
                .filter(policy -> policy.matchesGameMode(effectiveMode))
                .filter(policy -> policy.cooldownWindow() > 0
                        && policy.cooldownMax() >= 0 && policy.cooldownMax() <= policy.cooldownWindow())
                .filter(policy -> policy.dailyQuota() >= 0)
                .filter(policy -> policy.maxSwaps() >= 0 && policy.maxSwaps() <= 17)
                .filter(policy -> policy.hitRate() >= 0.0 && policy.hitRate() <= 1.0)
                .filter(policy -> policy.matchesUser(userId) || policy.matchesNewbie(context.totalGames())
                        || policy.matchesAll())
                .filter(policy -> context.recentHits(policy.id()) < policy.cooldownMax())
                .filter(policy -> context.todayHits(policy.id()) < policy.dailyQuota())
                .filter(policy -> policy.targetWinrateMin() < policy.targetWinrateMax())
                .sorted(Comparator.comparingInt(DealPolicy::priority).thenComparingLong(DealPolicy::id))
                .toList();
        for (DealPolicy policy : candidates) {
            if (policy.hitRate() >= 1.0
                    || (policy.hitRate() > 0.0 && random.getAsDouble() < policy.hitRate())) {
                return Optional.of(policy);
            }
        }
        return Optional.empty();
    }
}
