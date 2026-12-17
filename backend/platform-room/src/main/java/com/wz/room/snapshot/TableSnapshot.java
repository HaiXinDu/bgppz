package com.wz.room.snapshot;

import com.wz.ai.bot.BotLevel;
import com.wz.common.bot.BotStyle;
import com.wz.ddzz.hand.GameMode;
import com.wz.deal.Swap;
import com.wz.room.model.HandRuntime;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 牌桌快照。只存「种子 + 置换日志 + 动作流水」而不是整桌牌，
 * 重启后按同一套规则重放即可还原，且体积很小。
 */
public record TableSnapshot(long tableId, String roomCode, int baseScore, int roundNo,
                            List<SeatSnapshot> seats, Long handId, String serverSeed,
                            List<Swap> swaps, List<ActionRecord> actions, long deadline,
                            boolean matchable, boolean practice, long waitingSince,
                            BotLevel botLevel, long savedAt, GameMode gameMode) {

    public TableSnapshot {
        gameMode = gameMode == null ? GameMode.CLASSIC : gameMode;
    }

    public TableSnapshot(long tableId, String roomCode, int baseScore, int roundNo,
                         List<SeatSnapshot> seats, Long handId, String serverSeed,
                         List<Swap> swaps, List<ActionRecord> actions, long deadline,
                         boolean matchable, boolean practice, long waitingSince,
                         BotLevel botLevel, long savedAt) {
        this(tableId, roomCode, baseScore, roundNo, seats, handId, serverSeed,
                swaps, actions, deadline, matchable, practice, waitingSince, botLevel, savedAt,
                GameMode.CLASSIC);
    }

    public static TableSnapshot of(Table table) {
        long now = System.currentTimeMillis();
        List<SeatSnapshot> seatSnapshots = table.seats().stream().map(SeatSnapshot::of).toList();
        HandRuntime hand = table.hand();
        if (hand == null) {
            return new TableSnapshot(table.id(), table.roomCode(), table.baseScore(),
                    table.roundNo(), seatSnapshots, null, null, List.of(), List.of(), 0,
                    table.matchable(), table.practice(), table.waitingSince(), table.botLevel(),
                    now, table.gameMode());
        }
        return new TableSnapshot(table.id(), table.roomCode(), table.baseScore(), table.roundNo(),
                seatSnapshots, hand.handId(), hand.deal().serverSeed(),
                hand.deal().swaps(), hand.actions(), hand.turnDeadline(),
                table.matchable(), table.practice(), table.waitingSince(), table.botLevel(),
                now, table.gameMode());
    }

    public record SeatSnapshot(int no, Long userId, String nickname, String sessionId,
                               boolean ready, boolean online, boolean robot, int score,
                               int timeoutCount, int totalGames,
                               List<Long> recentPolicyIds, Map<Long, Integer> todayPolicyHits,
                               String policyHitDate, boolean left, boolean disguised, BotStyle botStyle) {

        public SeatSnapshot {
            botStyle = botStyle != null ? botStyle : BotStyle.NORMAL;
        }

        public SeatSnapshot(int no, Long userId, String nickname, String sessionId,
                            boolean ready, boolean online, boolean robot, int score,
                            int timeoutCount, int totalGames,
                            List<Long> recentPolicyIds, Map<Long, Integer> todayPolicyHits,
                            String policyHitDate, boolean left, boolean disguised) {
            this(no, userId, nickname, sessionId, ready, online, robot, score,
                    timeoutCount, totalGames, recentPolicyIds, todayPolicyHits,
                    policyHitDate, left, disguised, BotStyle.NORMAL);
        }

        public SeatSnapshot(int no, Long userId, String nickname, String sessionId,
                            boolean ready, boolean online, boolean robot, int score,
                            int timeoutCount, int totalGames,
                            List<Long> recentPolicyIds, Map<Long, Integer> todayPolicyHits,
                            String policyHitDate, boolean left) {
            this(no, userId, nickname, sessionId, ready, online, robot, score,
                    timeoutCount, totalGames, recentPolicyIds, todayPolicyHits,
                    policyHitDate, left, false, BotStyle.NORMAL);
        }

        static SeatSnapshot of(Seat seat) {
            return new SeatSnapshot(seat.no(), seat.userId(), seat.nickname(), seat.sessionId(),
                    seat.ready(), seat.online(), seat.robot(), seat.score(),
                    seat.timeoutCount(), seat.totalGames(),
                    new ArrayList<>(seat.recentPolicyIds()),
                    new LinkedHashMap<>(seat.todayPolicyHits()), seat.policyHitDate(),
                    seat.left(), seat.disguised(), seat.botStyle());
        }
    }

    public record ActionRecord(String type, int seat, int score, List<String> cards) {

        public static ActionRecord bid(int seat, int score) {
            return new ActionRecord("BID", seat, score, List.of());
        }

        public static ActionRecord play(int seat, List<String> cards) {
            return new ActionRecord("PLAY", seat, 0, cards);
        }

        public static ActionRecord pass(int seat) {
            return new ActionRecord("PASS", seat, 0, List.of());
        }
    }
}
