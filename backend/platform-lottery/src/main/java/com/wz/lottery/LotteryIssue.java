package com.wz.lottery;

import java.time.LocalDateTime;
import java.util.List;

public record LotteryIssue(
        long id,
        String issueNo,
        String status,
        LocalDateTime openAt,
        LocalDateTime closeAt,
        LocalDateTime drawAt,
        LocalDateTime settledAt,
        String serverSeed,
        String seedCommit,
        List<Integer> redBalls,
        Integer blueBall,
        int ticketCount,
        int totalBet,
        int totalPayout,
        int winnerCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
