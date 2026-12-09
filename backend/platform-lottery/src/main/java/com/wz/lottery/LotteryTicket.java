package com.wz.lottery;

import java.time.LocalDateTime;
import java.util.List;

public record LotteryTicket(
        long id,
        long issueId,
        String issueNo,
        long userId,
        String clientReqId,
        List<Integer> redBalls,
        int blueBall,
        int multiple,
        int betAmount,
        String status,
        int prizeLevel,
        int redHits,
        boolean blueHit,
        int payoutAmount,
        LocalDateTime createdAt,
        LocalDateTime settledAt
) {
}
