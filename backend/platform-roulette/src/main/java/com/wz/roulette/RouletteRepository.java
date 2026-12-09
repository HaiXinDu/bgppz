package com.wz.roulette;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface RouletteRepository {

    Optional<RouletteRound> findLatestRound();

    Optional<RouletteRound> findByRoundNo(String roundNo);

    Optional<String> findLatestRoundNoByPrefix(String prefix);

    List<RouletteRound> recentSettled(int limit);

    List<RouletteRound> recentAll(int limit);

    void insertRound(RouletteRound round);

    boolean tryTransitionToSpinning(long roundId, int winningNumber, String winningColor, LocalDateTime now);

    boolean tryMarkSettled(long roundId, int betCount, int totalBet, int totalPayout,
                           int winnerCount, LocalDateTime settledAt);

    void incrementRoundBet(long roundId, int betAmount, LocalDateTime now);

    void insertBet(RouletteBet bet);

    Optional<RouletteBet> findBetByUserAndReqId(long userId, String clientReqId);

    int sumUserBetInRound(long roundId, long userId);

    Map<String, Integer> sumPoolByBetKey(long roundId);

    List<RouletteBet> findPendingBetsByRound(long roundId);

    List<RouletteBet> findAllBetsByRound(long roundId);

    boolean settleBet(long betId, String status, int payoutAmount, LocalDateTime settledAt);

    List<RouletteBet> recentBetsByUser(long userId, int limit);
}
