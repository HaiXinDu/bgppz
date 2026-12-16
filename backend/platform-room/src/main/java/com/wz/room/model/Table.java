package com.wz.room.model;

import com.wz.ai.bot.BotLevel;
import com.wz.ddzz.hand.GameMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public final class Table {

    private final long id;
    private final String roomCode;
    private final int baseScore;
    private final List<Seat> seats;
    private final boolean matchable;
    private final BotLevel botLevel;
    private final boolean practice;
    private final GameMode gameMode;
    private volatile TableStatus status = TableStatus.WAITING;
    private volatile HandRuntime hand;
    private volatile int roundNo;
    private volatile long waitingSince;
    private volatile long lastSyncedAt;

    public Table(long id, String roomCode, int baseScore, int seatCount) {
        this(id, roomCode, baseScore, seatCount, false, BotLevel.NORMAL, false, GameMode.CLASSIC);
    }

    public Table(long id, String roomCode, int baseScore, int seatCount,
                 boolean matchable, BotLevel botLevel) {
        this(id, roomCode, baseScore, seatCount, matchable, botLevel, false, GameMode.CLASSIC);
    }

    public Table(long id, String roomCode, int baseScore, int seatCount,
                 boolean matchable, BotLevel botLevel, boolean practice) {
        this(id, roomCode, baseScore, seatCount, matchable, botLevel, practice, GameMode.CLASSIC);
    }

    public Table(long id, String roomCode, int baseScore, int seatCount,
                 boolean matchable, BotLevel botLevel, boolean practice, GameMode gameMode) {
        this.id = id;
        this.roomCode = roomCode;
        this.baseScore = baseScore;
        this.matchable = matchable;
        this.botLevel = botLevel == null ? BotLevel.NORMAL : botLevel;
        this.practice = practice;
        this.gameMode = gameMode == null ? GameMode.CLASSIC : gameMode;
        this.waitingSince = System.currentTimeMillis();
        this.seats = new ArrayList<>(seatCount);
        for (int index = 0; index < seatCount; index++) {
            seats.add(new Seat(index));
        }
    }

    public long id() {
        return id;
    }

    public String roomCode() {
        return roomCode;
    }

    public int baseScore() {
        return baseScore;
    }

    public boolean matchable() {
        return matchable;
    }

    public BotLevel botLevel() {
        return botLevel;
    }

    public boolean practice() {
        return practice;
    }

    public GameMode gameMode() {
        return gameMode;
    }

    public long lastSyncedAt() {
        return lastSyncedAt;
    }

    public void setLastSyncedAt(long lastSyncedAt) {
        this.lastSyncedAt = lastSyncedAt;
    }

    public List<Seat> seats() {
        return Collections.unmodifiableList(seats);
    }

    public Seat seat(int no) {
        return seats.get(no);
    }

    public TableStatus status() {
        return status;
    }

    public void setStatus(TableStatus status) {
        this.status = status;
        if (status == TableStatus.WAITING) {
            this.waitingSince = System.currentTimeMillis();
        }
    }

    public HandRuntime hand() {
        return hand;
    }

    public void setHand(HandRuntime hand) {
        this.hand = hand;
    }

    public int roundNo() {
        return roundNo;
    }

    public int nextRound() {
        return ++roundNo;
    }

    public void setRoundNo(int roundNo) {
        this.roundNo = roundNo;
    }

    public long waitingSince() {
        return waitingSince;
    }

    public void setWaitingSince(long waitingSince) {
        this.waitingSince = waitingSince;
    }

    public int occupiedCount() {
        return (int) seats.stream().filter(Seat::occupied).count();
    }

    public int humanCount() {
        return (int) seats.stream()
                .filter(Seat::occupied)
                .filter(seat -> seat.userId() != null && seat.userId() > 0)
                .count();
    }

    public boolean hasOnlineHuman() {
        return seats.stream()
                .filter(Seat::occupied)
                .anyMatch(seat -> seat.userId() != null && seat.userId() > 0 && seat.online());
    }

    public Optional<Seat> firstFreeSeat() {
        return seats.stream().filter(seat -> !seat.occupied()).findFirst();
    }

    public Optional<Seat> firstBotSeat() {
        return seats.stream()
                .filter(Seat::occupied)
                .filter(Seat::robot)
                .filter(seat -> seat.userId() != null && seat.userId() < 0)
                .findFirst();
    }

    public boolean allSeated() {
        return seats.stream().allMatch(Seat::occupied);
    }

    public boolean allReady() {
        return seats.stream().allMatch(seat -> seat.occupied() && seat.ready());
    }
}
