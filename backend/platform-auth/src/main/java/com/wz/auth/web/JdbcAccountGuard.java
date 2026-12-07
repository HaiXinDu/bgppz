package com.wz.auth.web;

import com.wz.auth.repo.UserRepository;
import com.wz.common.auth.AccountGuard;
import org.springframework.stereotype.Component;

import java.time.ZoneId;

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

    @Override
    public boolean isTokenValid(long userId, long issuedAtMillis) {
        return userRepository.findById(userId)
                .map(row -> {
                    if ("BANNED".equals(row.status())) {
                        return false;
                    }
                    if (row.passwordUpdatedAt() != null && issuedAtMillis > 0) {
                        long updatedAtMillis = row.passwordUpdatedAt()
                                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                        return issuedAtMillis >= updatedAtMillis;
                    }
                    return true;
                })
                .orElse(false);
    }
}
