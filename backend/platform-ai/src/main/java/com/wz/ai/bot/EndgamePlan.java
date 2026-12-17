package com.wz.ai.bot;

import com.wz.ai.play.PlayGenerator;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 困难难度的残局拆牌。只搜索自己的手牌，每个点数占 4 位，忽略花色。
 * 每次决策共用一张记忆表，限定到 14 张以内，避免复杂开局拖慢同一线程上的其他桌。
 */
final class EndgamePlan {

    static final int MAX_CARDS = 14;
    private static final long HIGH_BITS = 0x888888888888888L;
    private final long hand;
    private final List<Play> choices;
    private final List<List<Long>> byRank = new ArrayList<>();
    private final Map<Long, Integer> turns = new HashMap<>();

    EndgamePlan(List<Card> cards) {
        hand = encode(cards);
        choices = PlayGenerator.leading(cards);
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            byRank.add(new ArrayList<>());
        }
        turns.put(0L, 0);
        for (Play play : choices) {
            long move = encode(play.cards());
            turns.put(move, 1);
            // 任一完整拆法一定有一手以当前最小点数开头，无需重复搜索出牌排列。
            byRank.get(Long.numberOfTrailingZeros(move) / 4).add(move);
        }
    }

    List<Play> choices() {
        return choices;
    }

    int rounds() {
        return minimum(hand);
    }

    int after(Play play) {
        return minimum(hand - encode(play.cards()));
    }

    private int minimum(long state) {
        Integer known = turns.get(state);
        if (known != null) {
            return known;
        }
        int best = MAX_CARDS;
        int first = Long.numberOfTrailingZeros(state) / 4;
        for (long move : byRank.get(first)) {
            // 给各点数设置独立的借位标志，减法后 15 个标志都保留才表示每个点数均够用。
            if ((((state | HIGH_BITS) - move) & HIGH_BITS) != HIGH_BITS) {
                continue;
            }
            best = Math.min(best, 1 + minimum(state - move));
            if (best == 2) {
                break; // 能一手打完的状态已提前写入 turns。
            }
        }
        turns.put(state, best);
        return best;
    }

    private static long encode(List<Card> cards) {
        long mask = 0;
        for (Card card : cards) {
            mask += 1L << (4 * (card.rank() - Card.CHAIN_MIN_RANK));
        }
        return mask;
    }
}
