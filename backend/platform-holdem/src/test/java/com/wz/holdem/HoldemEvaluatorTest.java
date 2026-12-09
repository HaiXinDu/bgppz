package com.wz.holdem;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HoldemEvaluatorTest {

    private final HoldemEvaluator evaluator = new HoldemEvaluator();

    @Test
    void ranksAllTenCategoriesInStrictOrder() {
        var royal = evaluator.evaluateFive(List.of("S10", "SJ", "SQ", "SK", "SA"));
        var sf = evaluator.evaluateFive(List.of("H5", "H6", "H7", "H8", "H9"));
        var quads = evaluator.evaluateFive(List.of("SA", "HA", "DA", "CA", "S2"));
        var fullHouse = evaluator.evaluateFive(List.of("SK", "HK", "DK", "C3", "S3"));
        var flush = evaluator.evaluateFive(List.of("D2", "D5", "D9", "DJ", "DA"));
        var straight = evaluator.evaluateFive(List.of("S6", "H7", "D8", "C9", "S10"));
        var trips = evaluator.evaluateFive(List.of("SQ", "HQ", "DQ", "C9", "S2"));
        var twoPair = evaluator.evaluateFive(List.of("SJ", "HJ", "D4", "C4", "SA"));
        var onePair = evaluator.evaluateFive(List.of("S10", "H10", "D8", "C5", "S2"));
        var highCard = evaluator.evaluateFive(List.of("SA", "HK", "D9", "C5", "S2"));

        assertEquals(HoldemEvaluator.HandCategory.ROYAL_FLUSH, royal.category());
        assertEquals(HoldemEvaluator.HandCategory.STRAIGHT_FLUSH, sf.category());
        assertEquals(HoldemEvaluator.HandCategory.FOUR_OF_A_KIND, quads.category());
        assertEquals(HoldemEvaluator.HandCategory.FULL_HOUSE, fullHouse.category());
        assertEquals(HoldemEvaluator.HandCategory.FLUSH, flush.category());
        assertEquals(HoldemEvaluator.HandCategory.STRAIGHT, straight.category());
        assertEquals(HoldemEvaluator.HandCategory.THREE_OF_A_KIND, trips.category());
        assertEquals(HoldemEvaluator.HandCategory.TWO_PAIR, twoPair.category());
        assertEquals(HoldemEvaluator.HandCategory.ONE_PAIR, onePair.category());
        assertEquals(HoldemEvaluator.HandCategory.HIGH_CARD, highCard.category());

        List<HoldemEvaluator.EvaluatedHand> ordered = List.of(
                royal, sf, quads, fullHouse, flush, straight, trips, twoPair, onePair, highCard);
        for (int i = 0; i < ordered.size() - 1; i++) {
            assertTrue(ordered.get(i).compareTo(ordered.get(i + 1)) > 0,
                    ordered.get(i).category() + " should beat " + ordered.get(i + 1).category());
        }
    }

    @Test
    void handlesWheelStraightSevenChooseFiveAndKickerTies() {
        var wheel = evaluator.evaluateFive(List.of("SA", "H2", "D3", "C4", "S5"));
        var sixHigh = evaluator.evaluateFive(List.of("S2", "H3", "D4", "C5", "S6"));
        assertEquals(HoldemEvaluator.HandCategory.STRAIGHT, wheel.category());
        assertEquals(List.of(5), wheel.tiebreakers());
        assertTrue(sixHigh.compareTo(wheel) > 0);

        // 7 cards: board has A-K-Q-J-2, hole has 10 + 3 same suit as board hearts -> Royal Flush
        var best = evaluator.evaluateBest(List.of("H10", "S3", "HA", "HK", "HQ", "HJ", "D2"));
        assertEquals(HoldemEvaluator.HandCategory.ROYAL_FLUSH, best.category());
        assertEquals(5, best.bestFive().size());

        // Kicker comparison & exact split tie
        var twoPairAceKicker = evaluator.evaluateFive(List.of("SK", "HK", "D5", "C5", "SA"));
        var twoPairQueenKicker = evaluator.evaluateFive(List.of("DK", "CK", "S5", "H5", "SQ"));
        assertTrue(twoPairAceKicker.compareTo(twoPairQueenKicker) > 0);

        var splitCopy = evaluator.evaluateFive(List.of("DK", "CK", "S5", "H5", "HA"));
        assertEquals(0, twoPairAceKicker.compareTo(splitCopy));
    }
}
