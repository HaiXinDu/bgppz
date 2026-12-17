package com.wz.ai.bot;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayType;

/** 牌桌公开信息能排除哪些反击。未知牌合并看待，不推断具体玩家持有哪些牌。 */
final class UnseenCards {
    private final int[] left = new int[Card.RANK_BIG_JOKER + 1];
    private final int maxEnemySize;

    UnseenCards(BotContext context, int[] own) {
        int[] played = context.playedRankCounts();
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            int total = rank >= Card.RANK_SMALL_JOKER ? 1 : 4;
            int publicCount = played != null && rank < played.length ? played[rank] : 0;
            left[rank] = total - own[rank] - publicCount;
        }
        int landlord = context.landlordSeat();
        if (landlord < 0) {
            maxEnemySize = 20;
        } else if (landlord == context.seat()) {
            maxEnemySize = Math.max(context.handSizes()[(landlord + 1) % 3],
                    context.handSizes()[(landlord + 2) % 3]);
        } else {
            maxEnemySize = context.handSizes()[landlord];
        }
    }

    /** 即使未知的高牌全在同一名对手手中，也无法以同型牌压过。 */
    boolean topOfType(Play play) {
        if (play.length() > maxEnemySize) {
            return true;
        }
        int width = switch (play.type()) {
            case SINGLE, STRAIGHT -> 1;
            case PAIR, CONSECUTIVE_PAIRS -> 2;
            case TRIPLE, TRIPLE_WITH_SINGLE, TRIPLE_WITH_PAIR, PLANE,
                    PLANE_WITH_SINGLES, PLANE_WITH_PAIRS -> 3;
            case BOMB, FOUR_WITH_TWO_SINGLES, FOUR_WITH_TWO_PAIRS -> 4;
            default -> 0;
        };
        int span = switch (play.type()) {
            case STRAIGHT, CONSECUTIVE_PAIRS, PLANE -> play.length() / width;
            case PLANE_WITH_SINGLES -> play.length() / 4;
            case PLANE_WITH_PAIRS -> play.length() / 5;
            default -> 1;
        };
        int high = span > 1 ? Card.CHAIN_MAX_RANK : Card.RANK_BIG_JOKER;
        int run = 0;
        // 对带牌型只检查主体，宁可多防一次也不把尚可压过的牌当成绝对大牌。
        for (int rank = play.mainRank() + 2 - span; rank <= high; rank++) {
            run = left[rank] >= width ? run + 1 : 0;
            if (run >= span) {
                return false;
            }
        }
        return true;
    }

    boolean unbeatable(Play play) {
        if (play.type() == PlayType.ROCKET) {
            return true;
        }
        if (maxEnemySize >= 2 && left[Card.RANK_SMALL_JOKER] > 0 && left[Card.RANK_BIG_JOKER] > 0) {
            return false;
        }
        if (maxEnemySize >= 4 && !play.bomb()) {
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_TWO; rank++) {
                if (left[rank] == 4) {
                    return false;
                }
            }
        }
        return topOfType(play);
    }
}
