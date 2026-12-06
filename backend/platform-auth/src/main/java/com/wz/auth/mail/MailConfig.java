package com.wz.auth.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

@Configuration
public class MailConfig {

    private static final Logger log = LoggerFactory.getLogger(MailConfig.class);

    @Bean
    public MailService mailService(
            @Value("${platform.mail.resend-api-key:}") String apiKey,
            @Value("${platform.mail.from:onboarding@resend.dev}") String from,
            @Value("${platform.mail.from-name:拾光牌桌}") String fromName,
            Environment environment) {
        if (apiKey == null || apiKey.isBlank()) {
            boolean devProfile = environment.acceptsProfiles(Profiles.of("dev", "test", "local"));
            if (!devProfile) {
                throw new IllegalStateException(
                        "生产环境必须配置 platform.mail.resend-api-key，禁止把邮件内容写入日志");
            }
            log.warn("未配置 platform.mail.resend-api-key，邮件将只打印到日志（仅限开发环境）");
            return new LoggingMailService();
        }
        log.info("邮件通道：Resend，发件人 {} <{}>", fromName, from);
        return new ResendMailService(apiKey.trim(), fromName + " <" + from + ">");
    }
}
