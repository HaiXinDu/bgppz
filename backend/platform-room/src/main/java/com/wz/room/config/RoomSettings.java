package com.wz.room.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 牌桌匹配与机器人补位配置。默认等待 15 秒后为匹配桌补齐机器人，
 * 设为 0 或关闭开关即可完全禁用。
 */
@Component
@ConfigurationProperties(prefix = "platform.room")
public class RoomSettings {

    private boolean botFillEnabled = true;
    private int botFillSeconds = 15;

    public boolean isBotFillEnabled() {
        return botFillEnabled;
    }

    public void setBotFillEnabled(boolean botFillEnabled) {
        this.botFillEnabled = botFillEnabled;
    }

    public int getBotFillSeconds() {
        return botFillSeconds;
    }

    public void setBotFillSeconds(int botFillSeconds) {
        this.botFillSeconds = botFillSeconds;
    }
}
