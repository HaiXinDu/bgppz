package com.wz.blackjack;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.score.game.rules.RoundRules;

import com.wz.common.crypto.ProvableRandom;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlackjackEngineTest {
    @Test
    void appliesConfiguredRules() {
        var rules = RoundRules.builtIn(5).current("blackjack", 1000);
        ((ObjectNode) rules.values()).put("dealerSoft17", "HIT").put("winReturn", 4)
                .put("blackjackProfitNumerator", 5);
        assertTrue(engine.shouldDealerHit(List.of("SA", "H6"), rules));
        assertFalse(engine.shouldDealerHit(List.of("SK", "H7"), rules));
        assertEquals(35, engine.resolveNatural(10, List.of("SA", "HK"), List.of("D7", "C8"), rules).payoutAmount());
        assertEquals(40, engine.resolveFinal(10, List.of("SK", "H9"), List.of("D7", "C10"), rules).payoutAmount());
    }


    private final BlackjackEngine engine = new BlackjackEngine();

    @Test
    void shuffleDeckHas52UniqueCardsAndIsDeterministic() {
        String seed = ProvableRandom.newServerSeed();
        List<String> deck1 = engine.shuffleDeck(seed);
        List<String> deck2 = engine.shuffleDeck(seed);

        assertEquals(52, deck1.size());
        assertEquals(52, new HashSet<>(deck1).size());
        assertEquals(deck1, deck2);
    }

    @Test
    void evaluatesSoftAcesHardTotalsAndBlackjack() {
        BlackjackEngine.HandEval soft17 = engine.evaluate(List.of("SA", "H6"));
        assertEquals(17, soft17.total());
        assertTrue(soft17.soft());
        assertFalse(soft17.blackjack());
        assertFalse(soft17.bust());

        BlackjackEngine.HandEval hard16 = engine.evaluate(List.of("SA", "H6", "D9"));
        assertEquals(16, hard16.total());
        assertFalse(hard16.soft());
        assertFalse(hard16.bust());

        BlackjackEngine.HandEval multiAce21 = engine.evaluate(List.of("SA", "DA", "C9"));
        assertEquals(21, multiAce21.total());
        assertFalse(multiAce21.blackjack());

        BlackjackEngine.HandEval natural = engine.evaluate(List.of("SA", "HK"));
        assertEquals(21, natural.total());
        assertTrue(natural.blackjack());

        BlackjackEngine.HandEval bust = engine.evaluate(List.of("D10", "C8", "S5"));
        assertEquals(23, bust.total());
        assertTrue(bust.bust());
    }

    @Test
    void followsS17DealerRule() {
        assertTrue(engine.shouldDealerHit(List.of("D10", "C6")));
        assertFalse(engine.shouldDealerHit(List.of("SA", "H6")));
        assertFalse(engine.shouldDealerHit(List.of("D10", "C7")));
    }

    @Test
    void resolvesNaturalsAndFinalOutcomes() {
        BlackjackEngine.OutcomeResult bj = engine.resolveNatural(100, List.of("SA", "HK"), List.of("D10", "C9"));
        assertNotNull(bj);
        assertEquals("BLACKJACK", bj.outcome());
        assertEquals(250, bj.payoutAmount());

        BlackjackEngine.OutcomeResult bothBj = engine.resolveNatural(100, List.of("SA", "HK"), List.of("DA", "SQ"));
        assertNotNull(bothBj);
        assertEquals("PUSH", bothBj.outcome());
        assertEquals(100, bothBj.payoutAmount());

        BlackjackEngine.OutcomeResult dealerBj = engine.resolveNatural(100, List.of("D10", "C9"), List.of("DA", "SQ"));
        assertNotNull(dealerBj);
        assertEquals("LOSE", dealerBj.outcome());
        assertEquals(0, dealerBj.payoutAmount());

        assertNull(engine.resolveNatural(100, List.of("D10", "C9"), List.of("S8", "H9")));

        assertEquals(new BlackjackEngine.OutcomeResult("BUST", 0),
                engine.resolveFinal(100, List.of("D10", "C8", "S5"), List.of("H10", "S7")));
        assertEquals(new BlackjackEngine.OutcomeResult("WIN", 200),
                engine.resolveFinal(100, List.of("D10", "C9"), List.of("H10", "S7", "C9")));
        assertEquals(new BlackjackEngine.OutcomeResult("PUSH", 100),
                engine.resolveFinal(100, List.of("D10", "C8"), List.of("H9", "S9")));
        assertEquals(new BlackjackEngine.OutcomeResult("LOSE", 0),
                engine.resolveFinal(100, List.of("D10", "C7"), List.of("H10", "S9")));
    }
}
