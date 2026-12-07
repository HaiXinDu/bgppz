package com.wz.ddzz.card;

import java.util.ArrayList;
import java.util.List;

/**
 * 一副完整的 54 张牌，顺序固定，洗牌由发牌模块负责。
 */
public final class Deck {

    public static final int SIZE = 54;

    private static final char[] SUITS = {'S', 'H', 'C', 'D'};
    private static final String[] RANKS = {
            "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A", "2"
    };

    private static final List<Card> FULL = buildFull();

    private Deck() {
    }

    public static List<Card> full() {
        return FULL;
    }

    private static List<Card> buildFull() {
        List<Card> cards = new ArrayList<>(SIZE);
        for (char suit : SUITS) {
            for (String rank : RANKS) {
                cards.add(Card.parse(suit + rank));
            }
        }
        cards.add(Card.parse("JB"));
        cards.add(Card.parse("JR"));
        return List.copyOf(cards);
    }
}
