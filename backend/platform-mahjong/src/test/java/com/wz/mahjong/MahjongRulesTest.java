package com.wz.mahjong;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MahjongRulesTest {

    @Test
    void detectsStandardSevenPairsAndNonWinningHands() {
        int[] normalWin = countsFrom("W1", "W2", "W3", "T4", "T5", "T6", "B7", "B8", "B9", "W5", "W5", "W5", "T9", "T9");
        assertTrue(MahjongRules.canWin(normalWin, List.of()));

        int[] sevenPairs = countsFrom("W1", "W1", "W3", "W3", "T5", "T5", "T8", "T8", "B2", "B2", "B4", "B4", "B9", "B9");
        assertTrue(MahjongRules.canWin(sevenPairs, List.of()));
        var spEval = MahjongRules.evaluateWin(sevenPairs, List.of(), true, false, 10, 100_000);
        assertTrue(spEval.fanNames().contains("七对"));
        assertTrue(spEval.fanNames().contains("自摸"));
        assertEquals(80, spEval.score());

        int[] nonWin = countsFrom("W1", "W2", "W4", "T4", "T5", "T6", "B7", "B8", "B9", "W5", "W5", "W5", "T9", "T9");
        assertFalse(MahjongRules.canWin(nonWin, List.of()));
    }

    @Test
    void computesPureSuitAllPongsAndTingTiles() {
        int[] purePong = countsFrom("W1", "W1", "W1", "W3", "W3", "W3", "W5", "W5", "W5", "W7", "W7");
        List<MahjongMeld> melds = List.of(new MahjongMeld("PONG", MahjongTile.fromCode("W9"), 1));
        assertTrue(MahjongRules.canWin(purePong, melds));
        var eval = MahjongRules.evaluateWin(purePong, melds, true, true, 10, 100_000);
        assertTrue(eval.fanNames().contains("碰碰胡"));
        assertTrue(eval.fanNames().contains("清一色"));
        assertTrue(eval.fanNames().contains("自摸"));
        assertTrue(eval.fanNames().contains("杠上开花"));

        // 13-tile hand waiting on T1 and T4
        int[] waiting13 = countsFrom("T2", "T3", "W1", "W2", "W3", "B4", "B5", "B6", "B7", "B8", "B9", "W9", "W9");
        List<Integer> ting = MahjongRules.tingTiles(waiting13, List.of());
        assertEquals(List.of(MahjongTile.fromCode("T1"), MahjongTile.fromCode("T4")), ting);
    }

    @Test
    void capsScoreAtMaxPayout() {
        int[] purePong = countsFrom("W1", "W1", "W1", "W2", "W2", "W2", "W4", "W4", "W4", "W6", "W6", "W6", "W8", "W8");
        var eval = MahjongRules.evaluateWin(purePong, List.of(), true, true, 5000, 10000);
        assertEquals(10000, eval.score());
    }

    private static int[] countsFrom(String... codes) {
        int[] counts = new int[MahjongTile.TYPE_COUNT];
        for (String code : codes) {
            counts[MahjongTile.fromCode(code)]++;
        }
        return counts;
    }
}
