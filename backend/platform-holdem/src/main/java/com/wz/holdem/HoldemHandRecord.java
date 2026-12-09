package com.wz.holdem;

import java.time.LocalDateTime;
import java.util.List;

public record HoldemHandRecord(
        long id,
        long userId,
        String clientReqId,
        int anteAmount,
        int playerInvested,
        int potAmount,
        String street,
        String status,
        String outcome,
        List<String> deck,
        List<String> playerCards,
        List<String> dealerCards,
        List<String> communityCards,
        String playerHandRank,
        String dealerHandRank,
        String lastActionNote,
        int payoutAmount,
        int netAmount,
        int balanceAfter,
        String serverSeed,
        String seedCommit,
        LocalDateTime createdAt,
        LocalDateTime settledAt
) {
}
