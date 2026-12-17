package com.wz.mahjong;

import com.wz.common.crypto.ProvableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MahjongBotTest {

    @Test
    @DisplayName("向听数计算器精准识别胡牌、听牌（标准与七对）及一向听/两向听")
    void shantenMatchesExactHandStates() {
        // 标准胡牌 14 张：123W 456W 789T 234B 55B -> -1
        int[] win = counts("W1", "W2", "W3", "W4", "W5", "W6", "T7", "T8", "T9", "B2", "B3", "B4", "B5", "B5");
        assertThat(MahjongBot.shanten(win, 0)).isEqualTo(-1);

        // 标准听牌 13 张：123W 456W 789T 23B 55B -> 0
        int[] tenpai = counts("W1", "W2", "W3", "W4", "W5", "W6", "T7", "T8", "T9", "B2", "B3", "B5", "B5");
        assertThat(MahjongBot.shanten(tenpai, 0)).isEqualTo(0);

        // 七对听牌 13 张：6 对 + 1 单 -> 0
        int[] sevenPairsTenpai = counts("W1", "W1", "W3", "W3", "W9", "W9", "T2", "T2", "T5", "T5", "B7", "B7", "B9");
        assertThat(MahjongBot.shanten(sevenPairsTenpai, 0)).isEqualTo(0);

        // 标准一向听 13 张：123W 456W 23T 67T 55B 9B -> 1
        int[] oneShanten = counts("W1", "W2", "W3", "W4", "W5", "W6", "T2", "T3", "T6", "T7", "B5", "B5", "B9");
        assertThat(MahjongBot.shanten(oneShanten, 0)).isEqualTo(1);
    }

    @Test
    @DisplayName("困难难度结合可见弃牌统计自动规避 0 活张死听，优先切出活张听牌")
    void hardBotAvoidsDeadWaitAndChoosesLiveWait() {
        MahjongGameState state = customState(
                // 座位 0 手牌 14 张：123W 456W 789T 567B + B1 + B9 -> 切 B9 仅听 B1 单骑，切 B1 仅听 B9 单骑
                counts("W1", "W2", "W3", "W4", "W5", "W6", "T7", "T8", "T9", "B5", "B6", "B7", "B1", "B9"),
                40);
        // 弃牌池中已出现 3 张 B1（加上自己手里的 1 张共 4 张，听 B1 活张为 0），B9 一张未出（活张 3）
        addDiscards(state, 1, "B1", "B1");
        addDiscards(state, 2, "B1");

        MahjongBot.TurnDecision decision = MahjongBot.decideTurn(state, 0, "HARD", "NORMAL");
        assertThat(decision.action()).isEqualTo("DISCARD");
        // 应打掉 B1（保留 B9 单骑听 3 张活牌），而不是打掉 B9 去听 0 活张的 B1
        assertThat(decision.tile()).isEqualTo(MahjongTile.fromCode("B1"));
    }

    @Test
    @DisplayName("困难难度手握六对七对牌型时拒绝无意义的明碰，保护七对大番")
    void hardBotProtectsSevenPairsFromDestructivePong() {
        MahjongGameState state = customState(
                counts("W1", "W1", "W4", "W4", "W8", "W8", "T2", "T2", "T6", "T6", "B3", "B3", "B9"),
                46);
        setClaimContext(state, 1, "W1");

        String claim = MahjongBot.decideClaim(state, 0, Set.of("PONG", "PASS"), "HARD", "NORMAL");
        assertThat(claim).isEqualTo("PASS");
    }

    @Test
    @DisplayName("困难难度在 11 张同花色时主动清理异花色冲刺清一色，并在残局面对清一色副露时优先打现物防守")
    void hardBotSteersPureSuitAndDefendsLateGame() {
        // 1. 清一色方向：11 张万 + 2 张孤条/筒 + 1 张万 = 14 张
        MahjongGameState flushState = customState(
                counts("W1", "W2", "W3", "W4", "W5", "W6", "W7", "W8", "W9", "W2", "W5", "W8", "T4", "B6"),
                50);
        MahjongBot.TurnDecision flushDecision = MahjongBot.decideTurn(flushState, 0, "HARD", "NORMAL");
        assertThat(flushDecision.action()).isEqualTo("DISCARD");
        assertThat(MahjongTile.suitOf(flushDecision.tile())).isNotEqualTo(0);

        // 2. 晚巡防守：牌墙仅剩 14 张，座位 1 亮出 3 副万子副露且未舍万子；己方两向听，手里有绝安全现物 T9 与危险中张 W5
        MahjongGameState defenseState = customState(
                counts("T1", "T4", "T7", "T9", "B1", "B4", "B7", "B9", "W5", "W9", "T2", "B2", "T6", "B6"),
                14);
        addMelds(defenseState, 1,
                new MahjongMeld("PONG", MahjongTile.fromCode("W1"), 2),
                new MahjongMeld("PONG", MahjongTile.fromCode("W3"), 3),
                new MahjongMeld("PONG", MahjongTile.fromCode("W8"), 2));
        // 所有对手都打过 T9（三家现物）
        addDiscards(defenseState, 1, "T9", "B3", "T5");
        addDiscards(defenseState, 2, "T9", "B8");
        addDiscards(defenseState, 3, "T9", "B5");

        MahjongBot.TurnDecision defDecision = MahjongBot.decideTurn(defenseState, 0, "HARD", "CONSERVATIVE");
        assertThat(defDecision.action()).isEqualTo("DISCARD");
        assertThat(defDecision.tile()).isNotEqualTo(MahjongTile.fromCode("W5"));
        assertThat(MahjongTile.suitOf(defDecision.tile())).isNotEqualTo(0);
    }

    @Test
    @DisplayName("镜像四人基准测试：HARD 难度相对 EASY 与 NORMAL 均取得明显净分与胡牌优势")
    void hardOutperformsEasyAndNormalInMirroredBenchmark() {
        BenchmarkStats vsEasy = runMirroredMatch("HARD", "EASY", 100);
        System.out.printf("[Mahjong Benchmark] HARD vs EASY (%d hands): HARD wins=%d (dealIn=%d), EASY wins=%d (dealIn=%d), HARD netScore=%+d%n",
                vsEasy.hands, vsEasy.aWins, vsEasy.aDealIns, vsEasy.bWins, vsEasy.bDealIns, vsEasy.aNetScore);

        assertThat(vsEasy.aWins).isGreaterThan(vsEasy.bWins);
        assertThat(vsEasy.aNetScore).isPositive();

        BenchmarkStats vsNormal = runMirroredMatch("HARD", "NORMAL", 100);
        System.out.printf("[Mahjong Benchmark] HARD vs NORMAL (%d hands): HARD wins=%d (zimo=%d, dealIn=%d, totalPts=%d), NORMAL wins=%d (zimo=%d, dealIn=%d, totalPts=%d), HARD netScore=%+d%n",
                vsNormal.hands, vsNormal.aWins, vsNormal.aZimos, vsNormal.aDealIns, vsNormal.aTotalPts,
                vsNormal.bWins, vsNormal.bZimos, vsNormal.bDealIns, vsNormal.bTotalPts, vsNormal.aNetScore);

        assertThat(vsNormal.aNetScore).isPositive();
    }

    private record BenchmarkStats(int hands, int aWins, int bWins, int aZimos, int bZimos,
                                  int aDealIns, int bDealIns, int aTotalPts, int bTotalPts, int aNetScore) {
    }

    private static BenchmarkStats runMirroredMatch(String levelA, String levelB, int wallCount) {
        int aWins = 0, bWins = 0, aZimos = 0, bZimos = 0, aDealIns = 0, bDealIns = 0, aTotalPts = 0, bTotalPts = 0, aNetScore = 0;
        for (int i = 1; i <= wallCount; i++) {
            String seed = String.format("%064x", i * 7919L + levelA.hashCode() * 31L + levelB.hashCode());
            int dealer = i % 4;

            // 镜像 1：座位 0,2 用 A，座位 1,3 用 B
            MahjongGameState g1 = simulateWall(i * 2L, dealer, seed,
                    new String[]{levelA, levelB, levelA, levelB});
            // 镜像 2：同副牌墙互换阵营，座位 0,2 用 B，座位 1,3 用 A
            MahjongGameState g2 = simulateWall(i * 2L + 1, dealer, seed,
                    new String[]{levelB, levelA, levelB, levelA});

            int[] d1 = g1.deltas();
            aNetScore += d1[0] + d1[2];
            if (g1.winnerSeat() != null) {
                int ws = g1.winnerSeat();
                if (ws % 2 == 0) {
                    aWins++;
                    aTotalPts += d1[ws];
                    if ("ZIMO".equals(g1.winType())) aZimos++;
                } else {
                    bWins++;
                    bTotalPts += d1[ws];
                    if ("ZIMO".equals(g1.winType())) bZimos++;
                }
            }
            if (g1.loserSeat() != null) {
                if (g1.loserSeat() % 2 == 0) aDealIns++;
                else bDealIns++;
            }

            int[] d2 = g2.deltas();
            aNetScore += d2[1] + d2[3];
            if (g2.winnerSeat() != null) {
                int ws = g2.winnerSeat();
                if (ws % 2 == 1) {
                    aWins++;
                    aTotalPts += d2[ws];
                    if ("ZIMO".equals(g2.winType())) aZimos++;
                } else {
                    bWins++;
                    bTotalPts += d2[ws];
                    if ("ZIMO".equals(g2.winType())) bZimos++;
                }
            }
            if (g2.loserSeat() != null) {
                if (g2.loserSeat() % 2 == 1) aDealIns++;
                else bDealIns++;
            }
        }
        return new BenchmarkStats(wallCount * 2, aWins, bWins, aZimos, bZimos, aDealIns, bDealIns, aTotalPts, bTotalPts, aNetScore);
    }

    private static MahjongGameState simulateWall(long matchId, int dealer, String seed, String[] levels) {
        long now = 1_000_000L;
        MahjongGameState state = MahjongGameState.deal(matchId, 1, 1, 1000, dealer, seed, now);
        int guard = 0;
        while (!"SETTLED".equals(state.phase()) && guard++ < 400) {
            if ("CLAIMING".equals(state.phase())) {
                for (Integer seatNo : List.copyOf(state.pendingSeats())) {
                    String action = MahjongBot.decideClaim(
                            state, seatNo, state.pendingActionsOf(seatNo), levels[seatNo], "NORMAL");
                    state.submitClaim(seatNo, action, now);
                    if (!"CLAIMING".equals(state.phase())) {
                        break;
                    }
                }
            } else {
                int seatNo = state.currentSeat();
                MahjongBot.TurnDecision decision = MahjongBot.decideTurn(state, seatNo, levels[seatNo], "NORMAL");
                switch (decision.action()) {
                    case "ZIMO" -> state.zimo(seatNo, now);
                    case "KONG" -> state.turnKong(seatNo, decision.tile(), now);
                    default -> state.discard(seatNo, decision.tile(), now);
                }
            }
        }
        assertThat(state.phase()).isEqualTo("SETTLED");
        return state;
    }

    private static int[] counts(String... codes) {
        int[] c = new int[MahjongTile.TYPE_COUNT];
        for (String code : codes) {
            c[MahjongTile.fromCode(code)]++;
        }
        return c;
    }

    private static MahjongGameState customState(int[] seat0Hand, int wallRemaining) {
        MahjongGameState state = MahjongGameState.deal(
                9001L, 1, 1, 1000, 0, "ab".repeat(32), 1000L);
        int[][] hands = (int[][]) ReflectionTestUtils.getField(state, "hands");
        Arrays.fill(hands[0], 0);
        System.arraycopy(seat0Hand, 0, hands[0], 0, MahjongTile.TYPE_COUNT);
        ReflectionTestUtils.setField(state, "currentSeat", 0);
        ReflectionTestUtils.setField(state, "phase", "PLAYING");
        ReflectionTestUtils.setField(state, "lastDrawnTile", null);
        ReflectionTestUtils.setField(state, "wallPos", MahjongTile.DECK_SIZE - wallRemaining);
        return state;
    }

    @SuppressWarnings("unchecked")
    private static void addDiscards(MahjongGameState state, int seat, String... codes) {
        List<List<Integer>> discards = (List<List<Integer>>) ReflectionTestUtils.getField(state, "discards");
        for (String code : codes) {
            discards.get(seat).add(MahjongTile.fromCode(code));
        }
    }

    @SuppressWarnings("unchecked")
    private static void addMelds(MahjongGameState state, int seat, MahjongMeld... meldsToAdd) {
        List<List<MahjongMeld>> melds = (List<List<MahjongMeld>>) ReflectionTestUtils.getField(state, "melds");
        melds.get(seat).addAll(List.of(meldsToAdd));
    }

    private static void setClaimContext(MahjongGameState state, int fromSeat, String tileCode) {
        ReflectionTestUtils.setField(state, "phase", "CLAIMING");
        ReflectionTestUtils.setField(state, "lastDiscardSeat", fromSeat);
        ReflectionTestUtils.setField(state, "lastDiscardTile", MahjongTile.fromCode(tileCode));
    }
}
