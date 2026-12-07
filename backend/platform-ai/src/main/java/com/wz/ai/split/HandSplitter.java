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

    /**
     * 标准特征拆牌：保持与 winrate-table.csv 标定口径一致的贪心拆牌规则。
     */
    public static SplitResult split(List<Card> hand) {
        return splitInternal(hand, false);
    }

    /**
     * 实战出牌拆牌：为飞机与三张合理挂带单张/对子翅膀，用于 AI 出牌与提示推荐。
     */
    public static SplitResult splitForPlay(List<Card> hand) {
        return splitInternal(hand, true);
    }

    private static SplitResult splitInternal(List<Card> hand, boolean attachWings) {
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
        List<PlaneBody> planeBodies = extractPlaneBodies(pool, counts);
        extractConsecutivePairs(pool, counts, plays);
        List<TripleBody> tripleBodies = extractTripleBodies(pool, counts);
        if (attachWings) {
            attachPlaneWings(pool, counts, planeBodies, plays);
            attachTripleKickers(pool, counts, tripleBodies, plays, true);
        } else {
            for (PlaneBody body : planeBodies) {
                plays.add(PlayParser.parse(body.cards()));
            }
            attachTripleKickers(pool, counts, tripleBodies, plays, false);
        }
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

    private static List<PlaneBody> extractPlaneBodies(Map<Integer, Deque<Card>> pool, int[] counts) {
        List<PlaneBody> bodies = new ArrayList<>();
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
                return bodies;
            }
            List<Card> group = new ArrayList<>(bestLength * 3);
            for (int rank = bestStart; rank < bestStart + bestLength; rank++) {
                group.addAll(take(pool, counts, rank, 3));
            }
            bodies.add(new PlaneBody(bestStart, bestLength, group));
        }
    }

    private static List<TripleBody> extractTripleBodies(Map<Integer, Deque<Card>> pool, int[] counts) {
        List<TripleBody> bodies = new ArrayList<>();
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 3) {
                bodies.add(new TripleBody(rank, take(pool, counts, rank, 3)));
            }
        }
        return bodies;
    }

    private static void attachPlaneWings(Map<Integer, Deque<Card>> pool, int[] counts,
                                         List<PlaneBody> bodies, List<Play> plays) {
        for (PlaneBody body : bodies) {
            List<Card> group = new ArrayList<>(body.cards());
            List<Integer> singleRanks = collectWingRanks(counts, body.startRank(), body.bodySize(), 1, Card.RANK_ACE);
            if (singleRanks.size() >= body.bodySize()) {
                for (int i = 0; i < body.bodySize(); i++) {
                    group.addAll(take(pool, counts, singleRanks.get(i), 1));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            List<Integer> pairRanks = collectWingRanks(counts, body.startRank(), body.bodySize(), 2, Card.RANK_ACE);
            if (pairRanks.size() >= body.bodySize()) {
                for (int i = 0; i < body.bodySize(); i++) {
                    group.addAll(take(pool, counts, pairRanks.get(i), 2));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static List<Integer> collectWingRanks(int[] counts, int bodyStart, int bodySize,
                                                  int requiredCount, int maxRank) {
        List<Integer> ranks = new ArrayList<>();
        int bodyEnd = bodyStart + bodySize - 1;
        for (int rank = Card.CHAIN_MIN_RANK; rank <= maxRank; rank++) {
            if (rank >= bodyStart && rank <= bodyEnd) {
                continue;
            }
            if (counts[rank] == requiredCount) {
                ranks.add(rank);
            }
        }
        return ranks;
    }

    private static void attachTripleKickers(Map<Integer, Deque<Card>> pool, int[] counts,
                                            List<TripleBody> bodies, List<Play> plays,
                                            boolean allowPairKicker) {
        for (TripleBody body : bodies) {
            List<Card> group = new ArrayList<>(body.cards());
            int single = smallestKicker(counts, body.rank(), 1, Card.RANK_TWO);
            if (single > 0) {
                group.addAll(take(pool, counts, single, 1));
            } else if (allowPairKicker) {
                int pair = smallestKicker(counts, body.rank(), 2, Card.RANK_KING);
                if (pair > 0) {
                    group.addAll(take(pool, counts, pair, 2));
                }
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static int smallestKicker(int[] counts, int excludeRank, int requiredCount, int maxRank) {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= maxRank; rank++) {
            if (rank != excludeRank && counts[rank] == requiredCount) {
                return rank;
            }
        }
        return -1;
    }

    private record PlaneBody(int startRank, int bodySize, List<Card> cards) {
    }

    private record TripleBody(int rank, List<Card> cards) {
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
