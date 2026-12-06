package com.wz.room.cluster;

import java.util.function.Supplier;

/**
 * 牌桌级分布式锁。单机部署用 none()，多实例部署用 Redis 实现。
 */
public interface TableLock {

    <T> T withLock(long tableId, Supplier<T> action);

    static TableLock none() {
        return new TableLock() {
            @Override
            public <T> T withLock(long tableId, Supplier<T> action) {
                return action.get();
            }
        };
    }
}
