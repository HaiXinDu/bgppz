package com.wz.score.game;

public record GameFinanceStat(
        String gameCode,
        long rounds,
        long uniquePlayers,
        long totalBet,
        long totalPayout,
        long houseNet,
        double actualRtp
) {

    public static GameFinanceStat empty(String gameCode) {
        return new GameFinanceStat(gameCode, 0L, 0L, 0L, 0L, 0L, 0.0);
    }
}
