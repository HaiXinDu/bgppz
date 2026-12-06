package com.wz.admin.repo;

import com.wz.deal.policy.DealPolicy;
import com.wz.room.service.DealPolicyProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 线上策略来源：每次开局实时读库，后台改完下一局即生效。
 */
@Repository
@Primary
public class JdbcDealPolicyProvider implements DealPolicyProvider {

    private final PolicyRepository policyRepository;

    public JdbcDealPolicyProvider(PolicyRepository policyRepository) {
        this.policyRepository = policyRepository;
    }

    @Override
    public List<DealPolicy> activePolicies() {
        return policyRepository.findActive();
    }
}
