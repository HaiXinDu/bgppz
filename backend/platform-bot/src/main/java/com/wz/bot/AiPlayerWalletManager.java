package com.wz.bot;

import com.wz.score.CoinLedger;
import com.wz.score.game.GameCodes;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * AI 模拟玩家专用钱包与额度管理器：
 * 每名 AI 玩家拥有独立的「每日补币额度」与「累计总额度」，
 * 账户余额不足且当日或总额度耗尽时，拒绝继续补币并通知调度器切换至其他有余额的 AI 账号。
 */
@Component
public class AiPlayerWalletManager {

    private final CoinLedger coinLedger;
    private final AiPlayerProperties properties;
    private final Map<Long, WalletUsage> usages = new ConcurrentHashMap<>();

    public AiPlayerWalletManager(CoinLedger coinLedger, AiPlayerProperties properties) {
        this.coinLedger = coinLedger;
        this.properties = properties;
    }

    /**
     * 尝试保证指定 AI 账号满足最低可用余额；
     * 若余额已够直接返回，若余额不足且专用钱包仍有日/总额度则补币，
     * 若日额度或总额度已耗尽导致无法满足 {@code minNeeded}，返回 empty 触发切换账号。
     */
    public OptionalInt tryEnsureFunds(long userId, int minNeeded) {
        WalletUsage usage = usages.computeIfAbsent(userId, k -> new WalletUsage(today()));
        synchronized (usage) {
            // 手动补币和调度可能同时触发，必须在同一把锁内读取最新余额并核销额度。
            int balance = coinLedger.balanceOf(userId);
            if (balance >= Math.max(properties.getMinBotBalance(), minNeeded)) {
                return OptionalInt.of(balance);
            }
            usage.rollDateIfNeeded(today());
            int remainingAllowance = remainingAllowance(usage);
            if (remainingAllowance <= 0 || (long) balance + remainingAllowance < minNeeded) {
                return balance >= minNeeded ? OptionalInt.of(balance) : OptionalInt.empty();
            }

            long target = Math.max(properties.getTopupTargetBalance(), (long) minNeeded + 1000);
            int jitter = ThreadLocalRandom.current().nextInt(0, 1200);
            long desired = Math.max(Math.max(500L, (long) minNeeded - balance), target - balance + jitter);
            int topup = (int) Math.min(Math.min(desired, remainingAllowance), Integer.MAX_VALUE - (long) balance);
            if (topup <= 0) {
                return balance >= minNeeded ? OptionalInt.of(balance) : OptionalInt.empty();
            }

            String bizId = "bot:topup:" + userId + ":" + UUID.randomUUID().toString().substring(0, 8);
            int after = coinLedger.credit(userId, topup, GameCodes.PLATFORM, bizId, "BOT_TOPUP", "AI模拟玩家专用钱包补币");
            usage.recordTopup(topup);
            return OptionalInt.of(after);
        }
    }

    /**
     * 判断该 AI 玩家当前账户余额或专用钱包剩余额度是否仍足够参与游戏。
     */
    public boolean canPlay(long userId, int minNeeded) {
        int balance = coinLedger.balanceOf(userId);
        if (balance >= minNeeded) {
            return true;
        }
        WalletUsage usage = usages.get(userId);
        if (usage == null) {
            int allowance = Math.min(properties.getDailyWalletQuota(), properties.getTotalWalletQuota());
            return (long) balance + allowance >= minNeeded;
        }
        synchronized (usage) {
            usage.rollDateIfNeeded(today());
            return (long) balance + remainingAllowance(usage) >= minNeeded;
        }
    }

    public int remainingDailyQuota(long userId) {
        WalletUsage usage = usages.get(userId);
        if (usage == null) {
            return properties.getDailyWalletQuota();
        }
        synchronized (usage) {
            usage.rollDateIfNeeded(today());
            return Math.max(0, properties.getDailyWalletQuota() - usage.dailyUsed);
        }
    }

    public int remainingTotalQuota(long userId) {
        WalletUsage usage = usages.get(userId);
        if (usage == null) {
            return properties.getTotalWalletQuota();
        }
        synchronized (usage) {
            return Math.max(0, properties.getTotalWalletQuota() - usage.totalUsed);
        }
    }

    private int remainingAllowance(WalletUsage usage) {
        int dailyRem = Math.max(0, properties.getDailyWalletQuota() - usage.dailyUsed);
        int totalRem = Math.max(0, properties.getTotalWalletQuota() - usage.totalUsed);
        return Math.min(dailyRem, totalRem);
    }

    protected LocalDate today() {
        return LocalDate.now();
    }

    private static final class WalletUsage {
        private LocalDate date;
        private int dailyUsed;
        private int totalUsed;

        private WalletUsage(LocalDate date) {
            this.date = date;
        }

        private void rollDateIfNeeded(LocalDate now) {
            if (!now.equals(this.date)) {
                this.date = now;
                this.dailyUsed = 0;
            }
        }

        private void recordTopup(int amount) {
            this.dailyUsed += amount;
            this.totalUsed += amount;
        }
    }
}
