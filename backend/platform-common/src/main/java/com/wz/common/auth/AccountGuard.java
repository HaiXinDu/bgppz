package com.wz.common.auth;

/**
 * 账号可用性检查。放在 common 里，房间模块不必依赖账号模块。
 */
public interface AccountGuard {

    boolean isActive(long userId);

    default boolean isTokenValid(long userId, long issuedAtMillis) {
        return isActive(userId);
    }
}
