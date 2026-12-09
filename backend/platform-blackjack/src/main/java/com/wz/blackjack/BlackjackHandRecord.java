package com.wz.blackjack;

import java.time.LocalDateTime;
import java.util.List;

public record BlackjackHandRecord(
        long id,
        long userId,
        String clientReqId,
        int betAmount,
        boolean doubled,
        List<String> deck,
        List<String> playerCards,
        List<String> dealerCards,
        String status,
        String outcome,
        int payoutAmount,
        int netAmount,
        int balanceAfter,
        String serverSeed,
        String seedCommit,
        LocalDateTime createdAt,
        LocalDateTime settledAt
) {
}
