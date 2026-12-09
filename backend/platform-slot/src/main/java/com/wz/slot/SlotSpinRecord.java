package com.wz.slot;

import java.time.LocalDateTime;
import java.util.List;

public record SlotSpinRecord(
        long id,
        long userId,
        String clientReqId,
        int betAmount,
        int payoutAmount,
        int netAmount,
        int multiplier,
        List<List<String>> grid,
        List<SlotEngine.WinLine> winLines,
        String serverSeed,
        String seedCommit,
        int balanceAfter,
        LocalDateTime createdAt
) {
}
