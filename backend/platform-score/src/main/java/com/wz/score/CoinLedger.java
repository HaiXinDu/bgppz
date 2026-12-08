package com.wz.score;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 蛙币账户出口。余额与流水落库，排行榜同步由实现负责；
 * 牌桌只依赖本接口，测试可用 noop。
 */
public interface CoinLedger {

    int balanceOf(long userId);

    void ensureBalance(long userId, int amount);

    void chargeEntries(long tableId, int roundNo, int amount, Collection<Long> userIds);

    void refundEntries(long tableId, int roundNo, int amount, Collection<Long> userIds);

    void settle(long userId, long handId, int delta);

    int recharge(long userId, long orderId, int coin, String remark);

    int adjust(long userId, int delta, String operator, String remark);

    int grantInitial(long userId);

    List<Entry> recent(long userId, int limit);

    record Entry(String id, long userId, int delta, int balanceAfter, String source,
                 Long tableId, Long handId, Integer roundNo, String operator,
                 String remark, LocalDateTime createdAt) {
    }

    static CoinLedger noop() {
        return new CoinLedger() {
            @Override
            public int balanceOf(long userId) {
                return Integer.MAX_VALUE;
            }

            @Override
            public void ensureBalance(long userId, int amount) {
            }

            @Override
            public void chargeEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {
            }

            @Override
            public void refundEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {
            }

            @Override
            public void settle(long userId, long handId, int delta) {
            }

            @Override
            public int recharge(long userId, long orderId, int coin, String remark) {
                return 0;
            }

            @Override
            public int adjust(long userId, int delta, String operator, String remark) {
                return 0;
            }

            @Override
            public int grantInitial(long userId) {
                return 0;
            }

            @Override
            public List<Entry> recent(long userId, int limit) {
                return List.of();
            }
        };
    }
}
