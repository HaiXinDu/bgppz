package com.wz.deal;

import com.wz.deal.policy.DealPolicy;

public record DealRequest(long tableId, int roundNo, String serverSeed, DealPolicy policy, int targetSeat) {

    public static DealRequest plain(long tableId, int roundNo, String serverSeed) {
        return new DealRequest(tableId, roundNo, serverSeed, null, -1);
    }
}
