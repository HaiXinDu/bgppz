package com.wz.common.bot;

import java.util.Locale;

/** 虚拟玩家档案中的决策风格，与牌桌难度相互独立。 */
public enum BotStyle {
    CONSERVATIVE, NORMAL, BOLD;

    public static BotStyle parse(String value) {
        if (value == null) {
            return NORMAL;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "CONSERVATIVE" -> CONSERVATIVE;
            case "BOLD" -> BOLD;
            default -> NORMAL;
        };
    }
}
