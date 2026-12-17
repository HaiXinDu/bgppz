package com.wz.ai.split;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 手牌拆分：把手牌拆成尽量少的出牌轮次，作为牌力评估与 AI 出牌顺序的基础。
 * <ul>
 *   <li>{@link #split(List)} 保持与 winrate-table.csv 标定口径一致的固定贪心拆牌规则。</li>
 *   <li>{@link #splitForPlay(List)} 面向实战出牌与提示，综合对比多种提取顺序（顺子优先 / 飞机连对优先 / 飞机三张优先），
 *       选取手数最少、散牌最少且不浪费 2 与大小王作翅膀的最优拆牌方案。</li>
 * </ul>
 */
public final class HandSplitter {

    private enum ExtractOrder {
        STRAIGHTS_FIRST,
        STRAIGHTS_ALLOW_TRIPLE_SPLIT,
        PLANES_PAIRS_FIRST,
        PLANES_TRIPLES_FIRST
    }

    private HandSplitter() {
    }

    /**
     * 标准特征拆牌：保持与 winrate-table.csv 标定口径一致的贪心拆牌规则。
     */
    public static SplitResult split(List<Card> hand) {
        return splitInternal(hand, false, ExtractOrder.STRAIGHTS_FIRST, false);
    }

    /**
     * 实战出牌拆牌：对比多种提取顺序、允许从三张借牌凑顺、顺子端点修剪并合理挂带翅膀，
     * 选取手数最少、散牌最少且保留大牌控场的最优拆牌方案。
     */
    public static SplitResult splitForPlay(List<Card> hand) {
        if (hand == null || hand.isEmpty()) {
            return new SplitResult(List.of());
        }
        // 四带二、飞机带同点单翅等可以直接走完，即使常规拆牌会保留炸弹或对子。
        Play finish = PlayParser.match(hand);
        if (finish != null) {
            return new SplitResult(List.of(finish));
        }
        SplitResult best = null;
        int bestScore = Integer.MAX_VALUE;
        for (ExtractOrder order : ExtractOrder.values()) {
            for (boolean trimEnds : new boolean[]{false, true}) {
                SplitResult candidate = splitInternal(hand, true, order, trimEnds);
                int score = scoreSplit(candidate);
                if (score < bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
        }
        return best;
    }

    /**
     * 评估一组实战拆牌结果的综合代价（越低越好）：手数为主、兼顾小孤单惩罚与大牌/炸弹控场价值。
     */
    public static int evaluate(SplitResult result) {
        return scoreSplit(result);
    }

    private static int scoreSplit(SplitResult result) {
        int score = result.rounds() * 100;
        for (Play play : result.plays()) {
            if (play.type() == PlayType.ROCKET) {
                score -= 24;
            } else if (play.bomb()) {
                score -= 18;
            } else if (play.type() == PlayType.SINGLE) {
                if (play.mainRank() <= Card.RANK_TEN) {
                    score += 14;
                } else if (play.mainRank() <= Card.RANK_QUEEN) {
                    score += 5;
                } else if (play.mainRank() >= Card.RANK_TWO) {
                    score -= 8;
                }
            } else if (play.type() == PlayType.PAIR) {
                if (play.mainRank() <= 8) {
                    score += 6;
                } else if (play.mainRank() >= Card.RANK_ACE) {
                    score -= 6;
                }
            } else if (play.length() >= 5) {
                score -= 8;
            }
        }
        return score;
    }

    private static SplitResult splitInternal(List<Card> hand, boolean attachWings,
                                             ExtractOrder order, boolean trimStraightEnds) {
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

        List<PlaneBody> planeBodies;
        List<TripleBody> tripleBodies;
        if (order == ExtractOrder.PLANES_PAIRS_FIRST) {
            planeBodies = extractPlaneBodies(pool, counts);
            extractConsecutivePairs(pool, counts, plays);
            extractStraights(pool, counts, plays, false, trimStraightEnds);
            tripleBodies = extractTripleBodies(pool, counts);
        } else if (order == ExtractOrder.PLANES_TRIPLES_FIRST) {
            planeBodies = extractPlaneBodies(pool, counts);
            tripleBodies = extractTripleBodies(pool, counts);
            extractStraights(pool, counts, plays, false, trimStraightEnds);
            extractConsecutivePairs(pool, counts, plays);
        } else if (order == ExtractOrder.STRAIGHTS_ALLOW_TRIPLE_SPLIT) {
            extractStraights(pool, counts, plays, true, trimStraightEnds);
            planeBodies = extractPlaneBodies(pool, counts);
            extractConsecutivePairs(pool, counts, plays);
            tripleBodies = extractTripleBodies(pool, counts);
        } else {
            extractStraights(pool, counts, plays, false, trimStraightEnds);
            planeBodies = extractPlaneBodies(pool, counts);
            extractConsecutivePairs(pool, counts, plays);
            tripleBodies = extractTripleBodies(pool, counts);
        }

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

    private static void extractStraights(Map<Integer, Deque<Card>> pool, int[] counts, List<Play> plays,
                                         boolean allowTriple, boolean trimEnds) {
        int maxCount = allowTriple ? 3 : 2;
        while (true) {
            int bestStart = 0;
            int bestLength = 0;
            int start = 0;
            int length = 0;
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.CHAIN_MAX_RANK + 1; rank++) {
                boolean usable = rank <= Card.CHAIN_MAX_RANK && counts[rank] >= 1 && counts[rank] <= maxCount;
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
            if (trimEnds) {
                // 若顺子长度超过 5 且首尾原本是对子/三张，适当修剪端点避免拆出小孤单
                while (bestLength > 5 && counts[bestStart] >= 2) {
                    bestStart++;
                    bestLength--;
                }
                while (bestLength > 5 && counts[bestStart + bestLength - 1] >= 2) {
                    bestLength--;
                }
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
            List<Integer> lowSingles = collectWingRanks(counts, body.startRank(), body.bodySize(), 1, Card.RANK_QUEEN);
            if (lowSingles.size() >= body.bodySize()) {
                for (int i = 0; i < body.bodySize(); i++) {
                    group.addAll(take(pool, counts, lowSingles.get(i), 1));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            List<Integer> lowPairs = collectWingRanks(counts, body.startRank(), body.bodySize(), 2, Card.RANK_TEN);
            if (lowPairs.size() >= body.bodySize()) {
                for (int i = 0; i < body.bodySize(); i++) {
                    group.addAll(take(pool, counts, lowPairs.get(i), 2));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            List<Integer> singleRanks = collectWingRanks(counts, body.startRank(), body.bodySize(), 1, Card.RANK_ACE);
            if (singleRanks.size() >= body.bodySize()) {
                for (int i = 0; i < body.bodySize(); i++) {
                    group.addAll(take(pool, counts, singleRanks.get(i), 1));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            List<Integer> pairRanks = collectWingRanks(counts, body.startRank(), body.bodySize(), 2, Card.RANK_KING);
            if (pairRanks.size() >= body.bodySize()) {
                for (int i = 0; i < body.bodySize(); i++) {
                    group.addAll(take(pool, counts, pairRanks.get(i), 2));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            // 若能一手直接带完，再放宽上限到 A/2/王
            if (remainingCount(counts) == body.bodySize()) {
                List<Integer> finishSingles = collectWingRanks(counts, body.startRank(), body.bodySize(), 1, Card.RANK_BIG_JOKER);
                if (finishSingles.size() == body.bodySize()) {
                    for (int rank : finishSingles) {
                        group.addAll(take(pool, counts, rank, 1));
                    }
                    plays.add(PlayParser.parse(group));
                    continue;
                }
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
                                            boolean smartMode) {
        for (int i = 0; i < bodies.size(); i++) {
            TripleBody body = bodies.get(i);
            List<Card> group = new ArrayList<>(body.cards());
            if (!smartMode) {
                int single = smallestKicker(counts, body.rank(), 1, Card.RANK_TWO);
                if (single > 0) {
                    group.addAll(take(pool, counts, single, 1));
                }
                plays.add(PlayParser.parse(group));
                continue;
            }
            int rem = remainingCount(counts);
            boolean onlyThisBody = plays.isEmpty() && i == bodies.size() - 1;
            boolean canFinishWithSingle = onlyThisBody && rem == 1;
            boolean canFinishWithPair = onlyThisBody && rem == 2;
            int lowSingle = smallestKicker(counts, body.rank(), 1, canFinishWithSingle ? Card.RANK_BIG_JOKER : Card.RANK_QUEEN);
            if (lowSingle > 0) {
                group.addAll(take(pool, counts, lowSingle, 1));
            } else {
                int lowPair = smallestKicker(counts, body.rank(), 2, canFinishWithPair ? Card.RANK_TWO : Card.RANK_TEN);
                if (lowPair > 0) {
                    group.addAll(take(pool, counts, lowPair, 2));
                } else {
                    int highSingle = smallestKicker(counts, body.rank(), 1, Card.RANK_ACE);
                    if (highSingle > 0) {
                        group.addAll(take(pool, counts, highSingle, 1));
                    } else {
                        int highPair = smallestKicker(counts, body.rank(), 2, Card.RANK_KING);
                        if (highPair > 0) {
                            group.addAll(take(pool, counts, highPair, 2));
                        }
                    }
                }
            }
            plays.add(PlayParser.parse(group));
        }
    }

    private static int remainingCount(int[] counts) {
        int sum = 0;
        for (int c : counts) {
            sum += c;
        }
        return sum;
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
