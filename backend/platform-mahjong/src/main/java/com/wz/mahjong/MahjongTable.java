package com.wz.mahjong;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public final class MahjongTable {

    private final long id;
    private final String roomCode;
    private final int baseScore;
    private final boolean matchable;
    private final boolean practice;
    private final List<MahjongSeat> seats = new ArrayList<>(MahjongGameState.SEAT_COUNT);
    private volatile String status = "WAITING";
    private volatile int roundNo;
    private volatile int dealerSeat;
    private volatile MahjongGameState game;
    private volatile boolean settledPersisted;
    private volatile long lastActiveAtMs;
    private volatile String botLevel = "HARD";

    @com.fasterxml.jackson.annotation.JsonCreator
    public MahjongTable(@com.fasterxml.jackson.annotation.JsonProperty("id") long id,
                        @com.fasterxml.jackson.annotation.JsonProperty("roomCode") String roomCode,
                        @com.fasterxml.jackson.annotation.JsonProperty("baseScore") int baseScore,
                        @com.fasterxml.jackson.annotation.JsonProperty("matchable") boolean matchable,
                        @com.fasterxml.jackson.annotation.JsonProperty("practice") boolean practice) {
        this.id = id;
        this.roomCode = roomCode;
        this.baseScore = baseScore;
        this.matchable = matchable;
        this.practice = practice;
        this.lastActiveAtMs = System.currentTimeMillis();
        for (int i = 0; i < MahjongGameState.SEAT_COUNT; i++) {
            seats.add(new MahjongSeat(i));
        }
    }

    public long id() { return id; }
    public String roomCode() { return roomCode; }
    public int baseScore() { return baseScore; }
    public boolean matchable() { return matchable; }
    public boolean practice() { return practice; }
    public List<MahjongSeat> seats() { return Collections.unmodifiableList(seats); }
    public MahjongSeat seat(int no) { return seats.get(no); }
    public String status() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int roundNo() { return roundNo; }
    public int nextRound() { return ++roundNo; }
    public int dealerSeat() { return dealerSeat; }
    public void setDealerSeat(int dealerSeat) { this.dealerSeat = dealerSeat; }
    public MahjongGameState game() { return game; }
    public void setGame(MahjongGameState game) { this.game = game; }
    public boolean settledPersisted() { return settledPersisted; }
    public void setSettledPersisted(boolean settledPersisted) { this.settledPersisted = settledPersisted; }
    public long lastActiveAtMs() { return lastActiveAtMs; }
    public void touch(long nowMs) { this.lastActiveAtMs = nowMs; }
    public String botLevel() { return (botLevel == null || botLevel.isBlank()) ? "HARD" : botLevel; }
    public void setBotLevel(String botLevel) {
        this.botLevel = (botLevel == null || botLevel.isBlank()) ? "HARD" : botLevel;
    }

    public Optional<MahjongSeat> findSeatByUserId(long userId) {
        return seats.stream().filter(s -> s.occupied() && s.userId() == userId).findFirst();
    }

    public Optional<MahjongSeat> firstFreeSeat() {
        return seats.stream().filter(s -> !s.occupied()).findFirst();
    }

    public int occupiedCount() {
        return (int) seats.stream().filter(MahjongSeat::occupied).count();
    }

    public int humanCount() {
        return (int) seats.stream().filter(s -> s.occupied() && !s.robot()).count();
    }

    public boolean allReady() {
        return seats.stream().allMatch(s -> s.occupied() && s.ready());
    }
}
