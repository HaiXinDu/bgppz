package com.wz.roulette;

import java.time.LocalDateTime;

public record RouletteBet(
        long id,
        long roundId,
        String roundNo,
        long userId,
        String clientReqId,
        RouletteBetType betType,
        Integer betNumber,
        String betKey,
        int betAmount,
        int multiplier,
        String status,
        int payoutAmount,
        LocalDateTime createdAt,
        LocalDateTime settledAt
) {
}
