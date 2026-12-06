package com.wz.deal;

import com.wz.ai.feature.HandFeatureExtractor;
import com.wz.ai.feature.HandRole;
import com.wz.ai.winrate.WinRateTable;
import com.wz.ddzz.card.Card;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 置换式干预。只在三家手牌与底牌之间交换牌，不改变整副牌的多重集，
 * 因此炸弹数、王的数量等边缘分布保持真实随机，统计上无法通过分布检验发现。
 */
public final class PermutationPlanner {

    private static final double EPSILON = 1e-9;

    private final WinRateTable winRateTable;

    public PermutationPlanner(WinRateTable winRateTable) {
        this.winRateTable = winRateTable;
    }

    public List<Swap> plan(List<List<Card>> hands, List<Card> bottom, int targetSeat,
                           double minWinrate, double maxWinrate, int maxSwaps) {
        List<Swap> swaps = new ArrayList<>();
        if (targetSeat < 0 || targetSeat >= hands.size() || maxSwaps <= 0) {
            return swaps;
        }

        double current = expectedWinrate(hands.get(targetSeat));
        int attempt = 0;
        while (attempt++ < maxSwaps) {
            if (current >= minWinrate - EPSILON && current <= maxWinrate + EPSILON) {
                break;
            }
            boolean needStronger = current < minWinrate;

            Card out = pickTargetOut(hands.get(targetSeat), needStronger);
            if (out == null) {
                break;
            }
            Donor donor = pickDonor(hands, bottom, targetSeat, needStronger, out);
            if (donor == null) {
                break;
            }

            apply(hands, bottom, targetSeat, out, donor);
            double next = expectedWinrate(hands.get(targetSeat));
            boolean improved = needStronger ? next > current + EPSILON : next < current - EPSILON;
            if (!improved) {
                revert(hands, bottom, targetSeat, out, donor);
                break;
            }
            swaps.add(new Swap(targetSeat, out, donor.seat, donor.card));
            current = next;
        }
        return swaps;
    }

    public double expectedWinrate(List<Card> hand) {
        var features = HandFeatureExtractor.extract(hand);
        double landlord = winRateTable.lookup(features, HandRole.LANDLORD);
        double farmer = winRateTable.lookup(features, HandRole.FARMER);
        return (landlord + farmer) / 2;
    }

    /**
     * 只从目标手牌里挑「孤张」换出，避免拆掉对子、三张、炸弹与火箭。
     */
    private Card pickTargetOut(List<Card> hand, boolean needStronger) {
        Map<Integer, Integer> rankCounts = new HashMap<>();
        for (Card card : hand) {
            rankCounts.merge(card.rank(), 1, Integer::sum);
        }
        List<Card> candidates = new ArrayList<>();
        for (Card card : hand) {
            if (rankCounts.get(card.rank()) == 1) {
                candidates.add(card);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        candidates.sort(needStronger
                ? Comparator.comparingInt(Card::rank)
                : Comparator.comparingInt(Card::rank).reversed());
        return candidates.get(0);
    }

    private Donor pickDonor(List<List<Card>> hands, List<Card> bottom, int targetSeat,
                            boolean needStronger, Card out) {
        List<Donor> donors = new ArrayList<>();
        for (int seat = 0; seat < hands.size(); seat++) {
            if (seat == targetSeat) {
                continue;
            }
            collectDonors(donors, hands.get(seat), seat, out);
        }
        collectDonors(donors, bottom, -1, out);
        if (donors.isEmpty()) {
            return null;
        }
        donors.sort(needStronger
                ? Comparator.comparingInt((Donor donor) -> -donor.card.rank())
                : Comparator.comparingInt(donor -> donor.card.rank()));
        return donors.get(0);
    }

    private void collectDonors(List<Donor> donors, List<Card> pool, int seat, Card out) {
        Map<Integer, Integer> rankCounts = new HashMap<>();
        for (Card card : pool) {
            rankCounts.merge(card.rank(), 1, Integer::sum);
        }
        // 换出去会凑成对面炸弹的，跳过
        if (rankCounts.getOrDefault(out.rank(), 0) >= 3) {
            return;
        }
        for (Card card : pool) {
            // 不拆对方的炸弹
            if (rankCounts.get(card.rank()) >= 4) {
                continue;
            }
            donors.add(new Donor(seat, card));
        }
    }

    private void apply(List<List<Card>> hands, List<Card> bottom, int targetSeat, Card out, Donor donor) {
        hands.get(targetSeat).remove(out);
        hands.get(targetSeat).add(donor.card);
        hands.get(targetSeat).sort(Comparator.naturalOrder());

        List<Card> donorPool = donor.seat >= 0 ? hands.get(donor.seat) : bottom;
        donorPool.remove(donor.card);
        donorPool.add(out);
        donorPool.sort(Comparator.naturalOrder());
    }

    private void revert(List<List<Card>> hands, List<Card> bottom, int targetSeat, Card out, Donor donor) {
        hands.get(targetSeat).remove(donor.card);
        hands.get(targetSeat).add(out);
        hands.get(targetSeat).sort(Comparator.naturalOrder());

        List<Card> donorPool = donor.seat >= 0 ? hands.get(donor.seat) : bottom;
        donorPool.remove(out);
        donorPool.add(donor.card);
        donorPool.sort(Comparator.naturalOrder());
    }

    private record Donor(int seat, Card card) {
    }
}
