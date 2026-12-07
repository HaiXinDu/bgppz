package com.wz.auth.mail;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * Resend 邮件服务。文档：POST https://api.resend.com/emails
 */
public class ResendMailService implements MailService {

    private static final Logger log = LoggerFactory.getLogger(ResendMailService.class);

    private final RestClient client;
    private final String from;

    public ResendMailService(String apiKey, String from) {
        this.from = from;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(5_000);
        requestFactory.setReadTimeout(10_000);
        this.client = RestClient.builder()
                .baseUrl("https://api.resend.com")
                .requestFactory(requestFactory)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
    }

    @Override
    public void send(String to, String subject, String html) {
        try {
            client.post()
                    .uri("/emails")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "from", from,
                            "to", List.of(to),
                            "subject", subject,
                            "html", html))
                    .retrieve()
                    .toBodilessEntity();
            log.info("邮件已发送 to={} subject={}", mask(to), subject);
        } catch (RestClientResponseException e) {
            log.error("Resend 返回错误 status={} body={}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new BizException(ErrorCode.INTERNAL, "邮件发送失败，请稍后重试");
        } catch (RuntimeException e) {
            log.error("调用 Resend 失败: {}", e.getMessage());
            throw new BizException(ErrorCode.INTERNAL, "邮件发送失败，请稍后重试");
        }
    }

    private String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
