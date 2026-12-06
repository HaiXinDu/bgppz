package com.wz.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证全链路：验证码校验、注册、登录限流、找回密码。
 */
@SpringBootTest(properties = "platform.mail.resend-api-key=")
@AutoConfigureMockMvc
class AuthFlowTest {

    private static final Pattern EXPRESSION = Pattern.compile("(-?\\d+)\\s*([+-])\\s*(-?\\d+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    private record Challenge(String captchaId, int answer) {
    }

    private Challenge newCaptcha() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/captcha"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        String question = data.get("question").asText();
        Matcher matcher = EXPRESSION.matcher(question);
        assertThat(matcher.find()).isTrue();
        int left = Integer.parseInt(matcher.group(1));
        int right = Integer.parseInt(matcher.group(3));
        int answer = "+".equals(matcher.group(2)) ? left + right : left - right;
        return new Challenge(data.get("captchaId").asText(), answer);
    }

    private String body(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    @Test
    @DisplayName("注册 → 登录 → 重置密码全链路可用")
    void registerLoginAndReset() throws Exception {
        String username = "flow" + System.nanoTime() % 1_000_000;
        String email = username + "@example.com";

        // 验证码错误直接拒绝（业务异常统一走 HTTP 200 + 业务码）
        Challenge wrong = new Challenge("not-exist", 1);
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("username", username, "email", email,
                                "password", "secret123",
                                "captchaId", wrong.captchaId(), "captchaAnswer", wrong.answer()))))
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("验证码已过期，请刷新"));

        // 正常注册
        Challenge captcha = newCaptcha();
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("username", username, "email", email,
                                "nickname", "流程测试", "password", "secret123",
                                "captchaId", captcha.captchaId(), "captchaAnswer", captcha.answer()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.role").value("PLAYER"));

        // 邮箱重复注册被拒
        Challenge again = newCaptcha();
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("username", username + "x", "email", email,
                                "password", "secret123",
                                "captchaId", again.captchaId(), "captchaAnswer", again.answer()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40900));

        // 密码错误
        Challenge loginFail = newCaptcha();
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", username, "password", "wrongpass1",
                                "captchaId", loginFail.captchaId(), "captchaAnswer", loginFail.answer()))))
                .andExpect(jsonPath("$.code").value(40100))
                .andExpect(jsonPath("$.message").value("账号或密码错误"));

        // 用邮箱登录
        Challenge login = newCaptcha();
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", email, "password", "secret123",
                                "captchaId", login.captchaId(), "captchaAnswer", login.answer()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty());

        // 发送重置验证码（测试环境走日志邮件实现）
        Challenge sendCode = newCaptcha();
        mockMvc.perform(post("/api/auth/reset-code").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", username,
                                "captchaId", sendCode.captchaId(), "captchaAnswer", sendCode.answer()))))
                .andExpect(status().isOk());

        String code = redisTemplate.opsForValue().get("wz:reset:code:" + username);
        assertThat(code).isNotNull().matches("\\d{6}");

        // 验证码错误不能重置
        mockMvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", username, "code", "000000",
                                "newPassword", "newpass123"))))
                .andExpect(jsonPath("$.message").value("验证码错误"));

        // 正确验证码可以重置
        mockMvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", username, "code", code,
                                "newPassword", "newpass123"))))
                .andExpect(status().isOk());

        // 新密码可登录，旧密码失效
        Challenge newLogin = newCaptcha();
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", username, "password", "newpass123",
                                "captchaId", newLogin.captchaId(), "captchaAnswer", newLogin.answer()))))
                .andExpect(status().isOk());

        Challenge oldLogin = newCaptcha();
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("account", username, "password", "secret123",
                                "captchaId", oldLogin.captchaId(), "captchaAnswer", oldLogin.answer()))))
                .andExpect(jsonPath("$.code").value(40100));
    }

    @Test
    @DisplayName("弱密码与非法邮箱被参数校验拦住")
    void rejectsWeakPassword() throws Exception {
        Challenge captcha = newCaptcha();
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("username", "weakone", "email", "bad-email",
                                "password", "short",
                                "captchaId", captcha.captchaId(), "captchaAnswer", captcha.answer()))))
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("请输入有效的邮箱地址"));
    }
}
