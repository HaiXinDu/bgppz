package com.wz.deal.policy;

import com.wz.ddzz.hand.GameMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class DealPolicyResolverTest {

    private static DealPolicy policy(long id, String gameMode, double hitRate, int priority) {
        return new DealPolicy(id, "p-" + id, "ddzz", gameMode, "ALL", null,
                0.55, 0.70, hitRate, 4, 20, 1, 100, priority, true);
    }

    @Test
    @DisplayName("按玩法模式过滤策略：ALL 全模式生效，CLASSIC/NO_SHUFFLE 互斥")
    void filtersByGameMode() {
        DealPolicy classicOnly = policy(1L, DealPolicy.MODE_CLASSIC, 1.0, 20);
        DealPolicy noShuffleOnly = policy(2L, DealPolicy.MODE_NO_SHUFFLE, 1.0, 10);
        DealPolicy allModes = policy(3L, DealPolicy.MODE_ALL, 1.0, 30);

        DealPolicyResolver resolver = new DealPolicyResolver(
                List.of(classicOnly, noShuffleOnly, allModes), KillSwitch.alwaysOn());

        assertThat(resolver.resolve(101L, PolicyContext.of(0), GameMode.CLASSIC)).contains(classicOnly);
        assertThat(resolver.resolve(101L, PolicyContext.of(0), GameMode.NO_SHUFFLE)).contains(noShuffleOnly);
        assertThat(resolver.resolve(101L, PolicyContext.of(0), null)).contains(classicOnly);

        DealPolicyResolver onlyAll = new DealPolicyResolver(List.of(allModes), KillSwitch.alwaysOn());
        assertThat(onlyAll.resolve(101L, PolicyContext.of(0), GameMode.CLASSIC)).contains(allModes);
        assertThat(onlyAll.resolve(101L, PolicyContext.of(0), GameMode.NO_SHUFFLE)).contains(allModes);

        assertThat(DealPolicy.isSupportedGameMode("all")).isTrue();
        assertThat(DealPolicy.isSupportedGameMode(" CLASSIC ")).isTrue();
        assertThat(DealPolicy.isSupportedGameMode("no_shuffle")).isTrue();
        assertThat(DealPolicy.isSupportedGameMode("TURBO")).isFalse();
        assertThat(DealPolicy.isSupportedGameMode(null)).isFalse();
    }

    @Test
    @DisplayName("优先级数字越小越先匹配，同优先级按 id 升序")
    void sortsByPriorityAscendingThenId() {
        DealPolicy lowPriority = policy(1L, DealPolicy.MODE_ALL, 1.0, 50);
        DealPolicy highPriorityLargerId = policy(20L, DealPolicy.MODE_ALL, 1.0, 10);
        DealPolicy highPrioritySmallerId = policy(10L, DealPolicy.MODE_ALL, 1.0, 10);

        DealPolicyResolver resolver = new DealPolicyResolver(
                List.of(lowPriority, highPriorityLargerId, highPrioritySmallerId), KillSwitch.alwaysOn());

        assertThat(resolver.resolve(101L, PolicyContext.of(0), GameMode.CLASSIC))
                .contains(highPrioritySmallerId);
    }

    @Test
    @DisplayName("先过滤排序再抽样 hitRate，不符条件或低优先级策略不消耗 RNG")
    void evaluatesHitRateOnlyAfterFilteringAndSorting() {
        DealPolicy ineligibleMode = policy(1L, DealPolicy.MODE_NO_SHUFFLE, 0.5, 1);
        DealPolicy ineligibleQuota = new DealPolicy(2L, "quota", "ddzz", DealPolicy.MODE_ALL, "USER", "999",
                0.55, 0.70, 0.5, 4, 20, 1, 100, 2, true);
        DealPolicy winner = policy(3L, DealPolicy.MODE_CLASSIC, 0.5, 10);
        DealPolicy lowerPriority = policy(4L, DealPolicy.MODE_ALL, 0.5, 20);

        AtomicInteger rngCalls = new AtomicInteger();
        DealPolicyResolver resolver = new DealPolicyResolver(
                List.of(lowerPriority, ineligibleQuota, winner, ineligibleMode),
                KillSwitch.alwaysOn(),
                () -> {
                    rngCalls.incrementAndGet();
                    return 0.1;
                });

        assertThat(resolver.resolve(101L, PolicyContext.of(0), GameMode.CLASSIC)).contains(winner);
        assertThat(rngCalls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("高优先级 hitRate 未抽中时顺序回落到下一候选策略")
    void fallsThroughToNextCandidateWhenHitRateMisses() {
        DealPolicy first = policy(1L, DealPolicy.MODE_ALL, 0.5, 10);
        DealPolicy second = policy(2L, DealPolicy.MODE_ALL, 0.8, 20);
        DealPolicy guaranteed = policy(3L, DealPolicy.MODE_ALL, 1.0, 30);

        AtomicInteger rngCalls = new AtomicInteger();
        DealPolicyResolver resolver = new DealPolicyResolver(
                List.of(guaranteed, second, first),
                KillSwitch.alwaysOn(),
                () -> {
                    int call = rngCalls.incrementAndGet();
                    return call == 1 ? 0.9 : 0.3;
                });

        assertThat(resolver.resolve(101L, PolicyContext.of(0), GameMode.CLASSIC)).contains(second);
        assertThat(rngCalls.get()).isEqualTo(2);

        AtomicInteger zeroCalls = new AtomicInteger();
        DealPolicy topFull = policy(9L, DealPolicy.MODE_ALL, 1.0, 5);
        DealPolicyResolver skipRng = new DealPolicyResolver(
                List.of(first, topFull),
                KillSwitch.alwaysOn(),
                () -> {
                    zeroCalls.incrementAndGet();
                    return 0.9;
                });
        assertThat(skipRng.resolve(101L, PolicyContext.of(0), GameMode.CLASSIC)).contains(topFull);
        assertThat(zeroCalls.get()).isZero();
    }

    @Test
    @DisplayName("总开关关闭时直接返回空且不消耗 RNG")
    void killSwitchOffShortCircuitsBeforeRng() {
        DealPolicy policy = policy(1L, DealPolicy.MODE_ALL, 0.5, 1);
        AtomicInteger rngCalls = new AtomicInteger();
        DealPolicyResolver resolver = new DealPolicyResolver(
                List.of(policy),
                KillSwitch.alwaysOff(),
                () -> {
                    rngCalls.incrementAndGet();
                    return 0.0;
                });

        assertThat(resolver.resolve(101L, PolicyContext.of(0), GameMode.NO_SHUFFLE)).isEmpty();
        assertThat(rngCalls.get()).isZero();
    }
}
