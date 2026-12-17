package com.wz.room.model;

import com.wz.common.bot.BotStyle;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

public final class Seat {

    private static final int DEFAULT_COOLDOWN_WINDOW = 20;
    private static final int MAX_COOLDOWN_HISTORY = 1_000;
    private static final String DATE_PATTERN = "yyyy-MM-dd";
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    private final int no;
    private Long userId;
    private String nickname;
    private String sessionId;
    private boolean ready;
    private boolean online;
    private boolean robot;
    private boolean disguised;
    private BotStyle botStyle = BotStyle.NORMAL;
    private boolean left;
    private int score;
    private int timeoutCount;
    private int totalGames;
    // 表情只在本桌实时播放，冷却随座位释放，不写入牌局快照。
    private long stickerReadyAt;
    private final Deque<Long> recentPolicyHits = new ArrayDeque<>();
    private final Map<Long, Integer> todayPolicyHits = new HashMap<>();
    private LocalDate policyHitDate = beijingDate();

    public Seat(int no) {
        this.no = no;
    }

    public void occupy(long userId, String nickname, String sessionId) {
        this.userId = userId;
        this.nickname = nickname;
        this.sessionId = sessionId;
        this.online = true;
        this.ready = false;
        this.robot = false;
        this.disguised = false;
        this.botStyle = BotStyle.NORMAL;
        this.left = false;
        this.timeoutCount = 0;
    }

    public void vacate() {
        stickerReadyAt = 0;
        this.userId = null;
        this.nickname = null;
        this.sessionId = null;
        this.online = false;
        this.ready = false;
        this.robot = false;
        this.disguised = false;
        this.botStyle = BotStyle.NORMAL;
        this.left = false;
        this.timeoutCount = 0;
        clearPolicyState();
    }

    public boolean occupied() {
        return userId != null;
    }

    public int no() {
        return no;
    }

    public boolean trySendSticker(long now) {
        if (now < stickerReadyAt) {
            return false;
        }
        stickerReadyAt = now + 3_000;
        return true;
    }

    public Long userId() {
        return userId;
    }

    public String nickname() {
        return nickname;
    }

    public String sessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public boolean ready() {
        return ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public boolean online() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    public boolean robot() {
        return robot;
    }

    public void setRobot(boolean robot) {
        this.robot = robot;
    }

    public boolean disguised() {
        return disguised;
    }

    public void setDisguised(boolean disguised) {
        this.disguised = disguised;
    }

    public BotStyle botStyle() {
        return botStyle;
    }

    public void setBotStyle(BotStyle style) {
        this.botStyle = userId != null && userId < 0 && style != null ? style : BotStyle.NORMAL;
    }

    public boolean left() {
        return left;
    }

    public void setLeft(boolean left) {
        this.left = left;
    }

    public int score() {
        return score;
    }

    public void addScore(int delta) {
        this.score += delta;
    }

    public int timeoutCount() {
        return timeoutCount;
    }

    public void increaseTimeout() {
        this.timeoutCount++;
    }

    public void resetTimeout() {
        this.timeoutCount = 0;
    }

    public int totalGames() {
        return totalGames;
    }

    public void increaseGames() {
        this.totalGames++;
    }

    /**
     * 记录本局命中的策略。-1 表示未命中，用于冷却窗口内的计数。
     */
    public void recordPolicy(long policyId) {
        rotatePolicyDayIfNeeded();
        recentPolicyHits.addLast(policyId);
        while (recentPolicyHits.size() > MAX_COOLDOWN_HISTORY) {
            recentPolicyHits.removeFirst();
        }
        if (policyId > 0) {
            todayPolicyHits.merge(policyId, 1, Integer::sum);
        }
    }

    public int recentHits(long policyId) {
        return recentHits(policyId, DEFAULT_COOLDOWN_WINDOW);
    }

    public int recentHits(long policyId, int window) {
        if (window <= 0) {
            return 0;
        }
        int count = 0;
        int inspected = 0;
        for (var iterator = recentPolicyHits.descendingIterator(); iterator.hasNext() && inspected < window;) {
            if (iterator.next() == policyId) {
                count++;
            }
            inspected++;
        }
        return count;
    }

    public int todayHits(long policyId) {
        rotatePolicyDayIfNeeded();
        return todayPolicyHits.getOrDefault(policyId, 0);
    }

    public String policyHitDate() {
        rotatePolicyDayIfNeeded();
        return policyHitDate.toString();
    }

    private void clearPolicyState() {
        recentPolicyHits.clear();
        todayPolicyHits.clear();
        policyHitDate = beijingDate();
    }

    public java.util.List<Long> recentPolicyIds() {
        return new java.util.ArrayList<>(recentPolicyHits);
    }

    public java.util.Map<Long, Integer> todayPolicyHits() {
        rotatePolicyDayIfNeeded();
        return new java.util.HashMap<>(todayPolicyHits);
    }

    public void restorePolicyState(java.util.List<Long> recent, java.util.Map<Long, Integer> today) {
        restorePolicyState(recent, today, null);
    }

    public void restorePolicyState(java.util.List<Long> recent, java.util.Map<Long, Integer> today,
                                   String hitDate) {
        recentPolicyHits.clear();
        if (recent != null) {
            recentPolicyHits.addAll(recent);
            while (recentPolicyHits.size() > MAX_COOLDOWN_HISTORY) {
                recentPolicyHits.removeFirst();
            }
        }
        todayPolicyHits.clear();
        if (today != null) {
            todayPolicyHits.putAll(today);
        }
        policyHitDate = parseDateOrToday(hitDate);
        rotatePolicyDayIfNeeded();
    }

    private void rotatePolicyDayIfNeeded() {
        LocalDate today = beijingDate();
        if (!today.equals(policyHitDate)) {
            todayPolicyHits.clear();
            policyHitDate = today;
        }
    }

    private static LocalDate beijingDate() {
        return LocalDate.now(BEIJING);
    }

    private static LocalDate parseDateOrToday(String value) {
        if (value == null || value.isBlank()) {
            return beijingDate();
        }
        try {
            return LocalDate.parse(value, DateTimeFormatter.ofPattern(DATE_PATTERN));
        } catch (RuntimeException ignored) {
            return beijingDate();
        }
    }

    public void restore(int score, int timeoutCount, int totalGames, boolean robot, boolean online) {
        this.score = score;
        this.timeoutCount = timeoutCount;
        this.totalGames = totalGames;
        this.robot = robot;
        this.online = online;
    }
}
