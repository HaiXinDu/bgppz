package com.wz.holdem;

import com.wz.common.crypto.ProvableRandom;

import java.util.ArrayList;
import java.util.List;

/**
 * 德州扑克发牌、街次推进与庄家 AI 跟注引擎。
 */
public class HoldemEngine {

    private static final List<String> SUITS = List.of("S", "H", "D", "C");
    private static final List<String> RANKS = List.of(
            "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A");

    private final HoldemEvaluator evaluator = new HoldemEvaluator();

    public List<String> shuffleDeck(String serverSeedHex) {
        List<String> deck = new ArrayList<>(52);
        for (String suit : SUITS) {
            for (String rank : RANKS) {
                deck.add(suit + rank);
            }
        }
        for (int i = deck.size() - 1; i > 0; i--) {
            int j = ProvableRandom.nextInt(serverSeedHex, "holdem:" + i, i + 1);
            String tmp = deck.get(i);
            deck.set(i, deck.get(j));
            deck.set(j, tmp);
        }
        return List.copyOf(deck);
    }

    public HoldemEvaluator evaluator() {
        return evaluator;
    }

    public String nextStreet(String currentStreet) {
        return switch (currentStreet) {
            case "PREFLOP" -> "FLOP";
            case "FLOP" -> "TURN";
            case "TURN" -> "RIVER";
            case "RIVER" -> "SHOWDOWN";
            default -> "SHOWDOWN";
        };
    }

    public List<String> revealedCommunity(List<String> deck, String street) {
        return switch (street) {
            case "PREFLOP" -> List.of();
            case "FLOP" -> List.copyOf(deck.subList(4, 7));
            case "TURN" -> List.copyOf(deck.subList(4, 8));
            case "RIVER", "SHOWDOWN" -> List.copyOf(deck.subList(4, 9));
            default -> List.of();
        };
    }

    public boolean shouldDealerCall(String serverSeedHex,
                                    String street,
                                    List<String> dealerCards,
                                    List<String> communityCards,
                                    int multiplier) {
        int roll = ProvableRandom.nextInt(serverSeedHex, "holdem:ai:" + street, 100);
        if ("PREFLOP".equals(street) || communityCards.size() < 3) {
            int strength = evaluator.preflopStrength(dealerCards);
            int threshold = multiplier >= 2 ? 42 : 28;
            int bluffCallChance = multiplier >= 2 ? 25 : 40;
            return strength >= threshold || roll < bluffCallChance;
        }

        List<String> combined = new ArrayList<>(dealerCards.size() + communityCards.size());
        combined.addAll(dealerCards);
        combined.addAll(communityCards);
        HoldemEvaluator.EvaluatedHand hand = evaluator.evaluateBest(combined);

        if (hand.category().ordinal() >= HoldemEvaluator.HandCategory.TWO_PAIR.ordinal()) {
            return true;
        }
        if (hand.category() == HoldemEvaluator.HandCategory.ONE_PAIR) {
            if (multiplier == 1) {
                return true;
            }
            int pairRank = hand.tiebreakers().get(0);
            return pairRank >= 7 || roll < 65;
        }
        // 高牌时参考庄家最大底牌与听花潜力
        int maxHole = Math.max(evaluator.rankValue(dealerCards.get(0)), evaluator.rankValue(dealerCards.get(1)));
        boolean suited = evaluator.suitOf(dealerCards.get(0)) == evaluator.suitOf(dealerCards.get(1));
        int callChance = (maxHole >= 12 ? 32 : 16) + (suited ? 12 : 0) - (multiplier >= 2 ? 12 : 0);
        return roll < callChance;
    }
}
