package com.wz.deal;

import com.wz.ddzz.card.Card;

import java.util.List;

/**
 * 一次发牌的完整结果。seed 与 swaps 足以精确重建整桌牌。
 */
public record DealResult(String serverSeed, String serverSeedCommit, long tableId, int roundNo,
                         List<List<Card>> hands, List<Card> bottom, List<Swap> swaps,
                         Long policyId, double expectedWinrate) {

    public DealResult {
        hands = hands.stream().map(List::copyOf).toList();
        bottom = List.copyOf(bottom);
        swaps = List.copyOf(swaps);
    }

    public boolean manipulated() {
        return policyId != null && !swaps.isEmpty();
    }
}
