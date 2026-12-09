package com.wz.roulette;

import java.time.LocalDateTime;

public record RouletteRound(
        long id,
        String roundNo,
        String status,
        LocalDateTime betOpenAt,
        LocalDateTime betCloseAt,
        LocalDateTime settleAt,
        LocalDateTime nextRoundAt,
        LocalDateTime settledAt,
        String serverSeed,
        String seedCommit,
        Integer winningNumber,
        String winningColor,
        int betCount,
        int totalBet,
        int totalPayout,
        int winnerCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
