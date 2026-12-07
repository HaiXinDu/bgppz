package com.wz.ddzz.card;

import java.util.Locale;

/**
 * 一张牌。rank 取值 3~15 对应 3~2，16 小王，17 大王；花色 S/H/C/D，大小王统一用 J。
 * 序列化编码：花色 + 点数（"S10"、"HA"），大小王为 "JB"（小王）、"JR"（大王）。
 */
public record Card(int rank, char suit) implements Comparable<Card> {

    public static final int RANK_TEN = 10;
    public static final int RANK_JACK = 11;
    public static final int RANK_QUEEN = 12;
    public static final int RANK_KING = 13;
    public static final int RANK_ACE = 14;
    public static final int RANK_TWO = 15;
    public static final int RANK_SMALL_JOKER = 16;
    public static final int RANK_BIG_JOKER = 17;

    public static final char JOKER_SUIT = 'J';

    /** 顺子、连对、飞机能使用的最小点数是 3。 */
    public static final int CHAIN_MIN_RANK = 3;
    /** 顺子、连对、飞机最大到 A，不含 2 和大小王。 */
    public static final int CHAIN_MAX_RANK = RANK_ACE;

    public Card {
        if (rank < CHAIN_MIN_RANK || rank > RANK_BIG_JOKER) {
            throw new IllegalArgumentException("点数越界: " + rank);
        }
        if (rank >= RANK_SMALL_JOKER) {
            if (suit != JOKER_SUIT) {
                throw new IllegalArgumentException("大小王的花色必须是 J");
            }
        } else if (suit != 'S' && suit != 'H' && suit != 'C' && suit != 'D') {
            throw new IllegalArgumentException("非法花色: " + suit);
        }
    }

    public static Card of(String code) {
        return parse(code);
    }

    public static Card parse(String code) {
        if (code == null) {
            throw new IllegalArgumentException("牌编码不能为空");
        }
        String token = code.trim().toUpperCase(Locale.ROOT);
        if ("JB".equals(token)) {
            return new Card(RANK_SMALL_JOKER, JOKER_SUIT);
        }
        if ("JR".equals(token)) {
            return new Card(RANK_BIG_JOKER, JOKER_SUIT);
        }
        if (token.length() < 2) {
            throw new IllegalArgumentException("非法牌编码: " + code);
        }
        char suit = token.charAt(0);
        String rankText = token.substring(1);
        int rank = switch (rankText) {
            case "10" -> RANK_TEN;
            case "J" -> RANK_JACK;
            case "Q" -> RANK_QUEEN;
            case "K" -> RANK_KING;
            case "A" -> RANK_ACE;
            case "2" -> RANK_TWO;
            default -> {
                if (!rankText.matches("[3-9]")) {
                    throw new IllegalArgumentException("非法牌编码: " + code);
                }
                yield Integer.parseInt(rankText);
            }
        };
        return new Card(rank, suit);
    }

    public boolean joker() {
        return rank >= RANK_SMALL_JOKER;
    }

    public boolean bigJoker() {
        return rank == RANK_BIG_JOKER;
    }

    public String code() {
        if (rank == RANK_SMALL_JOKER) {
            return "JB";
        }
        if (rank == RANK_BIG_JOKER) {
            return "JR";
        }
        return suit + rankText(rank);
    }

    private static String rankText(int rank) {
        return switch (rank) {
            case RANK_JACK -> "J";
            case RANK_QUEEN -> "Q";
            case RANK_KING -> "K";
            case RANK_ACE -> "A";
            case RANK_TWO -> "2";
            default -> String.valueOf(rank);
        };
    }

    @Override
    public int compareTo(Card other) {
        int byRank = Integer.compare(rank, other.rank);
        return byRank != 0 ? byRank : Character.compare(suit, other.suit);
    }

    @Override
    public String toString() {
        return code();
    }
}
