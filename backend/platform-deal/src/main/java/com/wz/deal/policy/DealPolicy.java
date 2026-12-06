package com.wz.deal.policy;

import java.util.Arrays;
import java.util.List;

/**
 * 发牌干预策略。targetType 支持 USER（指定用户）、NEWBIE（前 N 局）、USER_GROUP（预留）。
 */
public record DealPolicy(long id, String name, String gameCode, String targetType, String targetValue,
                         double targetWinrateMin, double targetWinrateMax, int maxSwaps,
                         int cooldownWindow, int cooldownMax, int dailyQuota, int priority,
                         boolean active) {

    public boolean matchesUser(long userId) {
        if (!"USER".equals(targetType)) {
            return false;
        }
        return parseIds().contains(userId);
    }

    public boolean matchesNewbie(int totalGames) {
        if (!"NEWBIE".equals(targetType)) {
            return false;
        }
        try {
            return totalGames < Integer.parseInt(targetValue.trim());
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private List<Long> parseIds() {
        return Arrays.stream(targetValue.split(","))
                .map(String::trim)
                .filter(text -> !text.isEmpty())
                .map(Long::parseLong)
                .toList();
    }
}
