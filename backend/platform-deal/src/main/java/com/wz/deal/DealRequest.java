package com.wz.deal;

import com.wz.ddzz.hand.GameMode;
import com.wz.deal.policy.DealPolicy;

public record DealRequest(long tableId, int roundNo, String serverSeed, DealPolicy policy,
                          int targetSeat, GameMode gameMode) {

    public DealRequest {
        gameMode = gameMode == null ? GameMode.CLASSIC : gameMode;
    }

    public DealRequest(long tableId, int roundNo, String serverSeed, DealPolicy policy, int targetSeat) {
        this(tableId, roundNo, serverSeed, policy, targetSeat, GameMode.CLASSIC);
    }

    public static DealRequest plain(long tableId, int roundNo, String serverSeed) {
        return new DealRequest(tableId, roundNo, serverSeed, null, -1, GameMode.CLASSIC);
    }

    public static DealRequest plain(long tableId, int roundNo, String serverSeed, GameMode mode) {
        return new DealRequest(tableId, roundNo, serverSeed, null, -1, mode);
    }
}
