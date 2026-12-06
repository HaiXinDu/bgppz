package com.wz.room.service;

import com.wz.deal.policy.DealPolicy;

import java.util.List;

/**
 * 当前生效的策略来源。默认空实现，由 platform-admin 提供数据库版本。
 */
public interface DealPolicyProvider {

    List<DealPolicy> activePolicies();

    static DealPolicyProvider empty() {
        return List::of;
    }
}
