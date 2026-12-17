package com.wz.ddzz.play;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 牌型识别。输入一组牌，输出对应的 Play；不是合法牌型则抛 ILLEGAL_PLAY。
 * 识别顺序从最具体的牌型开始，避免「飞机带单」被误判成别的组合。
 */
public final class PlayParser {

    private static final int MIN_STRAIGHT = 5;
    private static final int MIN_PAIR_CHAIN = 3;
    private static final int MIN_PLANE = 2;

    private PlayParser() {
    }

    public static Play parse(String... codes) {
        List<Card> cards = Arrays.stream(codes).map(Card::parse).toList();
        return parse(cards);
    }

    public static Play parse(List<Card> cards) {
        Play play = match(cards);
        if (play == null) {
            throw illegal("无法识别的牌型");
        }
        return play;
    }

    /**
     * 判断整手牌能否一次打出。合法牌集合未组成牌型时返回 null，
     * 空牌、重复牌等输入错误仍按出牌接口校验。
     */
    public static Play match(List<Card> cards) {
        if (cards == null || cards.isEmpty()) {
            throw illegal("出牌不能为空");
        }
        Set<Card> seen = new HashSet<>(cards.size() * 2);
        for (Card card : cards) {
            if (card == null) {
                throw illegal("出牌不能包含空牌");
            }
            if (!seen.add(card)) {
                throw illegal("不能包含重复的牌: " + card.code());
            }
        }
        List<Card> sorted = new ArrayList<>(cards);
        sorted.sort(Comparator.naturalOrder());
        int size = sorted.size();

        int[] counts = new int[Card.RANK_BIG_JOKER + 1];
        for (Card card : sorted) {
            counts[card.rank()]++;
        }
        int distinct = distinctCount(counts);

        if (size == 2 && counts[Card.RANK_SMALL_JOKER] == 1 && counts[Card.RANK_BIG_JOKER] == 1) {
            return new Play(PlayType.ROCKET, Card.RANK_BIG_JOKER, 2, sorted);
        }
        if (size == 4 && distinct == 1) {
            return new Play(PlayType.BOMB, sorted.get(0).rank(), 4, sorted);
        }
        if (size == 1) {
            return new Play(PlayType.SINGLE, sorted.get(0).rank(), 1, sorted);
        }
        if (size == 2 && distinct == 1) {
            return new Play(PlayType.PAIR, sorted.get(0).rank(), 2, sorted);
        }
        if (size == 3 && distinct == 1) {
            return new Play(PlayType.TRIPLE, sorted.get(0).rank(), 3, sorted);
        }

        int tripleRank = rankWithCount(counts, 3);
        if (size == 4 && tripleRank > 0) {
            return new Play(PlayType.TRIPLE_WITH_SINGLE, tripleRank, 4, sorted);
        }
        if (size == 5 && tripleRank > 0 && rankWithCount(counts, 2) > 0) {
            return new Play(PlayType.TRIPLE_WITH_PAIR, tripleRank, 5, sorted);
        }

        Play straight = tryStraight(counts, size, sorted);
        if (straight != null) {
            return straight;
        }
        Play pairChain = tryConsecutivePairs(counts, size, sorted);
        if (pairChain != null) {
            return pairChain;
        }

        int fourRank = rankWithCount(counts, 4);
        if (size == 6 && fourRank > 0) {
            return new Play(PlayType.FOUR_WITH_TWO_SINGLES, fourRank, 6, sorted);
        }
        if (size == 8 && fourRank > 0) {
            int[] left = counts.clone();
            left[fourRank] -= 4;
            if (distinctCount(left) == 2 && ranksWithCount(left, 2) == 2) {
                return new Play(PlayType.FOUR_WITH_TWO_PAIRS, fourRank, 8, sorted);
            }
        }

        return tryPlane(counts, size, sorted);
    }

    private static Play tryStraight(int[] counts, int size, List<Card> sorted) {
        if (size < MIN_STRAIGHT) {
            return null;
        }
        if (distinctCount(counts) != size) {
            return null;
        }
        int min = 0;
        int max = 0;
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 0) {
                continue;
            }
            if (rank > Card.CHAIN_MAX_RANK) {
                return null;
            }
            if (min == 0) {
                min = rank;
            }
            max = rank;
        }
        if (max - min + 1 != size) {
            return null;
        }
        return new Play(PlayType.STRAIGHT, max, size, sorted);
    }

    private static Play tryConsecutivePairs(int[] counts, int size, List<Card> sorted) {
        if (size < MIN_PAIR_CHAIN * 2 || size % 2 != 0) {
            return null;
        }
        int distinct = distinctCount(counts);
        if (distinct * 2 != size || distinct < MIN_PAIR_CHAIN) {
            return null;
        }
        int min = 0;
        int max = 0;
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 0) {
                continue;
            }
            if (rank > Card.CHAIN_MAX_RANK || counts[rank] != 2) {
                return null;
            }
            if (min == 0) {
                min = rank;
            }
            max = rank;
        }
        if (max - min + 1 != distinct) {
            return null;
        }
        return new Play(PlayType.CONSECUTIVE_PAIRS, max, size, sorted);
    }

    private static Play tryPlane(int[] counts, int size, List<Card> sorted) {
        List<Integer> triples = new ArrayList<>();
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.CHAIN_MAX_RANK; rank++) {
            if (counts[rank] >= 3) {
                triples.add(rank);
            }
        }
        if (triples.size() < MIN_PLANE) {
            return null;
        }

        for (int start = triples.size() - 2; start >= 0; start--) {
            for (int end = triples.size() - 1; end > start; end--) {
                int bodySize = end - start + 1;
                if (bodySize < MIN_PLANE) {
                    continue;
                }
                if (triples.get(end) - triples.get(start) + 1 != bodySize) {
                    continue;
                }

                int[] left = counts.clone();
                for (int index = start; index <= end; index++) {
                    left[triples.get(index)] -= 3;
                }
                // 第四张同点牌不能当作翅膀，否则「四个 3 + 四个 4」会被误判成飞机带单
                boolean wingOverlapsBody = false;
                for (int index = start; index <= end; index++) {
                    if (left[triples.get(index)] > 0) {
                        wingOverlapsBody = true;
                        break;
                    }
                }
                if (wingOverlapsBody) {
                    continue;
                }

                int leftSize = Arrays.stream(left).sum();
                int mainRank = triples.get(end);
                if (leftSize == 0) {
                    return new Play(PlayType.PLANE, mainRank, size, sorted);
                }
                if (leftSize == bodySize) {
                    return new Play(PlayType.PLANE_WITH_SINGLES, mainRank, size, sorted);
                }
                if (leftSize == bodySize * 2 && ranksWithCount(left, 2) == bodySize) {
                    return new Play(PlayType.PLANE_WITH_PAIRS, mainRank, size, sorted);
                }
            }
        }
        return null;
    }

    private static int distinctCount(int[] counts) {
        int total = 0;
        for (int count : counts) {
            if (count > 0) {
                total++;
            }
        }
        return total;
    }

    private static int rankWithCount(int[] counts, int count) {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == count) {
                return rank;
            }
        }
        return -1;
    }

    private static int ranksWithCount(int[] counts, int count) {
        int total = 0;
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == count) {
                total++;
            }
        }
        return total;
    }

    private static BizException illegal(String message) {
        return new BizException(ErrorCode.ILLEGAL_PLAY, message);
    }
}
