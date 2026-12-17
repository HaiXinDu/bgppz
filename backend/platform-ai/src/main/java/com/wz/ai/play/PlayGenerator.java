package com.wz.ai.play;

import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.ddzz.play.PlayRules;
import com.wz.ddzz.play.PlayType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 出牌候选生成。跟牌时只生成与上家同类型同长度的候选，外加炸弹与火箭，
 * 避免全量枚举带来的组合爆炸。
 */
public final class PlayGenerator {

    private PlayGenerator() {
    }

    /**
     * 所有能压过 last 的出牌，按主点数升序，炸弹排在最后。
     */
    public static List<Play> beating(List<Card> hand, Play last) {
        List<Play> candidates = new ArrayList<>();
        if (last == null || last.isPass()) {
            return candidates;
        }

        Map<Integer, List<Card>> byRank = groupByRank(hand);
        int[] counts = counts(byRank);

        switch (last.type()) {
            case SINGLE -> sameRank(byRank, counts, last, 1, candidates);
            case PAIR -> sameRank(byRank, counts, last, 2, candidates);
            case TRIPLE -> sameRank(byRank, counts, last, 3, candidates);
            case TRIPLE_WITH_SINGLE -> tripleWithKicker(byRank, counts, last, false, candidates);
            case TRIPLE_WITH_PAIR -> tripleWithKicker(byRank, counts, last, true, candidates);
            case STRAIGHT -> chains(byRank, counts, last, 1, candidates);
            case CONSECUTIVE_PAIRS -> chains(byRank, counts, last, 2, candidates);
            case PLANE -> plane(byRank, counts, last, 0, candidates);
            case PLANE_WITH_SINGLES -> plane(byRank, counts, last, 1, candidates);
            case PLANE_WITH_PAIRS -> plane(byRank, counts, last, 2, candidates);
            case FOUR_WITH_TWO_SINGLES -> fourWithKickers(byRank, counts, last, false, candidates);
            case FOUR_WITH_TWO_PAIRS -> fourWithKickers(byRank, counts, last, true, candidates);
            default -> {
            }
        }

        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] == 4) {
                candidates.add(PlayParser.parse(byRank.get(rank)));
            }
        }
        if (counts[Card.RANK_SMALL_JOKER] > 0 && counts[Card.RANK_BIG_JOKER] > 0) {
            List<Card> rocket = new ArrayList<>();
            rocket.add(byRank.get(Card.RANK_SMALL_JOKER).get(0));
            rocket.add(byRank.get(Card.RANK_BIG_JOKER).get(0));
            candidates.add(PlayParser.parse(rocket));
        }

        candidates.removeIf(play -> !PlayRules.canBeat(play, last));
        candidates.sort(Comparator
                .comparing((Play play) -> play.bomb() ? 1 : 0)
                .thenComparingInt(Play::mainRank)
                .thenComparingInt(Play::length));
        return candidates;
    }

    private static void sameRank(Map<Integer, List<Card>> byRank, int[] counts, Play last,
                                 int size, List<Play> out) {
        for (int rank = last.mainRank() + 1; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (counts[rank] < size) {
                continue;
            }
            out.add(PlayParser.parse(byRank.get(rank).subList(0, size)));
        }
    }

    private static void tripleWithKicker(Map<Integer, List<Card>> byRank, int[] counts, Play last,
                                         boolean withPair, List<Play> out) {
        int kickerSize = withPair ? 2 : 1;
        for (int rank = last.mainRank() + 1; rank <= Card.RANK_TWO; rank++) {
            if (counts[rank] < 3) {
                continue;
            }
            int[] avail = counts.clone();
            avail[rank] -= 3;
            boolean[] excluded = new boolean[Card.RANK_BIG_JOKER + 1];
            excluded[rank] = true;
            List<Integer> kickers = pickKickerCandidates(avail, excluded, kickerSize, 3);
            for (int kicker : kickers) {
                List<Card> group = new ArrayList<>(3 + kickerSize);
                group.addAll(byRank.get(rank).subList(0, 3));
                group.addAll(byRank.get(kicker).subList(0, kickerSize));
                tryAddPlay(group, out);
            }
        }
    }

    private static void chains(Map<Integer, List<Card>> byRank, int[] counts, Play last,
                               int perRank, List<Play> out) {
        int span = last.length() / perRank;
        for (int start = Card.CHAIN_MIN_RANK; start + span - 1 <= Card.CHAIN_MAX_RANK; start++) {
            if (start + span - 1 <= last.mainRank()) {
                continue;
            }
            List<Card> group = new ArrayList<>();
            boolean ok = true;
            for (int rank = start; rank < start + span; rank++) {
                if (counts[rank] < perRank) {
                    ok = false;
                    break;
                }
                group.addAll(byRank.get(rank).subList(0, perRank));
            }
            if (ok) {
                out.add(PlayParser.parse(group));
            }
        }
    }

    private static void plane(Map<Integer, List<Card>> byRank, int[] counts, Play last,
                              int wingSize, List<Play> out) {
        int bodySize = last.length() / (3 + wingSize);
        for (int start = Card.CHAIN_MIN_RANK; start + bodySize - 1 <= Card.CHAIN_MAX_RANK; start++) {
            if (start + bodySize - 1 <= last.mainRank()) {
                continue;
            }
            boolean ok = true;
            for (int rank = start; rank < start + bodySize; rank++) {
                if (counts[rank] < 3) {
                    ok = false;
                    break;
                }
            }
            if (!ok) {
                continue;
            }
            if (wingSize == 0) {
                List<Card> group = new ArrayList<>(bodySize * 3);
                for (int rank = start; rank < start + bodySize; rank++) {
                    group.addAll(byRank.get(rank).subList(0, 3));
                }
                tryAddPlay(group, out);
                continue;
            }

            Set<List<Integer>> emitted = new HashSet<>();
            for (boolean avoidStraight : new boolean[]{true, false}) {
                List<Card> group = new ArrayList<>(bodySize * (3 + wingSize));
                boolean[] excluded = new boolean[Card.RANK_BIG_JOKER + 1];
                int[] avail = counts.clone();
                int[] taken = new int[Card.RANK_BIG_JOKER + 1];
                for (int rank = start; rank < start + bodySize; rank++) {
                    group.addAll(byRank.get(rank).subList(0, 3));
                    avail[rank] -= 3;
                    taken[rank] = 3;
                    excluded[rank] = true;
                }
                List<Integer> wingRanks = new ArrayList<>(bodySize);
                boolean wingsOk = true;
                for (int index = 0; index < bodySize; index++) {
                    int kicker = pickKicker(avail, excluded, wingSize, avoidStraight);
                    if (kicker <= 0) {
                        wingsOk = false;
                        break;
                    }
                    group.addAll(byRank.get(kicker).subList(taken[kicker], taken[kicker] + wingSize));
                    taken[kicker] += wingSize;
                    avail[kicker] -= wingSize;
                    wingRanks.add(kicker);
                    if (wingSize == 2 || taken[kicker] >= 2) {
                        excluded[kicker] = true;
                    }
                }
                if (wingsOk) {
                    wingRanks.sort(Integer::compareTo);
                    if (emitted.add(wingRanks)) {
                        tryAddPlay(group, out);
                    }
                }
            }
        }
    }

    private static void fourWithKickers(Map<Integer, List<Card>> byRank, int[] counts, Play last,
                                        boolean withPairs, List<Play> out) {
        int kickerSize = withPairs ? 2 : 1;
        for (int rank = last.mainRank() + 1; rank <= Card.RANK_TWO; rank++) {
            if (counts[rank] != 4) {
                continue;
            }
            List<Card> group = new ArrayList<>(byRank.get(rank));
            boolean[] excluded = new boolean[Card.RANK_BIG_JOKER + 1];
            excluded[rank] = true;
            int[] avail = counts.clone();
            avail[rank] = 0;
            int[] taken = new int[Card.RANK_BIG_JOKER + 1];
            boolean ok = true;
            for (int index = 0; index < 2; index++) {
                int kicker = pickKicker(avail, excluded, kickerSize, true);
                if (kicker <= 0) {
                    ok = false;
                    break;
                }
                group.addAll(byRank.get(kicker).subList(taken[kicker], taken[kicker] + kickerSize));
                taken[kicker] += kickerSize;
                avail[kicker] -= kickerSize;
                if (withPairs) {
                    excluded[kicker] = true;
                }
            }
            if (ok) {
                tryAddPlay(group, out);
            }
        }
    }

    private static void tryAddPlay(List<Card> group, List<Play> out) {
        try {
            out.add(PlayParser.parse(group));
        } catch (BizException ignored) {
            // 极端翅膀组合导致牌型重叠（如形成四带二）时直接跳过
        }
    }

    private static List<Integer> pickKickerCandidates(int[] avail, boolean[] excluded, int size, int limit) {
        List<Integer> result = new ArrayList<>(limit);
        boolean[] picked = new boolean[Card.RANK_BIG_JOKER + 1];
        boolean hasRocket = avail[Card.RANK_SMALL_JOKER] > 0 && avail[Card.RANK_BIG_JOKER] > 0;

        // 1. 3~A 精准孤单/孤对且不破坏潜在顺子
        collectKickerTier(avail, excluded, picked, size, Card.CHAIN_MIN_RANK, Card.RANK_ACE, true, true, false, result, limit);
        // 2. 3~A 精准孤单/孤对（即使位于顺子中，交由上层评估手数）
        collectKickerTier(avail, excluded, picked, size, Card.CHAIN_MIN_RANK, Card.RANK_ACE, true, false, false, result, limit);
        // 3. 3~A 拆对/拆三（优先不破坏顺子）
        collectKickerTier(avail, excluded, picked, size, Card.CHAIN_MIN_RANK, Card.RANK_ACE, false, true, false, result, limit);
        collectKickerTier(avail, excluded, picked, size, Card.CHAIN_MIN_RANK, Card.RANK_ACE, false, false, false, result, limit);
        // 4. 2 与非火箭单王
        collectKickerTier(avail, excluded, picked, size, Card.RANK_TWO, Card.RANK_BIG_JOKER, true, false, hasRocket, result, limit);
        collectKickerTier(avail, excluded, picked, size, Card.RANK_TWO, Card.RANK_BIG_JOKER, false, false, hasRocket, result, limit);
        // 5. 实在无可替代时才拆炸弹或火箭
        if (result.isEmpty()) {
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER && result.size() < limit; rank++) {
                if (!excluded[rank] && !picked[rank] && avail[rank] >= size) {
                    picked[rank] = true;
                    result.add(rank);
                }
            }
        }
        return result;
    }

    private static void collectKickerTier(int[] avail, boolean[] excluded, boolean[] picked, int size,
                                          int minRank, int maxRank, boolean exactOnly,
                                          boolean skipStraight, boolean protectRocket,
                                          List<Integer> result, int limit) {
        for (int rank = minRank; rank <= maxRank && result.size() < limit; rank++) {
            if (excluded[rank] || picked[rank]) {
                continue;
            }
            if (protectRocket && rank >= Card.RANK_SMALL_JOKER) {
                continue;
            }
            if (exactOnly) {
                if (avail[rank] != size) {
                    continue;
                }
            } else {
                if (avail[rank] < size || avail[rank] >= 4) {
                    continue;
                }
            }
            if (skipStraight && isLikelyInStraight(avail, rank)) {
                continue;
            }
            picked[rank] = true;
            result.add(rank);
        }
    }

    private static int pickKicker(int[] avail, boolean[] excluded, int size, boolean avoidStraight) {
        boolean hasRocket = avail[Card.RANK_SMALL_JOKER] > 0 && avail[Card.RANK_BIG_JOKER] > 0;
        if (avoidStraight) {
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_ACE; rank++) {
                if (!excluded[rank] && avail[rank] == size && !isLikelyInStraight(avail, rank)) {
                    return rank;
                }
            }
        }
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_ACE; rank++) {
            if (!excluded[rank] && avail[rank] == size) {
                return rank;
            }
        }
        if (avoidStraight) {
            for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_ACE; rank++) {
                if (!excluded[rank] && avail[rank] >= size && avail[rank] < 4 && !isLikelyInStraight(avail, rank)) {
                    return rank;
                }
            }
        }
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_ACE; rank++) {
            if (!excluded[rank] && avail[rank] >= size && avail[rank] < 4) {
                return rank;
            }
        }
        for (int rank = Card.RANK_TWO; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (excluded[rank] || (hasRocket && rank >= Card.RANK_SMALL_JOKER)) {
                continue;
            }
            if (avail[rank] == size) {
                return rank;
            }
        }
        for (int rank = Card.RANK_TWO; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (excluded[rank] || (hasRocket && rank >= Card.RANK_SMALL_JOKER)) {
                continue;
            }
            if (avail[rank] >= size && avail[rank] < 4) {
                return rank;
            }
        }
        for (int rank = Card.CHAIN_MIN_RANK; rank <= Card.RANK_BIG_JOKER; rank++) {
            if (!excluded[rank] && avail[rank] >= size) {
                return rank;
            }
        }
        return -1;
    }

    private static boolean isLikelyInStraight(int[] counts, int rank) {
        if (rank < Card.CHAIN_MIN_RANK || rank > Card.CHAIN_MAX_RANK || counts[rank] <= 0) {
            return false;
        }
        int left = rank;
        while (left > Card.CHAIN_MIN_RANK && counts[left - 1] >= 1 && counts[left - 1] < 4) {
            left--;
        }
        int right = rank;
        while (right < Card.CHAIN_MAX_RANK && counts[right + 1] >= 1 && counts[right + 1] < 4) {
            right++;
        }
        return (right - left + 1) >= 5;
    }

    private static Map<Integer, List<Card>> groupByRank(List<Card> hand) {
        Map<Integer, List<Card>> byRank = new HashMap<>();
        for (Card card : hand) {
            byRank.computeIfAbsent(card.rank(), key -> new ArrayList<>()).add(card);
        }
        byRank.values().forEach(list -> list.sort(Comparator.naturalOrder()));
        return byRank;
    }

    private static int[] counts(Map<Integer, List<Card>> byRank) {
        int[] counts = new int[Card.RANK_BIG_JOKER + 1];
        byRank.forEach((rank, cards) -> counts[rank] = cards.size());
        return counts;
    }
}
