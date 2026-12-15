package com.wz.bot;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "platform.ai-players")
public class AiPlayerProperties {

    private boolean schedulerEnabled = true;
    private long tickMs = 3000L;
    private long initialDelayMs = 10000L;
    private int minBotBalance = 600;
    private int topupTargetBalance = 4000;
    private int dailyWalletQuota = 10000;
    private int totalWalletQuota = 100000;

    public boolean isSchedulerEnabled() {
        return schedulerEnabled;
    }

    public void setSchedulerEnabled(boolean schedulerEnabled) {
        this.schedulerEnabled = schedulerEnabled;
    }

    public long getTickMs() {
        return tickMs;
    }

    public void setTickMs(long tickMs) {
        this.tickMs = Math.max(1000L, tickMs);
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public void setInitialDelayMs(long initialDelayMs) {
        this.initialDelayMs = Math.max(1000L, initialDelayMs);
    }

    public int getMinBotBalance() {
        return minBotBalance;
    }

    public void setMinBotBalance(int minBotBalance) {
        this.minBotBalance = Math.max(100, minBotBalance);
    }

    public int getTopupTargetBalance() {
        return topupTargetBalance;
    }

    public void setTopupTargetBalance(int topupTargetBalance) {
        this.topupTargetBalance = Math.max(500, topupTargetBalance);
    }

    public int getDailyWalletQuota() {
        return dailyWalletQuota;
    }

    public void setDailyWalletQuota(int dailyWalletQuota) {
        this.dailyWalletQuota = Math.max(0, dailyWalletQuota);
    }

    public int getTotalWalletQuota() {
        return totalWalletQuota;
    }

    public void setTotalWalletQuota(int totalWalletQuota) {
        this.totalWalletQuota = Math.max(0, totalWalletQuota);
    }
}
