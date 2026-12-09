package com.wz.baccarat;

import java.time.LocalDateTime;
import java.util.List;

public record BaccaratRoundRecord(
        long id,
        long userId,
        String clientReqId,
        List<BaccaratEngine.SettledBet> bets,
        int totalBet,
        int totalPayout,
        int netAmount,
        List<String> playerCards,
        List<String> bankerCards,
        int playerPoints,
        int bankerPoints,
        String winner,
        boolean playerPair,
        boolean bankerPair,
        boolean bankerSix,
        int balanceAfter,
        String serverSeed,
        String seedCommit,
        LocalDateTime createdAt
) {
}
