package com.wz.deal;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 洗牌与发牌。牌堆顺序只由 deckSeed 决定，保证同一 seed 得到同一牌局。
 */
public final class ShuffleDealer {

    public static final int HAND_SIZE = 17;
    public static final int SEAT_COUNT = 3;
    public static final int BOTTOM_SIZE = 3;

    private ShuffleDealer() {
    }

    public static List<Card> shuffle(byte[] deckSeed) {
        List<Card> deck = new ArrayList<>(Deck.full());
        DeterministicRandom random = new DeterministicRandom(deckSeed);
        for (int index = deck.size() - 1; index > 0; index--) {
            int swapWith = random.nextInt(index + 1);
            Card temporary = deck.get(index);
            deck.set(index, deck.get(swapWith));
            deck.set(swapWith, temporary);
        }
        return deck;
    }

    public static DealResult deal(String serverSeed, String commit, long tableId, int roundNo, byte[] deckSeed) {
        List<Card> deck = shuffle(deckSeed);
        List<List<Card>> hands = new ArrayList<>(SEAT_COUNT);
        for (int seat = 0; seat < SEAT_COUNT; seat++) {
            int from = seat * HAND_SIZE;
            hands.add(new ArrayList<>(deck.subList(from, from + HAND_SIZE)));
        }
        List<Card> bottom = new ArrayList<>(deck.subList(SEAT_COUNT * HAND_SIZE, Deck.SIZE));
        return new DealResult(serverSeed, commit, tableId, roundNo, hands, bottom, List.of(), null, 0.5);
    }
}
