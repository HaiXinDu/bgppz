package com.wz.auth.bootstrap;

import com.wz.auth.crypto.PasswordHasher;
import com.wz.auth.repo.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * 首次启动时创建管理员账号。默认密码仅用于开发，上线必须通过配置覆盖。
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository userRepository;
    private final Environment environment;

    @Value("${platform.admin.username:admin}")
    private String username;

    @Value("${platform.admin.password:}")
    private String password;

    public AdminBootstrap(UserRepository userRepository, Environment environment) {
        this.userRepository = userRepository;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username == null || username.isBlank()) {
            return;
        }
        if (password == null || password.isBlank()) {
            log.warn("未配置 platform.admin.password，跳过管理员初始化");
            return;
        }
        boolean devProfile = environment.acceptsProfiles(Profiles.of("dev", "test", "local"));
        if (!devProfile && "admin123456".equals(password)) {
            throw new IllegalStateException("生产环境禁止使用默认管理员密码 platform.admin.password");
        }
        var existing = userRepository.findByUsername(username);
        if (existing.isPresent()) {
            String role = existing.get().role();
            if (!"ADMIN".equals(role) && !"SUPER_ADMIN".equals(role)) {
                log.warn("账号 {} 已存在但不是管理员角色，后台将无法访问", username);
            }
            return;
        }
        long id = userRepository.create(username, username + "@local", "管理员",
                PasswordHasher.hash(password), "SUPER_ADMIN");
        log.warn("已初始化管理员账号 {}（id={}），请通过配置 platform.admin.password 修改默认密码", username, id);
    }
}
