package com.wz.slot;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.score.game.rules.RoundRules;

import com.wz.common.crypto.ProvableRandom;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlotEngineTest {
    @Test
    void appliesConfiguredRules() {
        var rules = RoundRules.builtIn(5).current("slot", 90);
        var weights = (ObjectNode) rules.values().get("weights");
        for (var symbol : SlotSymbol.values()) weights.put(symbol.name(), symbol == SlotSymbol.WILD ? 1 : 0);
        ((ObjectNode) rules.values().get("payout3")).put("WILD", 7);
        var engine = new SlotEngine(rules);
        assertEquals(70, engine.spinWithSeed("00".repeat(32), 10, 90).payoutAmount());
        assertEquals(700.0, engine.theoreticalRtp());
    }


    private final SlotEngine engine = new SlotEngine();

    @Test
    void sameSeedProducesDeterministicOutcomeAndVerifiesCommit() {
        String seed = ProvableRandom.newServerSeed();
        SlotEngine.SpinOutcome first = engine.spinWithSeed(seed, 50, 100_000);
        SlotEngine.SpinOutcome second = engine.spinWithSeed(seed, 50, 100_000);

        assertEquals(first.grid(), second.grid());
        assertEquals(first.payoutAmount(), second.payoutAmount());
        assertEquals(first.winLines(), second.winLines());
        assertTrue(ProvableRandom.verify(first.serverSeed(), first.seedCommit()));
    }

    @Test
    void evaluatesWildSubstitutionsAndCherryTwoMatchCorrectly() {
        SlotSymbol[][] matrix = {
                {SlotSymbol.WILD, SlotSymbol.WILD, SlotSymbol.SEVEN},
                {SlotSymbol.CHERRY, SlotSymbol.WILD, SlotSymbol.LEMON},
                {SlotSymbol.DIAMOND, SlotSymbol.BELL, SlotSymbol.CLOVER}
        };
        SlotEngine.SpinOutcome outcome = engine.evaluate(matrix, 50, 100_000,
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");

        // Line 1: WILD + WILD + SEVEN -> 3x SEVEN (250)
        // Line 2: CHERRY + WILD + LEMON -> 2-left CHERRY (2)
        // Line 3: no match
        // Line 4: WILD, WILD, CLOVER -> 3x CLOVER (45)
        // Line 5: DIAMOND, WILD, SEVEN -> no match
        assertEquals(3, outcome.winLines().size());
        assertEquals(250 + 2 + 45, outcome.totalMultiplier());
        assertEquals(10 * (250 + 2 + 45), outcome.payoutAmount());
    }

    @Test
    void payoutIsCappedAtMaxPayout() {
        SlotSymbol[][] matrix = {
                {SlotSymbol.WILD, SlotSymbol.WILD, SlotSymbol.WILD},
                {SlotSymbol.WILD, SlotSymbol.WILD, SlotSymbol.WILD},
                {SlotSymbol.WILD, SlotSymbol.WILD, SlotSymbol.WILD}
        };
        SlotEngine.SpinOutcome outcome = engine.evaluate(matrix, 500, 100_000,
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
        // Raw payout = 5 lines * 100 * 500 = 250,000, capped at 100,000
        assertEquals(100_000, outcome.payoutAmount());
    }

    @Test
    void empiricalRtpMatchesTheoreticalModel() {
        long totalBet = 0;
        long totalPayout = 0;
        int rounds = 50_000;
        int bet = 50;
        for (int i = 0; i < rounds; i++) {
            String seed = ProvableRandom.commit(String.format("%064x", i + 1));
            SlotEngine.SpinOutcome outcome = engine.spinWithSeed(seed, bet, 1_000_000);
            totalBet += bet;
            totalPayout += outcome.payoutAmount();
        }
        double rtp = (double) totalPayout / totalBet;
        assertTrue(rtp > 0.88 && rtp < 1.03, "Unexpected empirical RTP: " + rtp);
    }
}
