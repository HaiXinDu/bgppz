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
    private static final int TOP_DONOR_CANDIDATES = 8;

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

            List<Card> outs = pickTargetOuts(hands.get(targetSeat), needStronger);
            if (outs.isEmpty()) {
                break;
            }
            List<Donor> donors = pickDonors(hands, bottom, targetSeat, needStronger);
            if (donors.isEmpty()) {
                break;
            }

            Card bestOut = null;
            Donor bestDonor = null;
            double bestWinrate = current;
            for (Card out : outs) {
                for (Donor donor : donors) {
                    if (wouldCreateOpponentBomb(hands, bottom, donor.seat(), out)) {
                        continue;
                    }
                    apply(hands, bottom, targetSeat, out, donor);
                    double next = expectedWinrate(hands.get(targetSeat));
                    revert(hands, bottom, targetSeat, out, donor);
                    boolean better = needStronger
                            ? next > bestWinrate + EPSILON
                            : next < bestWinrate - EPSILON;
                    if (better) {
                        bestWinrate = next;
                        bestOut = out;
                        bestDonor = donor;
                    }
                }
            }
            if (bestOut == null || bestDonor == null) {
                break;
            }

            apply(hands, bottom, targetSeat, bestOut, bestDonor);
            swaps.add(new Swap(targetSeat, bestOut, bestDonor.seat(), bestDonor.card()));
            current = bestWinrate;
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
     * 优先从目标手牌里挑「孤张」换出；若无孤张，再从对子中挑可拆单张，避免拆掉三张、炸弹与火箭。
     */
    private List<Card> pickTargetOuts(List<Card> hand, boolean needStronger) {
        Map<Integer, Integer> rankCounts = new HashMap<>();
        for (Card card : hand) {
            rankCounts.merge(card.rank(), 1, Integer::sum);
        }
        List<Card> singles = new ArrayList<>();
        List<Card> pairCards = new ArrayList<>();
        for (Card card : hand) {
            int count = rankCounts.get(card.rank());
            if (count == 1) {
                singles.add(card);
            } else if (count == 2) {
                pairCards.add(card);
            }
        }
        List<Card> pool = !singles.isEmpty() ? singles : pairCards;
        if (pool.isEmpty()) {
            return List.of();
        }
        pool.sort(needStronger
                ? Comparator.comparingInt(Card::rank)
                : Comparator.comparingInt(Card::rank).reversed());
        return pool.size() > 2 ? pool.subList(0, 2) : pool;
    }

    private List<Donor> pickDonors(List<List<Card>> hands, List<Card> bottom, int targetSeat,
                                   boolean needStronger) {
        List<Donor> donors = new ArrayList<>();
        for (int seat = 0; seat < hands.size(); seat++) {
            if (seat == targetSeat) {
                continue;
            }
            collectDonors(donors, hands.get(seat), seat);
        }
        collectDonors(donors, bottom, -1);
        if (donors.isEmpty()) {
            return List.of();
        }
        Map<Integer, Integer> targetRanks = new HashMap<>();
        for (Card card : hands.get(targetSeat)) {
            targetRanks.merge(card.rank(), 1, Integer::sum);
        }
        donors.sort(needStronger
                ? Comparator.comparingInt((Donor d) -> targetRanks.getOrDefault(d.card().rank(), 0) >= 2 ? 0 : 1)
                        .thenComparingInt(d -> -d.card().rank())
                : Comparator.comparingInt(d -> d.card().rank()));
        return donors.size() > TOP_DONOR_CANDIDATES ? donors.subList(0, TOP_DONOR_CANDIDATES) : donors;
    }

    private boolean wouldCreateOpponentBomb(List<List<Card>> hands, List<Card> bottom, int donorSeat, Card out) {
        List<Card> pool = donorSeat >= 0 ? hands.get(donorSeat) : bottom;
        int sameRank = 0;
        for (Card card : pool) {
            if (card.rank() == out.rank()) {
                sameRank++;
            }
        }
        return sameRank >= 3;
    }

    private void collectDonors(List<Donor> donors, List<Card> pool, int seat) {
        Map<Integer, Integer> rankCounts = new HashMap<>();
        for (Card card : pool) {
            rankCounts.merge(card.rank(), 1, Integer::sum);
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
