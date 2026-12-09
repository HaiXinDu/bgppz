package com.wz.mahjong;

import java.time.LocalDateTime;
import java.util.List;

public interface MahjongRepository {

    void saveMatch(MahjongMatchRecord match, List<MahjongPlayerRecord> playerRecords);

    List<MahjongPlayerRecord> recentByUser(long userId, int limit);

    List<MahjongMatchRecord> recentMatches(int limit);

    record MahjongMatchRecord(
            long id,
            long tableId,
            String roomCode,
            int roundNo,
            boolean practice,
            int baseScore,
            int dealerSeat,
            Integer winnerSeat,
            Integer loserSeat,
            String winType,
            String fanSummary,
            int multiplier,
            String serverSeed,
            String seedCommit,
            String playersJson,
            LocalDateTime startedAt,
            LocalDateTime endedAt
    ) {
    }

    record MahjongPlayerRecord(
            long id,
            long matchId,
            long userId,
            String roomCode,
            int seatNo,
            boolean practice,
            int baseScore,
            String winType,
            String fanSummary,
            boolean won,
            int delta,
            LocalDateTime createdAt
    ) {
    }
}
