package com.wz.ddzz.hand;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;

import java.util.Locale;

/**
 * 斗地主玩法模式：经典模式与不洗牌模式。
 */
public enum GameMode {

    CLASSIC("经典模式"),
    NO_SHUFFLE("不洗牌模式");

    private final String label;

    GameMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static GameMode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return CLASSIC;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "CLASSIC" -> CLASSIC;
            case "NO_SHUFFLE", "NOSHUFFLE" -> NO_SHUFFLE;
            default -> throw new BizException(ErrorCode.BAD_REQUEST, "不支持的斗地主模式: " + raw);
        };
    }

    public static GameMode parseOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return CLASSIC;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "NO_SHUFFLE", "NOSHUFFLE" -> NO_SHUFFLE;
            default -> CLASSIC;
        };
    }
}
