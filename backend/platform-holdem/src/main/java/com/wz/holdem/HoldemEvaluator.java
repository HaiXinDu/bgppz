package com.wz.holdem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 德州扑克手牌评估器：
 * <ul>
 *     <li>支持 5 张标准牌型判定与 5~7 张牌中七选五最大牌型穷举比较</li>
 *     <li>严格覆盖皇家同花顺 &gt; 同花顺 &gt; 四条 &gt; 葫芦 &gt; 同花 &gt; 顺子 &gt; 三条 &gt; 两对 &gt; 一对 &gt; 高牌</li>
 *     <li>支持 A-2-3-4-5 轮顺（按 5 高顺计算）与踢脚牌精确比较</li>
 * </ul>
 */
public class HoldemEvaluator {

    public enum HandCategory {
        HIGH_CARD("高牌"),
        ONE_PAIR("一对"),
        TWO_PAIR("两对"),
        THREE_OF_A_KIND("三条"),
        STRAIGHT("顺子"),
        FLUSH("同花"),
        FULL_HOUSE("葫芦"),
        FOUR_OF_A_KIND("四条"),
        STRAIGHT_FLUSH("同花顺"),
        ROYAL_FLUSH("皇家同花顺");

        private final String label;

        HandCategory(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static String labelOf(String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            try {
                return valueOf(name).label();
            } catch (IllegalArgumentException e) {
                return name;
            }
        }
    }

    public record EvaluatedHand(
            HandCategory category,
            List<Integer> tiebreakers,
            List<String> bestFive
    ) implements Comparable<EvaluatedHand> {

        @Override
        public int compareTo(EvaluatedHand other) {
            int cmp = Integer.compare(this.category.ordinal(), other.category.ordinal());
            if (cmp != 0) {
                return cmp;
            }
            int len = Math.min(this.tiebreakers.size(), other.tiebreakers.size());
            for (int i = 0; i < len; i++) {
                int t = Integer.compare(this.tiebreakers.get(i), other.tiebreakers.get(i));
                if (t != 0) {
                    return t;
                }
            }
            return Integer.compare(this.tiebreakers.size(), other.tiebreakers.size());
        }
    }

    public EvaluatedHand evaluateBest(List<String> cards) {
        if (cards == null || cards.size() < 5) {
            throw new IllegalArgumentException("至少需要 5 张牌才能评估德州成牌");
        }
        int n = cards.size();
        if (n == 5) {
            return evaluateFive(cards);
        }
        EvaluatedHand best = null;
        for (int a = 0; a < n - 4; a++) {
            for (int b = a + 1; b < n - 3; b++) {
                for (int c = b + 1; c < n - 2; c++) {
                    for (int d = c + 1; d < n - 1; d++) {
                        for (int e = d + 1; e < n; e++) {
                            EvaluatedHand candidate = evaluateFive(List.of(
                                    cards.get(a), cards.get(b), cards.get(c), cards.get(d), cards.get(e)));
                            if (best == null || candidate.compareTo(best) > 0) {
                                best = candidate;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    public EvaluatedHand evaluateFive(List<String> fiveCards) {
        if (fiveCards == null || fiveCards.size() != 5) {
            throw new IllegalArgumentException("evaluateFive 需要 5 张牌");
        }
        List<Integer> ranks = new ArrayList<>(5);
        Map<Integer, Integer> counts = new HashMap<>();
        char firstSuit = suitOf(fiveCards.get(0));
        boolean flush = true;

        for (String card : fiveCards) {
            int r = rankValue(card);
            ranks.add(r);
            counts.merge(r, 1, Integer::sum);
            if (suitOf(card) != firstSuit) {
                flush = false;
            }
        }

        List<Integer> descRanks = ranks.stream()
                .sorted(Comparator.reverseOrder())
                .toList();

        int straightHigh = straightHighRank(descRanks);
        boolean straight = straightHigh > 0;

        List<String> immutableFive = List.copyOf(fiveCards);

        if (flush && straight) {
            if (straightHigh == 14) {
                return new EvaluatedHand(HandCategory.ROYAL_FLUSH, List.of(14), immutableFive);
            }
            return new EvaluatedHand(HandCategory.STRAIGHT_FLUSH, List.of(straightHigh), immutableFive);
        }

        // 按（张数降序，点数降序）排列分组
        List<Map.Entry<Integer, Integer>> groups = counts.entrySet().stream()
                .sorted((e1, e2) -> {
                    int c = Integer.compare(e2.getValue(), e1.getValue());
                    return c != 0 ? c : Integer.compare(e2.getKey(), e1.getKey());
                })
                .toList();

        int topCount = groups.get(0).getValue();
        int secondCount = groups.size() > 1 ? groups.get(1).getValue() : 0;

        if (topCount == 4) {
            return new EvaluatedHand(
                    HandCategory.FOUR_OF_A_KIND,
                    List.of(groups.get(0).getKey(), groups.get(1).getKey()),
                    immutableFive);
        }
        if (topCount == 3 && secondCount == 2) {
            return new EvaluatedHand(
                    HandCategory.FULL_HOUSE,
                    List.of(groups.get(0).getKey(), groups.get(1).getKey()),
                    immutableFive);
        }
        if (flush) {
            return new EvaluatedHand(HandCategory.FLUSH, descRanks, immutableFive);
        }
        if (straight) {
            return new EvaluatedHand(HandCategory.STRAIGHT, List.of(straightHigh), immutableFive);
        }
        if (topCount == 3) {
            return new EvaluatedHand(
                    HandCategory.THREE_OF_A_KIND,
                    List.of(groups.get(0).getKey(), groups.get(1).getKey(), groups.get(2).getKey()),
                    immutableFive);
        }
        if (topCount == 2 && secondCount == 2) {
            return new EvaluatedHand(
                    HandCategory.TWO_PAIR,
                    List.of(groups.get(0).getKey(), groups.get(1).getKey(), groups.get(2).getKey()),
                    immutableFive);
        }
        if (topCount == 2) {
            return new EvaluatedHand(
                    HandCategory.ONE_PAIR,
                    List.of(groups.get(0).getKey(), groups.get(1).getKey(),
                            groups.get(2).getKey(), groups.get(3).getKey()),
                    immutableFive);
        }
        return new EvaluatedHand(HandCategory.HIGH_CARD, descRanks, immutableFive);
    }

    /**
     * 翻牌前两张底牌启发式强度评分（0~100），用于庄家 AI 决策。
     */
    public int preflopStrength(List<String> twoCards) {
        if (twoCards == null || twoCards.size() < 2) {
            return 0;
        }
        int r1 = rankValue(twoCards.get(0));
        int r2 = rankValue(twoCards.get(1));
        int hi = Math.max(r1, r2);
        int lo = Math.min(r1, r2);
        boolean suited = suitOf(twoCards.get(0)) == suitOf(twoCards.get(1));
        int gap = hi - lo;

        if (r1 == r2) {
            return Math.min(100, 52 + hi * 3);
        }
        int score = hi * 2 + lo;
        if (suited) {
            score += 8;
        }
        if (gap <= 2) {
            score += 6;
        }
        if (hi >= 12 && lo >= 10) {
            score += 12;
        }
        return Math.max(10, Math.min(95, score));
    }

    public int rankValue(String card) {
        if (card == null || card.length() < 2) {
            throw new IllegalArgumentException("无效牌面: " + card);
        }
        String rank = card.substring(1);
        return switch (rank) {
            case "A" -> 14;
            case "K" -> 13;
            case "Q" -> 12;
            case "J" -> 11;
            default -> Integer.parseInt(rank);
        };
    }

    public char suitOf(String card) {
        if (card == null || card.length() < 2) {
            throw new IllegalArgumentException("无效牌面: " + card);
        }
        return card.charAt(0);
    }

    private int straightHighRank(List<Integer> descRanks) {
        // 5 张必须各不相同才可能顺子
        for (int i = 0; i < 4; i++) {
            if (descRanks.get(i).equals(descRanks.get(i + 1))) {
                return 0;
            }
        }
        if (descRanks.get(0) - descRanks.get(4) == 4) {
            return descRanks.get(0);
        }
        // A-5-4-3-2 轮顺
        if (descRanks.equals(List.of(14, 5, 4, 3, 2))) {
            return 5;
        }
        return 0;
    }
}
