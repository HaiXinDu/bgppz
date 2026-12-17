package com.wz.ai.play;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayRules;
import com.wz.ddzz.play.PlayType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按点数生成合法出牌。同点不同花色只取一个代表，跟牌仅枚举同型同长的牌和炸弹。
 * 带牌按点数递增组合，允许同点单翅，双翅必须是不同点数的对子。
 */
public final class PlayGenerator {

    private final List<List<Card>> ranks = new ArrayList<>();
    private final Set<Play> plays = new LinkedHashSet<>();
    private final Play last;
    private final int handSize;

    private PlayGenerator(List<Card> hand, Play last) {
        this.last = last;
        this.handSize = hand.size();
        for (int rank = 0; rank <= Card.RANK_BIG_JOKER; rank++) {
            ranks.add(new ArrayList<>(4));
        }
        for (Card card : hand) {
            ranks.get(card.rank()).add(card);
        }
        for (List<Card> rank : ranks) {
            rank.sort(null);
        }
    }

    public static List<Play> leading(List<Card> hand) {
        PlayGenerator generator = new PlayGenerator(hand, null);
        generator.generate();
        return List.copyOf(generator.plays);
    }

    /** 同主点优先用低点散牌带出，炸弹和王炸排在最后。 */
    public static List<Play> beating(List<Card> hand, Play last) {
        if (last == null || last.isPass() || last.type() == PlayType.ROCKET) {
            return List.of();
        }
        PlayGenerator generator = new PlayGenerator(hand, last);
        generator.generate();
        List<Play> result = new ArrayList<>(generator.plays);
        result.sort(Comparator.comparing(Play::bomb)
                .thenComparingInt(Play::mainRank)
                .thenComparingInt(generator::attachmentCost));
        return result;
    }

    private boolean wanted(PlayType type, int rank, int length) {
        return length <= handSize && (last == null || type.bomb()
                || (last.type() == type && rank > last.mainRank() && length == last.length()));
    }

    private void generate() {
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            List<Card> cards = ranks.get(rank);
            if (cards.isEmpty()) {
                continue;
            }
            if (wanted(PlayType.SINGLE, rank, 1)) {
                add(cards.subList(0, 1));
            }
            if (cards.size() >= 2 && wanted(PlayType.PAIR, rank, 2)) {
                add(cards.subList(0, 2));
            }
            if (cards.size() >= 3) {
                List<Card> triple = cards.subList(0, 3);
                if (wanted(PlayType.TRIPLE, rank, 3)) {
                    add(triple);
                }
                attach(triple, rank, rank, 1, PlayType.TRIPLE_WITH_SINGLE, PlayType.TRIPLE_WITH_PAIR);
            }
            if (cards.size() == 4) {
                add(cards);
                attach(cards, rank, rank, 2, PlayType.FOUR_WITH_TWO_SINGLES, PlayType.FOUR_WITH_TWO_PAIRS);
            }
        }
        if (!ranks.get(Card.RANK_SMALL_JOKER).isEmpty() && !ranks.get(Card.RANK_BIG_JOKER).isEmpty()) {
            add(List.of(ranks.get(Card.RANK_SMALL_JOKER).getFirst(), ranks.get(Card.RANK_BIG_JOKER).getFirst()));
        }
        if (last == null || last.type() == PlayType.STRAIGHT) {
            chains(1, 5, PlayType.STRAIGHT);
        }
        if (last == null || last.type() == PlayType.CONSECUTIVE_PAIRS) {
            chains(2, 3, PlayType.CONSECUTIVE_PAIRS);
        }
        if (last == null || last.type() == PlayType.PLANE
                || last.type() == PlayType.PLANE_WITH_SINGLES || last.type() == PlayType.PLANE_WITH_PAIRS) {
            chains(3, 2, PlayType.PLANE);
        }
    }

    private void chains(int perRank, int minSpan, PlayType type) {
        for (int start = Card.CHAIN_MIN_RANK; start + minSpan - 1 <= Card.CHAIN_MAX_RANK; start++) {
            List<Card> body = new ArrayList<>();
            for (int end = start; end <= Card.CHAIN_MAX_RANK && ranks.get(end).size() >= perRank; end++) {
                body.addAll(ranks.get(end).subList(0, perRank));
                int span = end - start + 1;
                if (span < minSpan) {
                    continue;
                }
                if (wanted(type, end, body.size())) {
                    add(body);
                }
                if (type == PlayType.PLANE) {
                    attach(body, start, end, span, PlayType.PLANE_WITH_SINGLES, PlayType.PLANE_WITH_PAIRS);
                }
            }
        }
    }

    private void attach(List<Card> body, int low, int high, int groups, PlayType singles, PlayType pairs) {
        if (wanted(singles, high, body.size() + groups)) {
            wings(new ArrayList<>(body), low, high, groups, 1, Card.CHAIN_MIN_RANK);
        }
        if (wanted(pairs, high, body.size() + 2 * groups)) {
            wings(new ArrayList<>(body), low, high, groups, 2, Card.CHAIN_MIN_RANK);
        }
    }

    private void wings(List<Card> group, int low, int high, int remaining, int width, int start) {
        if (remaining == 0) {
            add(group);
            return;
        }
        for (int rank = start; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (rank >= low && rank <= high) {
                continue;
            }
            List<Card> cards = ranks.get(rank);
            int max = width == 2 ? Math.min(1, cards.size() / 2) : Math.min(remaining, cards.size());
            int before = group.size();
            for (int count = 1; count <= max; count++) {
                group.addAll(cards.subList((count - 1) * width, count * width));
                wings(group, low, high, remaining - count, width, rank + 1);
            }
            group.subList(before, group.size()).clear();
        }
    }

    private void add(List<Card> group) {
        // 多组三张可能有多种解释，以牌桌实际识别的主点数和牌型为准。
        Play play = PlayParser.parse(group);
        if (PlayRules.canBeat(play, last)) {
            plays.add(play);
        }
    }

    private int attachmentCost(Play play) {
        int cost = 0;
        for (Card card : play.cards()) {
            int rank = card.rank();
            int count = ranks.get(rank).size();
            cost += rank;
            if (rank >= Card.RANK_TWO) {
                cost += 80;
            }
            if (count == 4 || (card.joker() && !ranks.get(Card.RANK_SMALL_JOKER).isEmpty()
                    && !ranks.get(Card.RANK_BIG_JOKER).isEmpty())) {
                cost += 200;
            } else if (count > 1) {
                cost += count * 12;
            }
        }
        return cost;
    }
}
