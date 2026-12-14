package com.wz.lottery;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.score.game.rules.RoundRules;

import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LotteryEngineTest {
    @Test
    void appliesConfiguredRules() {
        var rules = RoundRules.builtIn(5).current("lottery", 1000);
        ((ObjectNode) rules.values().get("prizeMultipliers")).put("FIRST", 8);
        var numbers = List.of(1, 2, 3, 4, 5, 6);
        assertEquals(80, engine.evaluate(numbers, 1, numbers, 1, 10, rules).payoutAmount());
    }


    private final LotteryEngine engine = new LotteryEngine();

    @Test
    void validatesRedAndBlueBalls() {
        List<Integer> sorted = engine.validateAndNormalizeReds(List.of(33, 1, 14, 7, 28, 3));
        assertEquals(List.of(1, 3, 7, 14, 28, 33), sorted);
        assertEquals("01,03,07,14,28,33", engine.formatReds(sorted));
        assertEquals(sorted, engine.parseReds("01,03,07,14,28,33"));

        assertThrows(BizException.class, () -> engine.validateAndNormalizeReds(List.of(1, 2, 3, 4, 5)));
        assertThrows(BizException.class, () -> engine.validateAndNormalizeReds(List.of(1, 1, 3, 4, 5, 6)));
        assertThrows(BizException.class, () -> engine.validateAndNormalizeReds(List.of(0, 2, 3, 4, 5, 6)));
        assertThrows(BizException.class, () -> engine.validateAndNormalizeReds(List.of(1, 2, 3, 4, 5, 34)));

        assertEquals(16, engine.validateBlue(16));
        assertThrows(BizException.class, () -> engine.validateBlue(0));
        assertThrows(BizException.class, () -> engine.validateBlue(17));
    }

    @Test
    void drawWithSeedIsDeterministicAndUnique() {
        String seed = ProvableRandom.newServerSeed();
        LotteryEngine.DrawResult first = engine.drawWithSeed(seed, "20261208-001");
        LotteryEngine.DrawResult second = engine.drawWithSeed(seed, "20261208-001");

        assertEquals(first.redBalls(), second.redBalls());
        assertEquals(first.blueBall(), second.blueBall());
        assertEquals(6, new HashSet<>(first.redBalls()).size());
        assertTrue(first.redBalls().stream().allMatch(n -> n >= 1 && n <= 33));
        assertTrue(first.blueBall() >= 1 && first.blueBall() <= 16);
        assertTrue(ProvableRandom.verify(first.serverSeed(), first.seedCommit()));
    }

    @Test
    void evaluatesAllPrizeTiersAndAppliesMaxPayoutCap() {
        List<Integer> drawReds = List.of(2, 5, 11, 18, 25, 31);
        int drawBlue = 9;

        // 1st: 6+1 (10000x)
        var t1 = engine.evaluate(List.of(2, 5, 11, 18, 25, 31), 9, drawReds, drawBlue, 10, 500_000);
        assertEquals(1, t1.prizeLevel());
        assertEquals(100_000, t1.payoutAmount());

        // Capped payout
        var capped = engine.evaluate(List.of(2, 5, 11, 18, 25, 31), 9, drawReds, drawBlue, 100, 500_000);
        assertEquals(500_000, capped.payoutAmount());

        // 2nd: 6+0 (2000x)
        assertEquals(20_000, engine.evaluate(List.of(2, 5, 11, 18, 25, 31), 1, drawReds, drawBlue, 10, 500_000).payoutAmount());

        // 3rd: 5+1 (300x)
        assertEquals(3_000, engine.evaluate(List.of(2, 5, 11, 18, 25, 32), 9, drawReds, drawBlue, 10, 500_000).payoutAmount());

        // 4th: 5+0 or 4+1 (20x)
        assertEquals(200, engine.evaluate(List.of(2, 5, 11, 18, 25, 32), 1, drawReds, drawBlue, 10, 500_000).payoutAmount());
        assertEquals(200, engine.evaluate(List.of(2, 5, 11, 18, 26, 32), 9, drawReds, drawBlue, 10, 500_000).payoutAmount());

        // 5th: 4+0 or 3+1 (5x)
        assertEquals(50, engine.evaluate(List.of(2, 5, 11, 18, 26, 32), 1, drawReds, drawBlue, 10, 500_000).payoutAmount());
        assertEquals(50, engine.evaluate(List.of(2, 5, 11, 19, 26, 32), 9, drawReds, drawBlue, 10, 500_000).payoutAmount());

        // 6th: 0+1 (2x)
        assertEquals(20, engine.evaluate(List.of(1, 3, 4, 6, 7, 8), 9, drawReds, drawBlue, 10, 500_000).payoutAmount());

        // Miss: 2+0
        var miss = engine.evaluate(List.of(2, 5, 12, 19, 26, 32), 1, drawReds, drawBlue, 10, 500_000);
        assertEquals(0, miss.prizeLevel());
        assertEquals(0, miss.payoutAmount());
    }
}
