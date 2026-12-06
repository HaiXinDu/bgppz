package com.wz.auth.web;

import com.wz.auth.repo.UserRepository;
import com.wz.common.auth.AccountGuard;
import org.springframework.stereotype.Component;

@Component
public class JdbcAccountGuard implements AccountGuard {

    private final UserRepository userRepository;

    public JdbcAccountGuard(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public boolean isActive(long userId) {
        return userRepository.findById(userId)
                .map(row -> !"BANNED".equals(row.status()))
                .orElse(false);
    }
}
