package com.wz.deal;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.card.Deck;
import com.wz.ddzz.hand.GameMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 洗牌与发牌。牌堆顺序只由 deckSeed 与玩法模式决定，保证同一 seed 得到同一牌局。
 */
public final class ShuffleDealer {

    public static final int HAND_SIZE = 17;
    public static final int SEAT_COUNT = 3;
    public static final int BOTTOM_SIZE = 3;

    private static final char[] SUITS = {'S', 'H', 'C', 'D'};
    private static final String[] RANKS = {
            "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A", "2"
    };
    private static final int NO_SHUFFLE_CHUNK_MIN = 4;
    private static final int NO_SHUFFLE_CHUNK_MAX = 6;
    private static final int NO_SHUFFLE_LIGHT_SWAPS = 10;

    private ShuffleDealer() {
    }

    public static List<Card> shuffle(byte[] deckSeed) {
        return shuffle(deckSeed, GameMode.CLASSIC);
    }

    public static List<Card> shuffle(byte[] deckSeed, GameMode mode) {
        GameMode effective = mode == null ? GameMode.CLASSIC : mode;
        if (effective == GameMode.NO_SHUFFLE) {
            return shuffleNoShuffle(deckSeed);
        }
        List<Card> deck = new ArrayList<>(Deck.full());
        DeterministicRandom random = new DeterministicRandom(deckSeed);
        fisherYates(deck, random);
        return deck;
    }

    /**
     * 不洗牌模式发牌算法：同点聚簇后按 4~6 张小段切牌、切叠、环形切牌与少量微调交换，
     * 保留炸弹与连牌聚集特征，且由 deckSeed 唯一确定。
     */
    public static List<Card> shuffleNoShuffle(byte[] deckSeed) {
        DeterministicRandom rng = new DeterministicRandom(deckSeed);
        List<Card> ordered = new ArrayList<>(Deck.SIZE);
        for (String rank : RANKS) {
            List<Card> group = new ArrayList<>(SUITS.length);
            for (char suit : SUITS) {
                group.add(Card.parse(String.valueOf(suit) + rank));
            }
            fisherYates(group, rng);
            ordered.addAll(group);
        }
        List<Card> jokers = new ArrayList<>(2);
        jokers.add(Card.parse("JB"));
        jokers.add(Card.parse("JR"));
        fisherYates(jokers, rng);
        ordered.addAll(jokers);

        List<List<Card>> chunks = new ArrayList<>();
        int idx = 0;
        while (idx < Deck.SIZE) {
            int rem = Deck.SIZE - idx;
            int size = (rem <= NO_SHUFFLE_CHUNK_MAX)
                    ? rem
                    : (NO_SHUFFLE_CHUNK_MIN + rng.nextInt(NO_SHUFFLE_CHUNK_MAX - NO_SHUFFLE_CHUNK_MIN + 1));
            chunks.add(new ArrayList<>(ordered.subList(idx, idx + size)));
            idx += size;
        }

        fisherYates(chunks, rng);
        List<Card> flat = new ArrayList<>(Deck.SIZE);
        for (List<Card> chunk : chunks) {
            flat.addAll(chunk);
        }

        int cut = rng.nextInt(Deck.SIZE);
        List<Card> deck = new ArrayList<>(Deck.SIZE);
        for (int i = 0; i < Deck.SIZE; i++) {
            deck.add(flat.get((cut + i) % Deck.SIZE));
        }

        for (int i = 0; i < NO_SHUFFLE_LIGHT_SWAPS; i++) {
            int a = rng.nextInt(Deck.SIZE);
            int b = rng.nextInt(Deck.SIZE);
            Collections.swap(deck, a, b);
        }
        return deck;
    }

    private static <T> void fisherYates(List<T> list, DeterministicRandom rng) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            Collections.swap(list, i, j);
        }
    }

    public static DealResult deal(String serverSeed, String commit, long tableId, int roundNo, byte[] deckSeed) {
        return deal(serverSeed, commit, tableId, roundNo, deckSeed, GameMode.CLASSIC);
    }

    public static DealResult deal(String serverSeed, String commit, long tableId, int roundNo,
                                  byte[] deckSeed, GameMode mode) {
        GameMode effective = mode == null ? GameMode.CLASSIC : mode;
        List<Card> deck = shuffle(deckSeed, effective);
        List<List<Card>> hands = new ArrayList<>(SEAT_COUNT);
        for (int seat = 0; seat < SEAT_COUNT; seat++) {
            int from = seat * HAND_SIZE;
            hands.add(new ArrayList<>(deck.subList(from, from + HAND_SIZE)));
        }
        List<Card> bottom = new ArrayList<>(deck.subList(SEAT_COUNT * HAND_SIZE, Deck.SIZE));
        return new DealResult(serverSeed, commit, tableId, roundNo, hands, bottom,
                List.of(), null, 0.5, effective);
    }
}
