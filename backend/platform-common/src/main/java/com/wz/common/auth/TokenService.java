package com.wz.common.auth;

import java.util.Optional;

/**
 * 令牌校验出口。实现见 platform-auth 的 JwtService；
 * room 模块只依赖这个接口，避免反向依赖。
 */
public interface TokenService {

    String issue(long userId, String nickname, String role);

    Optional<Identity> verify(String token);

    record Identity(long userId, String nickname, String role, long issuedAtMillis) {

        public Identity(long userId, String nickname, String role) {
            this(userId, nickname, role, 0L);
        }

        public boolean admin() {
            return "ADMIN".equals(role) || "SUPER_ADMIN".equals(role);
        }
    }

    static TokenService rejectAll() {
        return new TokenService() {
            @Override
            public String issue(long userId, String nickname, String role) {
                throw new UnsupportedOperationException("当前未启用鉴权");
            }

            @Override
            public Optional<Identity> verify(String token) {
                return Optional.empty();
            }
        };
    }
}
