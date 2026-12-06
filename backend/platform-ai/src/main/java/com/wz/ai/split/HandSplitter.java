package com.wz.ai.split;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 手牌拆分：把手牌拆成尽量少的出牌轮次，作为牌力评估与 AI 出牌顺序的基础。
 * 采用「先大牌型、后小牌型」的贪心策略，不追求最优解，但保证每次拆分都合法。
 */
public final class HandSplitter {

    private HandSplitter() {
    }

    public static SplitResult split(List<Card> hand) {
        List<Card> sorted = new ArrayList<>(hand);
        sorted.sort(null);

        Map<Integer, Deque<Card>> pool = new HashMap<>();
        int[] counts = new int[Card.RANK_BIG_JOKER + 1];
        for (Card card : sorted) {
            counts[card.rank()]++;
            pool.computeIfAbsent(card.rank(), key -> new ArrayDeque<>()).add(card);
        }

        List<Play> plays = new ArrayList<>();

        if (counts[Card.RANK_SMALL_JOKER] > 0 && counts[Card.RANK_BIG_JOKER] > 0) {
            List<Card> group = new ArrayList<>();
            group.addAll(take(pool, counts, Card.RANK_SMALL_JOKER, 1));
            group.addAll(take(pool, counts, Card.RANK_BIG_JOKER, 1));
            plays.add(PlayParser.parse(group));
        }

        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 4) {
                plays.add(PlayParser.parse(take(pool, counts, rank, 4)));
            }
        }

        extractStraights(pool, counts, plays);
        extractConsecutivePairs(pool, counts, plays);
        extractPlanes(pool, counts, plays);
        extractTriples(pool, counts, plays);
        extractPairs(pool, counts, plays);
        extractSingles(pool, counts, plays);

        return new SplitResult(plays);
    }

    private static void extractStraights(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays) {
        while (true) {
            int bestStart = 0;
            int bestLength = 0;
            int start = 0;
            int length = 0;
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.CHAIN_MAX_RANK + 1; rank++) {
                boolean usable = rank <= Card.CHAIN_MAX_RANK && counts[rank] >= 1 && counts[rank] <= 2;
                if (usable) {
                    if (length == 0) {
                        start = rank;
                    }
                    length++;
                } else {
                    if (length > bestLength) {
                        bestLength = length;
                        bestStart = start;
                    }
                    length = 0;
                }
            }
            if (bestLength < 5) {
                return;
            }
            List<Card> group = new ArrayList<>();
            for (int rank = bestStart; rank < bestStart + bestLength; rank++) {
                group.addAll(take(pool, counts, rank, 1));
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static void extractConsecutivePairs(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays) {
        while (true) {
            int bestStart = 0;
            int bestLength = 0;
            int start = 0;
            int length = 0;
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.CHAIN_MAX_RANK + 1; rank++) {
                boolean usable = rank <= Card.CHAIN_MAX_RANK && counts[rank] >= 2;
                if (usable) {
                    if (length == 0) {
                        start = rank;
                    }
                    length++;
                } else {
                    if (length > bestLength) {
                        bestLength = length;
                        bestStart = start;
                    }
                    length = 0;
                }
            }
            if (bestLength < 3) {
                return;
            }
            List<Card> group = new ArrayList<>();
            for (int rank = bestStart; rank < bestStart + bestLength; rank++) {
                group.addAll(take(pool, counts, rank, 2));
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static void extractPlanes(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays) {
        while (true) {
            int bestStart = 0;
            int bestLength = 0;
            int start = 0;
            int length = 0;
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.CHAIN_MAX_RANK + 1; rank++) {
                boolean usable = rank <= Card.CHAIN_MAX_RANK && counts[rank] >= 3;
                if (usable) {
                    if (length == 0) {
                        start = rank;
                    }
                    length++;
                } else {
                    if (length > bestLength) {
                        bestLength = length;
                        bestStart = start;
                    }
                    length = 0;
                }
            }
            if (bestLength < 2) {
                return;
            }
            List<Card> group = new ArrayList<>();
            for (int rank = bestStart; rank < bestStart + bestLength; rank++) {
                group.addAll(take(pool, counts, rank, 3));
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static void extractTriples(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays) {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] != 3) {
                continue;
            }
            List<Card> group = new ArrayList<>(take(pool, counts, rank, 3));
            int kicker = smallestSingle(counts);
            if (kicker > 0) {
                group.addAll(take(pool, counts, kicker, 1));
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static void extractPairs(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays) {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 2) {
                plays.add(PlayParser.parse(take(pool, counts, rank, 2)));
            }
        }
    }

    private static void extractSingles(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays) {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            while (counts[rank] > 0) {
                plays.add(PlayParser.parse(take(pool, counts, rank, 1)));
            }
        }
    }

    private static int smallestSingle(int[] counts) {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 1) {
                return rank;
            }
        }
        return -1;
    }

    private static List<Card> take(Map<Integer, Deque<Card>> pool, int[] counts, int rank, int amount) {
        List<Card> taken = new ArrayList<>(amount);
        Deque<Card> cards = pool.get(rank);
        for (int index = 0; index < amount; index++) {
            taken.add(cards.poll());
        }
        counts[rank] -= amount;
        return taken;
    }
}
