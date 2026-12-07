package com.wz.room.service;

import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.PolicyContext;

import java.util.List;

/**
 * 用户维度的发牌策略统计：累计局数、近期冷却窗口命中次数、当日命中次数。
 * 按 userId 维度记录而非绑定到单张牌桌座位，避免换桌清零。
 */
public interface UserPolicyStatsStore {

    PolicyContext contextOf(long userId, List<DealPolicy> activePolicies);

    void recordGame(long userId, long hitPolicyId);

    static UserPolicyStatsStore inMemory() {
        return new InMemoryUserPolicyStatsStore();
    }
}
