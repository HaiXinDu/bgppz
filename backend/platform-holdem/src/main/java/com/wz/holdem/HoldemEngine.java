package com.wz.holdem;

import com.wz.common.crypto.ProvableRandom;

import java.util.ArrayList;
import java.util.List;

/**
 * 德州扑克发牌、街次推进与庄家 AI 跟注引擎。
 */
public class HoldemEngine {

    private static final int EQUITY_TRIALS = 200;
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

    /**
     * 庄家跟注决策：用种子派生的蒙特卡洛胜率对比底池赔率。
     * 跟注所需最低胜率 = callAmount / (potBefore + callAmount + callAmount)，
     * 只要胜率够就跟，不再使用固定牌力阈值，避免被“每街 2 倍加注”稳定剥削。
     */
    public boolean shouldDealerCall(String serverSeedHex,
                                    String street,
                                    List<String> deck,
                                    List<String> dealerCards,
                                    List<String> communityCards,
                                    int potBefore,
                                    int betAmount) {
        return shouldDealerCall(serverSeedHex, street, deck, dealerCards, communityCards, potBefore, betAmount, 0);
    }

    public boolean shouldDealerCall(String serverSeedHex, String street, List<String> deck,
                                    List<String> dealerCards, List<String> communityCards, int potBefore,
                                    int betAmount, int offsetBps) {
        if (betAmount <= 0) {
            return true;
        }
        long potAfterCall = (long) potBefore + (long) betAmount * 2L;
        double requiredEquity = betAmount / (double) potAfterCall;
        return estimateEquity(serverSeedHex, street, deck, dealerCards, communityCards) + offsetBps / 10_000.0 >= requiredEquity;
    }

    /**
     * 蒙特卡洛胜率估算：对手底牌与后续公共牌都从未见牌中按 serverSeed 确定性抽取，
     * 因此结算后任何人可用 serverSeed 复现同一决策。
     */
    public double estimateEquity(String serverSeedHex, String street, List<String> deck,
                                 List<String> dealerCards, List<String> communityCards) {
        List<String> unseen = new ArrayList<>(deck.size());
        for (String card : deck) {
            if (!dealerCards.contains(card) && !communityCards.contains(card)) {
                unseen.add(card);
            }
        }
        int boardNeeded = 5 - communityCards.size();
        int wins = 0;
        int ties = 0;
        for (int trial = 0; trial < EQUITY_TRIALS; trial++) {
            List<String> pool = new ArrayList<>(unseen);
            String prefix = "holdem:eq:" + street + ":" + trial + ":";
            String opponentOne = drawAt(pool, 0, serverSeedHex, prefix + "o0");
            String opponentTwo = drawAt(pool, 1, serverSeedHex, prefix + "o1");
            List<String> board = new ArrayList<>(5);
            board.addAll(communityCards);
            for (int i = 0; i < boardNeeded; i++) {
                board.add(drawAt(pool, 2 + i, serverSeedHex, prefix + "b" + i));
            }
            List<String> dealerSeven = new ArrayList<>(7);
            dealerSeven.addAll(dealerCards);
            dealerSeven.addAll(board);
            List<String> opponentSeven = new ArrayList<>(7);
            opponentSeven.add(opponentOne);
            opponentSeven.add(opponentTwo);
            opponentSeven.addAll(board);
            int cmp = evaluator.evaluateBest(dealerSeven).compareTo(evaluator.evaluateBest(opponentSeven));
            if (cmp > 0) {
                wins++;
            } else if (cmp == 0) {
                ties++;
            }
        }
        return (wins + ties * 0.5d) / EQUITY_TRIALS;
    }

    private String drawAt(List<String> pool, int index, String serverSeedHex, String context) {
        int offset = ProvableRandom.nextInt(serverSeedHex, context, pool.size() - index);
        int pickedIndex = index + offset;
        String picked = pool.get(pickedIndex);
        pool.set(pickedIndex, pool.get(index));
        pool.set(index, picked);
        return picked;
    }
}
