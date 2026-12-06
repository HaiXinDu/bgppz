package com.wz.deal.policy;

/**
 * 全局开关。实现方可以从 Redis 或配置中心读取，出问题时秒级回落纯随机发牌。
 */
public interface KillSwitch {

    boolean enabled();

    static KillSwitch alwaysOn() {
        return () -> true;
    }

    static KillSwitch alwaysOff() {
        return () -> false;
    }
}
