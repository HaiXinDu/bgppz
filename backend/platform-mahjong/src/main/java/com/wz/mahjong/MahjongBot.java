package com.wz.mahjong;

import java.util.List;
import java.util.Set;

/**
 * 推倒胡机器人策略：优先胡牌/听牌，其次暗杠/补杠，常规出牌按面子紧密度评估弃牌。
 */
public final class MahjongBot {

    private MahjongBot() {
    }

    public static TurnDecision decideTurn(MahjongGameState state, int seat) {
        if (state.canZimo(seat)) {
            return new TurnDecision("ZIMO", -1);
        }
        if (state.easyBots()) {
            return new TurnDecision("DISCARD", state.firstAutoDiscardTile(seat));
        }
        List<Integer> kongs = state.legalTurnKongs(seat);
        if (!kongs.isEmpty()) {
            return new TurnDecision("KONG", kongs.get(0));
        }

        int[] hand = state.handCounts(seat);
        List<MahjongMeld> melds = state.meldsOf(seat);
        int bestDiscard = -1;
        int bestTing = 0;
        int bestScore = Integer.MIN_VALUE;

        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            if (hand[t] <= 0) {
                continue;
            }
            hand[t]--;
            int tingCount = MahjongRules.tingTiles(hand, melds).size();
            int score = shapeScore(hand) + (t == state.lastDrawnTileOrMinusOne() ? 0 : 1);
            hand[t]++;

            if (tingCount > bestTing || (tingCount == bestTing && score > bestScore)) {
                bestTing = tingCount;
                bestScore = score;
                bestDiscard = t;
            }
        }
        if (bestDiscard < 0) {
            for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
                if (hand[t] > 0) {
                    bestDiscard = t;
                    break;
                }
            }
        }
        return new TurnDecision("DISCARD", bestDiscard);
    }

    public static String decideClaim(MahjongGameState state, int seat, Set<String> allowed) {
        if (allowed.contains("HU")) {
            return "HU";
        }
        if (state.easyBots()) return "PASS";
        if (allowed.contains("KONG")) {
            return "KONG";
        }
        if (allowed.contains("PONG")) {
            int[] hand = state.handCounts(seat);
            int remaining = 0;
            for (int c : hand) {
                remaining += c;
            }
            if (remaining <= 7) {
                return "PONG";
            }
            Integer tile = state.lastDiscardTile();
            if (tile != null) {
                int before = shapeScore(hand);
                hand[tile] -= 2;
                int after = shapeScore(hand) + 28;
                hand[tile] += 2;
                if (after >= before) {
                    return "PONG";
                }
            }
        }
        return "PASS";
    }

    private static int shapeScore(int[] counts) {
        int score = 0;
        for (int t = 0; t < MahjongTile.TYPE_COUNT; t++) {
            int c = counts[t];
            if (c == 0) {
                continue;
            }
            int rank = MahjongTile.rankOf(t);
            if (c >= 3) {
                score += 30;
            } else if (c == 2) {
                score += 13;
            }
            if (rank <= 8 && counts[t + 1] > 0) {
                score += 8;
            }
            if (rank <= 7 && counts[t + 2] > 0) {
                score += 4;
            }
            if ((rank == 1 || rank == 9) && c == 1) {
                score -= 3;
            }
        }
        return score;
    }

    public record TurnDecision(String action, int tile) {
    }
}
