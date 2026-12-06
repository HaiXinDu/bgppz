package com.wz.ddzz.hand;

import java.util.List;

/**
 * 结算结果。deltas 按座位给出积分增减，三家之和恒为 0。
 */
public record Settlement(int landlordSeat, boolean landlordWin, int multiplier, List<Integer> deltas) {

    public Settlement {
        deltas = List.copyOf(deltas);
    }

    public int deltaOf(int seat) {
        return deltas.get(seat);
    }
}
