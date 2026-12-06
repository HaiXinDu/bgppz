package com.wz.auth.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 未配置 Resend 密钥时的兜底实现：把邮件内容打到日志，便于本地联调。
 */
public class LoggingMailService implements MailService {

    private static final Logger log = LoggerFactory.getLogger(LoggingMailService.class);

    @Override
    public void send(String to, String subject, String html) {
        log.info("[MAIL-DEV] to={} subject={} html={}", to, subject, html);
    }
}
