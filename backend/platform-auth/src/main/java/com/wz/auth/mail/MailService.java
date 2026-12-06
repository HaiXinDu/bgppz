package com.wz.auth.mail;

/**
 * 事务邮件出口。没有配置密钥时退化为日志实现，方便本地开发与测试。
 */
public interface MailService {

    void send(String to, String subject, String html);
}
