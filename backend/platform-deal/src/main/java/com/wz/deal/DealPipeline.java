package com.wz.deal;

import com.wz.ai.winrate.WinRateTable;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
import com.wz.deal.policy.DealPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 发牌流水线：先做一次真实随机发牌，命中策略时再做置换。
 * 任何异常都回落纯随机，绝不阻塞开局。
 */
public final class DealPipeline {

    private static final Logger log = LoggerFactory.getLogger(DealPipeline.class);

    private final PermutationPlanner planner;

    public DealPipeline(WinRateTable winRateTable) {
        this.planner = new PermutationPlanner(winRateTable);
    }

    public DealResult deal(DealRequest request) {
        String commit = CommitReveal.commit(request.serverSeed());
        byte[] deckSeed = CommitReveal.deckSeed(request.serverSeed(), request.tableId(), request.roundNo());
        GameMode mode = request.gameMode();
        DealResult base = ShuffleDealer.deal(
                request.serverSeed(), commit, request.tableId(), request.roundNo(), deckSeed, mode);

        DealPolicy policy = request.policy();
        if (policy == null || request.targetSeat() < 0) {
            return base;
        }

        try {
            List<List<Card>> hands = new ArrayList<>();
            for (List<Card> hand : base.hands()) {
                hands.add(new ArrayList<>(hand));
            }
            List<Card> bottom = new ArrayList<>(base.bottom());

            List<Swap> swaps = planner.plan(hands, bottom, request.targetSeat(),
                    policy.targetWinrateMin(), policy.targetWinrateMax(), policy.maxSwaps());
            double winrate = planner.expectedWinrate(hands.get(request.targetSeat()));

            hands.forEach(hand -> hand.sort(Comparator.naturalOrder()));
            bottom.sort(Comparator.naturalOrder());

            return new DealResult(base.serverSeed(), base.serverSeedCommit(), base.tableId(),
                    base.roundNo(), hands, bottom, swaps, policy.id(), winrate, mode);
        } catch (RuntimeException e) {
            log.warn("置换失败，回落纯随机发牌 table={} round={}: {}",
                    request.tableId(), request.roundNo(), e.getMessage());
            return base;
        }
    }

    /**
     * 复盘：同一个 serverSeed 重放基础牌局，再按日志重放置换，结果必须与原始一致。
     */
    public DealResult replay(long tableId, int roundNo, String serverSeed, List<Swap> swaps) {
        return replay(tableId, roundNo, serverSeed, swaps, GameMode.CLASSIC);
    }

    public DealResult replay(long tableId, int roundNo, String serverSeed, List<Swap> swaps, GameMode mode) {
        GameMode effective = mode == null ? GameMode.CLASSIC : mode;
        String commit = CommitReveal.commit(serverSeed);
        byte[] deckSeed = CommitReveal.deckSeed(serverSeed, tableId, roundNo);
        DealResult base = ShuffleDealer.deal(serverSeed, commit, tableId, roundNo, deckSeed, effective);

        List<List<Card>> hands = new ArrayList<>();
        for (List<Card> hand : base.hands()) {
            hands.add(new ArrayList<>(hand));
        }
        List<Card> bottom = new ArrayList<>(base.bottom());

        for (Swap swap : swaps) {
            applySwap(hands, bottom, swap);
        }
        hands.forEach(hand -> hand.sort(Comparator.naturalOrder()));
        bottom.sort(Comparator.naturalOrder());

        return new DealResult(serverSeed, commit, tableId, roundNo, hands, bottom, swaps, null,
                planner.expectedWinrate(hands.get(0)), effective);
    }

    private void applySwap(List<List<Card>> hands, List<Card> bottom, Swap swap) {
        List<Card> target = hands.get(swap.targetSeat());
        if (!target.remove(swap.targetOut())) {
            throw new IllegalStateException("复盘失败：目标手牌缺少 " + swap.targetOut().code());
        }
        target.add(swap.donorIn());

        List<Card> donorPool = swap.donorSeat() >= 0 ? hands.get(swap.donorSeat()) : bottom;
        if (!donorPool.remove(swap.donorIn())) {
            throw new IllegalStateException("复盘失败：出牌方缺少 " + swap.donorIn().code());
        }
        donorPool.add(swap.targetOut());
    }

    public double expectedWinrate(List<Card> hand) {
        return planner.expectedWinrate(hand);
    }
}
