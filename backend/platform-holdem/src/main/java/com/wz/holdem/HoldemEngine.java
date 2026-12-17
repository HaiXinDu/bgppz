package com.wz.holdem;

import com.wz.common.crypto.ProvableRandom;

import java.util.ArrayList;
import java.util.HexFormat;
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

    private static List<String> orderedDeck() {
        List<String> deck = new ArrayList<>(52);
        for (String suit : SUITS) {
            for (String rank : RANKS) {
                deck.add(suit + rank);
            }
        }
        return deck;
    }

    public List<String> shuffleDeck(String serverSeedHex) {
        List<String> deck = orderedDeck();
        ProvableRandom.Deriver deriver = ProvableRandom.deriver(serverSeedHex);
        for (int i = deck.size() - 1; i > 0; i--) {
            int j = deriver.nextInt("holdem:" + i, i + 1);
            String tmp = deck.get(i);
            deck.set(i, deck.get(j));
            deck.set(j, tmp);
        }
        return List.copyOf(deck);
    }

    public HoldemEvaluator evaluator() {
        return evaluator;
    }

    /** 玩家视角。用局号固定抽样序列，不接触本局牌堆、发牌种子或未公开的牌。 */
    public double playerEquity(long handId, String street, List<String> playerCards, List<String> communityCards) {
        return estimateEquity(HexFormat.of().toHexDigits(handId), street, orderedDeck(), playerCards, communityCards);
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
        int d0 = HoldemEvaluator.encodeCard(dealerCards.get(0));
        int d1 = HoldemEvaluator.encodeCard(dealerCards.get(1));
        int knownBoard = communityCards.size();
        int[] board = new int[5];
        for (int i = 0; i < knownBoard; i++) {
            board[i] = HoldemEvaluator.encodeCard(communityCards.get(i));
        }

        int[] unseen = new int[deck.size()];
        int unseenLen = 0;
        for (String card : deck) {
            int code = HoldemEvaluator.encodeCard(card);
            if (code == d0 || code == d1) {
                continue;
            }
            boolean inBoard = false;
            for (int i = 0; i < knownBoard; i++) {
                if (board[i] == code) {
                    inBoard = true;
                    break;
                }
            }
            if (!inBoard) {
                unseen[unseenLen++] = code;
            }
        }

        int boardNeeded = 5 - knownBoard;
        int[] pool = new int[unseenLen];
        System.arraycopy(unseen, 0, pool, 0, unseenLen);
        int[] swappedIdx = new int[2 + boardNeeded];
        ProvableRandom.Deriver deriver = ProvableRandom.deriver(serverSeedHex);
        String streetPrefix = "holdem:eq:" + street + ":";

        int fixedDealerScore = boardNeeded == 0
                ? HoldemEvaluator.evaluateScore7(d0, d1, board[0], board[1], board[2], board[3], board[4])
                : 0;

        int wins = 0;
        int ties = 0;
        for (int trial = 0; trial < EQUITY_TRIALS; trial++) {
            String prefix = streetPrefix + trial + ":";
            int o0 = drawIntAt(pool, unseenLen, 0, deriver, prefix + "o0", swappedIdx);
            int o1 = drawIntAt(pool, unseenLen, 1, deriver, prefix + "o1", swappedIdx);
            for (int i = 0; i < boardNeeded; i++) {
                board[knownBoard + i] = drawIntAt(pool, unseenLen, 2 + i, deriver, prefix + "b" + i, swappedIdx);
            }
            int b0 = board[0], b1 = board[1], b2 = board[2], b3 = board[3], b4 = board[4];
            int dealerScore = boardNeeded == 0
                    ? fixedDealerScore
                    : HoldemEvaluator.evaluateScore7(d0, d1, b0, b1, b2, b3, b4);
            int oppScore = HoldemEvaluator.evaluateScore7(o0, o1, b0, b1, b2, b3, b4);
            if (dealerScore > oppScore) {
                wins++;
            } else if (dealerScore == oppScore) {
                ties++;
            }
            // 按逆序还原仅被交换的 2 + boardNeeded 个槽位，O(7) 恢复 pool
            for (int k = 1 + boardNeeded; k >= 0; k--) {
                int j = swappedIdx[k];
                int tmp = pool[k];
                pool[k] = pool[j];
                pool[j] = tmp;
            }
        }
        return (wins + ties * 0.5d) / EQUITY_TRIALS;
    }

    private static int drawIntAt(int[] pool, int len, int index, ProvableRandom.Deriver deriver,
                                 String context, int[] swappedIdx) {
        int offset = deriver.nextInt(context, len - index);
        int pickedIndex = index + offset;
        swappedIdx[index] = pickedIndex;
        int picked = pool[pickedIndex];
        pool[pickedIndex] = pool[index];
        pool[index] = picked;
        return picked;
    }
}
