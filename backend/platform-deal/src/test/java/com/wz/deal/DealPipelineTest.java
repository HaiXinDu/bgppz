package com.wz.deal;

import com.wz.ai.winrate.WinRateTable;
import com.wz.ai.winrate.WinRateTableLoader;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.hand.GameMode;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.DealPolicyResolver;
import com.wz.deal.policy.KillSwitch;
import com.wz.deal.policy.PolicyContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DealPipelineTest {

    private static DealPipeline pipeline() {
        WinRateTable table = WinRateTableLoader.fromClasspath();
        return new DealPipeline(table);
    }

    private static String seed(long index) {
        return CommitReveal.newServerSeed();
    }

    private static List<String> allCodes(DealResult result) {
        List<String> codes = new ArrayList<>();
        result.hands().forEach(hand -> hand.forEach(card -> codes.add(card.code())));
        result.bottom().forEach(card -> codes.add(card.code()));
        codes.sort(String::compareTo);
        return codes;
    }

    /**
     * 按座位还原整桌牌的分布。allCodes 只反映整副牌，比较牌局是否相同必须看分布。
     */
    private static List<List<String>> layout(DealResult result) {
        List<List<String>> seats = new ArrayList<>();
        for (List<Card> hand : result.hands()) {
            seats.add(hand.stream().map(Card::code).toList());
        }
        seats.add(result.bottom().stream().map(Card::code).toList());
        return seats;
    }

    @Test
    @DisplayName("同一 serverSeed 必须得到完全相同的牌局")
    void sameSeedSameDeal() {
        DealPipeline pipeline = pipeline();
        String serverSeed = CommitReveal.newServerSeed();

        DealResult first = pipeline.deal(DealRequest.plain(1001L, 3, serverSeed));
        DealResult second = pipeline.deal(DealRequest.plain(1001L, 3, serverSeed));

        assertThat(layout(first)).isEqualTo(layout(second));
        assertThat(first.serverSeedCommit()).isEqualTo(second.serverSeedCommit());
    }

    @Test
    @DisplayName("牌局完整性：54 张不重复，三家各 17 张，底牌 3 张")
    void deckIntegrity() {
        DealPipeline pipeline = pipeline();
        DealResult result = pipeline.deal(DealRequest.plain(2002L, 1, CommitReveal.newServerSeed()));

        assertThat(result.hands()).hasSize(3);
        result.hands().forEach(hand -> assertThat(hand).hasSize(17));
        assertThat(result.bottom()).hasSize(3);

        List<String> expected = Deck.full().stream().map(Card::code).sorted().toList();
        assertThat(allCodes(result)).isEqualTo(expected);
    }

    @Test
    @DisplayName("承诺可验证，篡改 seed 立即失败")
    void commitRevealVerifies() {
        String serverSeed = CommitReveal.newServerSeed();
        String commit = CommitReveal.commit(serverSeed);

        assertThat(CommitReveal.verify(serverSeed, commit)).isTrue();
        assertThat(CommitReveal.verify(CommitReveal.newServerSeed(), commit)).isFalse();
    }

    @Test
    @DisplayName("不同轮次派生不同牌局")
    void differentRoundDifferentDeal() {
        DealPipeline pipeline = pipeline();
        String serverSeed = CommitReveal.newServerSeed();

        DealResult first = pipeline.deal(DealRequest.plain(3003L, 1, serverSeed));
        DealResult second = pipeline.deal(DealRequest.plain(3003L, 2, serverSeed));

        assertThat(layout(first)).isNotEqualTo(layout(second));
    }

    @Test
    @DisplayName("置换不改变牌堆多重集与各家张数")
    void permutationPreservesMultiset() {
        DealPipeline pipeline = pipeline();
        DealPolicy policy = new DealPolicy(1L, "新手保护", "ddzz", "USER", "9001",
                0.62, 0.72, 6, 20, 1, 1000, 10, true);

        DealResult plain = pipeline.deal(DealRequest.plain(4004L, 5, CommitReveal.newServerSeed()));
        String serverSeed = CommitReveal.newServerSeed();
        DealResult manipulated = pipeline.deal(new DealRequest(4004L, 5, serverSeed, policy, 0));

        assertThat(allCodes(manipulated)).isEqualTo(Deck.full().stream().map(Card::code).sorted().toList());
        manipulated.hands().forEach(hand -> assertThat(hand).hasSize(17));
        assertThat(manipulated.bottom()).hasSize(3);
        assertThat(manipulated.hands()).doesNotContain(plain.hands().get(0));
    }

    @Test
    @DisplayName("命中策略后目标手牌期望胜率应提升")
    void permutationRaisesWinrate() {
        DealPipeline pipeline = pipeline();
        DealPolicy policy = new DealPolicy(2L, "强抬升", "ddzz", "USER", "9002",
                0.64, 0.80, 8, 20, 1, 1000, 10, true);

        int improved = 0;
        for (int index = 0; index < 40; index++) {
            String serverSeed = CommitReveal.newServerSeed();
            DealResult base = pipeline.deal(DealRequest.plain(5005L, index, serverSeed));
            double before = pipeline.expectedWinrate(base.hands().get(0));
            if (before > 0.45) {
                continue;
            }
            DealResult boosted = pipeline.deal(new DealRequest(5005L, index, serverSeed, policy, 0));
            double after = pipeline.expectedWinrate(boosted.hands().get(0));
            if (!boosted.swaps().isEmpty()) {
                assertThat(after).isGreaterThan(before);
                improved++;
            }
        }
        assertThat(improved).isPositive();
    }

    @Test
    @DisplayName("按 seed 与置换日志可以精确复盘")
    void replayReproducesDeal() {
        DealPipeline pipeline = pipeline();
        DealPolicy policy = new DealPolicy(3L, "复盘用例", "ddzz", "USER", "9003",
                0.60, 0.75, 6, 20, 1, 1000, 10, true);

        DealResult original = pipeline.deal(new DealRequest(6006L, 7, CommitReveal.newServerSeed(), policy, 1));
        DealResult replay = pipeline.replay(original.tableId(), original.roundNo(),
                original.serverSeed(), original.swaps());

        assertThat(layout(replay)).isEqualTo(layout(original));
        replay.hands().forEach(hand -> assertThat(hand).hasSize(17));
    }

    @Test
    @DisplayName("未命中策略时不做任何置换")
    void plainDealHasNoSwaps() {
        DealPipeline pipeline = pipeline();
        DealResult result = pipeline.deal(DealRequest.plain(7007L, 1, CommitReveal.newServerSeed()));

        assertThat(result.swaps()).isEmpty();
        assertThat(result.manipulated()).isFalse();
        assertThat(result.policyId()).isNull();
    }

    @Test
    @DisplayName("总开关关闭时任何策略都不生效")
    void killSwitchBlocksPolicies() {
        DealPolicy policy = new DealPolicy(4L, "应急关闭", "ddzz", "USER", "9004",
                0.60, 0.75, 4, 20, 1, 1000, 10, true);

        DealPolicyResolver off = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOff());
        assertThat(off.resolve(9004L, PolicyContext.of(0))).isEmpty();

        DealPolicyResolver on = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOn());
        assertThat(on.resolve(9004L, PolicyContext.of(0))).contains(policy);
    }

    @Test
    @DisplayName("冷却与每日配额是硬约束")
    void cooldownAndQuotaAreHardLimits() {
        DealPolicy policy = new DealPolicy(5L, "配额", "ddzz", "NEWBIE", "5",
                0.58, 0.70, 4, 20, 1, 10, 10, true);
        DealPolicyResolver resolver = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOn());

        assertThat(resolver.resolve(1L, PolicyContext.of(0))).isPresent();
        assertThat(resolver.resolve(1L, new PolicyContext(0, Map.of(5L, 1), Map.of()))).isEmpty();
        assertThat(resolver.resolve(1L, new PolicyContext(0, Map.of(), Map.of(5L, 10)))).isEmpty();
        assertThat(resolver.resolve(1L, PolicyContext.of(99))).isEmpty();
    }

    @Test
    @DisplayName("策略冷却窗口由上下文统计决定")
    void cooldownUsesContextWindowResult() {
        DealPolicy policy = new DealPolicy(7L, "窗口", "ddzz", "NEWBIE", "5",
                0.58, 0.70, 4, 2, 1, 10, 10, true);
        DealPolicyResolver resolver = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOn());

        assertThat(resolver.resolve(1L, new PolicyContext(0, Map.of(7L, 0), Map.of()))).isPresent();
        assertThat(resolver.resolve(1L, new PolicyContext(0, Map.of(7L, 1), Map.of()))).isEmpty();
    }

    @Test
    @DisplayName("停用的策略不参与匹配")
    void inactivePolicyIgnored() {
        DealPolicy policy = new DealPolicy(6L, "停用", "ddzz", "USER", "9005",
                0.58, 0.70, 4, 20, 1, 10, 10, false);
        DealPolicyResolver resolver = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOn());

        assertThat(resolver.resolve(9005L, PolicyContext.of(0))).isEmpty();
    }

    @Test
    @DisplayName("命中率与ALL目标生效，随机源未抽中时不干预")
    void hitRateAndAllTargetAreRespected() {
        DealPolicy policy = new DealPolicy(8L, "半概率", "ddzz", "ALL", null,
                0.55, 0.65, 0.5, 4, 20, 1, 1000, 10, true);
        assertThat(policy.hitRate()).isEqualTo(0.5);

        var never = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOn(), () -> 0.9);
        assertThat(never.resolve(123L, PolicyContext.of(0))).isEmpty();
        var always = new DealPolicyResolver(List.of(policy), KillSwitch.alwaysOn(), () -> 0.1);
        assertThat(always.resolve(123L, PolicyContext.of(0))).contains(policy);
    }

    @Test
    @DisplayName("千局发牌耗时应远低于一秒一局")
    void dealThroughput() {
        DealPipeline pipeline = pipeline();
        String serverSeed = CommitReveal.newServerSeed();

        long start = System.nanoTime();
        for (int index = 0; index < 1000; index++) {
            pipeline.deal(DealRequest.plain(8008L, index, serverSeed));
        }
        long costMillis = (System.nanoTime() - start) / 1_000_000;

        assertThat(costMillis).isLessThan(5_000L);
    }

    @Test
    @DisplayName("多线程并发发牌：6400 局无异常且吞吐达标")
    void concurrentDealThroughput() throws Exception {
        DealPipeline pipeline = pipeline();
        String serverSeed = CommitReveal.newServerSeed();
        int threads = 32;
        int perThread = 200;

        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch startGate = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger completed =
                new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<>();

        for (int thread = 0; thread < threads; thread++) {
            long baseTableId = 20_000L + thread * 1_000L;
            pool.submit(() -> {
                try {
                    startGate.await();
                    for (int index = 0; index < perThread; index++) {
                        DealResult result = pipeline.deal(
                                DealRequest.plain(baseTableId + index, index, serverSeed));
                        if (result.hands().size() != 3 || result.bottom().size() != 3) {
                            throw new IllegalStateException("发牌结果不完整");
                        }
                        completed.incrementAndGet();
                    }
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
        }

        long begin = System.nanoTime();
        startGate.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        long costMillis = (System.nanoTime() - begin) / 1_000_000;

        assertThat(failure.get()).isNull();
        assertThat(completed.get()).isEqualTo(threads * perThread);
        assertThat(costMillis).isLessThan(30_000L);
    }

    @Test
    @DisplayName("不洗牌模式：54张牌完整、确定性可复现、且与经典模式不同")
    void noShuffleIntegrityDeterminismAndDifference() {
        DealPipeline pipeline = pipeline();
        String serverSeed = CommitReveal.newServerSeed();

        DealResult noShuffle1 = pipeline.deal(DealRequest.plain(9001L, 1, serverSeed, GameMode.NO_SHUFFLE));
        DealResult noShuffle2 = pipeline.deal(DealRequest.plain(9001L, 1, serverSeed, GameMode.NO_SHUFFLE));
        DealResult classic = pipeline.deal(DealRequest.plain(9001L, 1, serverSeed, GameMode.CLASSIC));

        assertThat(noShuffle1.gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        assertThat(noShuffle1.hands()).hasSize(3);
        noShuffle1.hands().forEach(hand -> assertThat(hand).hasSize(17));
        assertThat(noShuffle1.bottom()).hasSize(3);
        assertThat(allCodes(noShuffle1)).isEqualTo(Deck.full().stream().map(Card::code).sorted().toList());

        assertThat(layout(noShuffle1)).isEqualTo(layout(noShuffle2));
        assertThat(layout(noShuffle1)).isNotEqualTo(layout(classic));
    }

    @Test
    @DisplayName("不洗牌模式：命中置换策略后按 NO_SHUFFLE 复盘完全一致")
    void noShuffleReplayWithPolicySwaps() {
        DealPipeline pipeline = pipeline();
        DealPolicy policy = new DealPolicy(11L, "不洗牌复盘", "ddzz", "USER", "9011",
                0.60, 0.78, 6, 20, 1, 1000, 10, true);

        DealResult original = pipeline.deal(new DealRequest(
                9002L, 3, CommitReveal.newServerSeed(), policy, 0, GameMode.NO_SHUFFLE));
        DealResult replayed = pipeline.replay(
                original.tableId(), original.roundNo(), original.serverSeed(),
                original.swaps(), GameMode.NO_SHUFFLE);

        assertThat(replayed.gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        assertThat(layout(replayed)).isEqualTo(layout(original));
        assertThat(allCodes(replayed)).isEqualTo(Deck.full().stream().map(Card::code).sorted().toList());
    }

    @Test
    @DisplayName("不洗牌模式：500 局统计平均炸弹数显著高于经典模式 2 倍以上")
    void noShuffleProducesMoreThanDoubleBombs() {
        DealPipeline pipeline = pipeline();
        int rounds = 500;
        long classicBombs = 0;
        long noShuffleBombs = 0;

        for (int i = 1; i <= rounds; i++) {
            String seed = CommitReveal.deckSeed("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f",
                    70000L, i) != null
                    ? java.util.HexFormat.of().formatHex(
                            CommitReveal.deckSeed("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f",
                                    70000L, i))
                    : CommitReveal.newServerSeed();
            DealResult c = pipeline.deal(DealRequest.plain(70000L, i, seed, GameMode.CLASSIC));
            DealResult n = pipeline.deal(DealRequest.plain(70000L, i, seed, GameMode.NO_SHUFFLE));
            classicBombs += countBombs(c);
            noShuffleBombs += countBombs(n);
        }

        double classicAvg = (double) classicBombs / rounds;
        double noShuffleAvg = (double) noShuffleBombs / rounds;
        System.out.printf("500-hand bomb stats: CLASSIC=%.3f (%d), NO_SHUFFLE=%.3f (%d)%n",
                classicAvg, classicBombs, noShuffleAvg, noShuffleBombs);
        assertThat(noShuffleAvg).isGreaterThan(classicAvg * 2.0);
    }

    @Test
    @DisplayName("不洗牌模式：Golden Vector 确定性校验与输出")
    void noShuffleGoldenVector() {
        DealPipeline pipeline = pipeline();
        String seed = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
        DealResult deal = pipeline.deal(DealRequest.plain(100001L, 1, seed, GameMode.NO_SHUFFLE));
        DealResult replayed = pipeline.replay(100001L, 1, seed, List.of(), GameMode.NO_SHUFFLE);

        List<List<String>> sortedHands = new ArrayList<>();
        for (List<Card> hand : deal.hands()) {
            sortedHands.add(hand.stream().sorted(Comparator.naturalOrder()).map(Card::code).toList());
        }
        List<String> sortedBottom = deal.bottom().stream()
                .sorted(Comparator.naturalOrder())
                .map(Card::code)
                .toList();

        assertThat(layout(replayed)).containsExactly(
                sortedHands.get(0), sortedHands.get(1), sortedHands.get(2), sortedBottom);
        assertThat(sortedHands.get(0)).containsExactly(
                "C4", "H4", "S4", "C5", "D5", "H5", "S5", "D6", "H6", "S6", "D7", "C8", "D9", "CK", "S2", "JB", "JR");
        assertThat(sortedHands.get(1)).containsExactly(
                "D4", "C6", "C7", "H7", "S7", "S8", "H10", "CJ", "DJ", "SJ", "CQ", "SQ", "DK", "HK", "SK", "CA", "SA");
        assertThat(sortedHands.get(2)).containsExactly(
                "C3", "D3", "H3", "S3", "D8", "C9", "H9", "S9", "D10", "S10", "HJ", "DQ", "DA", "HA", "C2", "D2", "H2");
        assertThat(sortedBottom).containsExactly("H8", "C10", "HQ");

        System.out.println("GOLDEN_VECTOR_HAND_0=" + sortedHands.get(0));
        System.out.println("GOLDEN_VECTOR_HAND_1=" + sortedHands.get(1));
        System.out.println("GOLDEN_VECTOR_HAND_2=" + sortedHands.get(2));
        System.out.println("GOLDEN_VECTOR_BOTTOM=" + sortedBottom);
    }

    private static int countBombs(DealResult result) {
        int bombs = 0;
        for (List<Card> hand : result.hands()) {
            int[] rankCounts = new int[Card.RANK_BIG_JOKER + 1];
            for (Card card : hand) {
                rankCounts[card.rank()]++;
            }
            for (int r = Card.CHAIN_MIN_RANK; r <= Card.RANK_TWO; r++) {
                if (rankCounts[r] == 4) {
                    bombs++;
                }
            }
            if (rankCounts[Card.RANK_SMALL_JOKER] == 1 && rankCounts[Card.RANK_BIG_JOKER] == 1) {
                bombs++;
            }
        }
        return bombs;
    }
}
