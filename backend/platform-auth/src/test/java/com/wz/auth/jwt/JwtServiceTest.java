package com.wz.auth.jwt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    @Test
    @DisplayName("生产环境缺少密钥时拒绝启动")
    void rejectsBlankSecretInProduction() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> new JwtService("", 72, environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("platform.auth.secret");
    }

    @Test
    @DisplayName("生产环境拒绝过短密钥")
    void rejectsShortSecretInProduction() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> new JwtService("short-secret", 72, environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32");
    }

    @Test
    @DisplayName("开发环境允许默认密钥且令牌可正常校验")
    void allowsDevDefault() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("dev");

        JwtService service = new JwtService("", 72, environment);
        String token = service.issue(42, "测试", "PLAYER");

        assertThat(service.verify(token))
                .hasValueSatisfying(identity -> {
                    assertThat(identity.userId()).isEqualTo(42L);
                    assertThat(identity.issuedAtMillis()).isPositive();
                });
        assertThat(service.verify(token + ".")).isEmpty();
    }
}
