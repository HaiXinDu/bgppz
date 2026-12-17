package com.wz.ai.bot;

import java.util.Locale;

/**
 * AI 打牌风格，与 AI 玩家池人设（CONSERVATIVE / NORMAL / BOLD）对齐。
 */
public enum BotStyle {
    CONSERVATIVE,
    NORMAL,
    BOLD;

    public static BotStyle parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return NORMAL;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "CONSERVATIVE" -> CONSERVATIVE;
            case "BOLD" -> BOLD;
            default -> NORMAL;
        };
    }
}
