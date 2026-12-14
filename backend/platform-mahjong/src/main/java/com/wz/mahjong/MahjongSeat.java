package com.wz.mahjong;

public final class MahjongSeat {

    private final int no;
    private Long userId;
    private String nickname;
    private boolean robot;
    private boolean ready;
    private int score;

    @com.fasterxml.jackson.annotation.JsonCreator
    public MahjongSeat(@com.fasterxml.jackson.annotation.JsonProperty("no") int no) {
        this.no = no;
    }

    public int no() { return no; }
    public Long userId() { return userId; }
    public String nickname() { return nickname; }
    public boolean robot() { return robot; }
    public boolean ready() { return ready; }
    public int score() { return score; }
    public boolean occupied() { return userId != null; }

    public void sit(long userId, String nickname, boolean robot, boolean ready) {
        this.userId = userId;
        this.nickname = nickname;
        this.robot = robot;
        this.ready = ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public void addScore(int delta) {
        this.score += delta;
    }

    public void clear() {
        this.userId = null;
        this.nickname = null;
        this.robot = false;
        this.ready = false;
        this.score = 0;
    }
}
