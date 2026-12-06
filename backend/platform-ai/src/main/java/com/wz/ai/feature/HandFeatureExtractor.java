package com.wz.ai.feature;

import com.wz.ai.split.HandSplitter;
import com.wz.ddzz.card.Card;

import java.util.List;

public final class HandFeatureExtractor {

    private HandFeatureExtractor() {
    }

    public static HandFeatures extract(List<Card> hand) {
        int jokers = 0;
        int twos = 0;
        int aces = 0;
        for (Card card : hand) {
            if (card.joker()) {
                jokers++;
            } else if (card.rank() == Card.RANK_TWO) {
                twos++;
            } else if (card.rank() == Card.RANK_ACE) {
                aces++;
            }
        }
        int rounds = HandSplitter.split(hand).rounds();
        return new HandFeatures(jokers, twos, aces, rounds);
    }
}
