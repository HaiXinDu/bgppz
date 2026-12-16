package com.wz.deal.policy;

import com.wz.ddzz.hand.GameMode;

import java.util.List;
import java.util.Locale;

/**
 * 发牌干预策略。targetType 支持 USER（指定用户）、NEWBIE（前 N 局）、ALL（全服玩家）、USER_GROUP（预留）。
 */
public record DealPolicy(long id, String name, String gameCode, String gameMode, String targetType,
                         String targetValue, double targetWinrateMin, double targetWinrateMax,
                         double hitRate, int maxSwaps, int cooldownWindow, int cooldownMax,
                         int dailyQuota, int priority, boolean active) {

    public static final String MODE_ALL = "ALL";
    public static final String MODE_CLASSIC = "CLASSIC";
    public static final String MODE_NO_SHUFFLE = "NO_SHUFFLE";

    public DealPolicy {
        gameMode = (gameMode == null || gameMode.isBlank())
                ? MODE_ALL
                : gameMode.trim().toUpperCase(Locale.ROOT);
    }

    public DealPolicy(long id, String name, String gameCode, String targetType, String targetValue,
                      double targetWinrateMin, double targetWinrateMax, double hitRate, int maxSwaps,
                      int cooldownWindow, int cooldownMax, int dailyQuota, int priority,
                      boolean active) {
        this(id, name, gameCode, MODE_ALL, targetType, targetValue,
                targetWinrateMin, targetWinrateMax, hitRate, maxSwaps,
                cooldownWindow, cooldownMax, dailyQuota, priority, active);
    }

    public DealPolicy(long id, String name, String gameCode, String targetType, String targetValue,
                      double targetWinrateMin, double targetWinrateMax, int maxSwaps,
                      int cooldownWindow, int cooldownMax, int dailyQuota, int priority,
                      boolean active) {
        this(id, name, gameCode, MODE_ALL, targetType, targetValue,
                targetWinrateMin, targetWinrateMax, 1.0, maxSwaps,
                cooldownWindow, cooldownMax, dailyQuota, priority, active);
    }

    public static boolean isSupportedGameMode(String raw) {
        if (raw == null) {
            return false;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return MODE_ALL.equals(normalized)
                || MODE_CLASSIC.equals(normalized)
                || MODE_NO_SHUFFLE.equals(normalized);
    }

    public boolean matchesGameMode(GameMode mode) {
        if (MODE_ALL.equals(gameMode)) {
            return true;
        }
        GameMode effective = mode == null ? GameMode.CLASSIC : mode;
        return gameMode.equals(effective.name());
    }

    public boolean matchesUser(long userId) {
        if (!"USER".equals(targetType)) {
            return false;
        }
        return parseIds().contains(userId);
    }

    public boolean matchesNewbie(int totalGames) {
        if (!"NEWBIE".equals(targetType) || targetValue == null || targetValue.isBlank()) {
            return false;
        }
        try {
            return totalGames < Integer.parseInt(targetValue.trim());
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public boolean matchesAll() {
        return "ALL".equals(targetType);
    }

    private List<Long> parseIds() {
        if (targetValue == null || targetValue.isBlank()) {
            return List.of();
        }
        List<Long> ids = new java.util.ArrayList<>();
        for (String token : targetValue.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                long id = Long.parseLong(trimmed);
                if (id > 0) {
                    ids.add(id);
                }
            } catch (NumberFormatException ignored) {
                // 跳过非法历史配置项，避免影响其他策略
            }
        }
        return ids;
    }
}
