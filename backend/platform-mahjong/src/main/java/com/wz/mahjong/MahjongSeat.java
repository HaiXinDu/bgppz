package com.wz.mahjong;

public final class MahjongSeat {

    private final int no;
    private Long userId;
    private String nickname;
    private boolean robot;
    private boolean disguised;
    private String botStyle = "NORMAL";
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
    public boolean disguised() { return disguised; }
    public String botStyle() { return (botStyle == null || botStyle.isBlank()) ? "NORMAL" : botStyle; }
    public boolean ready() { return ready; }
    public int score() { return score; }
    public boolean occupied() { return userId != null; }

    public void sit(long userId, String nickname, boolean robot, boolean ready) {
        sit(userId, nickname, robot, ready, false);
    }

    public void sit(long userId, String nickname, boolean robot, boolean ready, boolean disguised) {
        sit(userId, nickname, robot, ready, disguised, "NORMAL");
    }

    public void sit(long userId, String nickname, boolean robot, boolean ready, boolean disguised, String botStyle) {
        this.userId = userId;
        this.nickname = nickname;
        this.robot = robot;
        this.disguised = disguised;
        this.botStyle = (botStyle == null || botStyle.isBlank()) ? "NORMAL" : botStyle;
        this.ready = ready;
    }

    public void setBotStyle(String botStyle) {
        this.botStyle = (botStyle == null || botStyle.isBlank()) ? "NORMAL" : botStyle;
    }

    public void setDisguised(boolean disguised) {
        this.disguised = disguised;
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
        this.disguised = false;
        this.botStyle = "NORMAL";
        this.ready = false;
        this.score = 0;
    }
}
