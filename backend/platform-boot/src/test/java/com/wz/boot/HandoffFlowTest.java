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

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "platform.mail.resend-api-key=")
@AutoConfigureMockMvc
class HandoffFlowTest {

    private static final Pattern EXPRESSION = Pattern.compile("(-?\\d+)\\s*([+-])\\s*(-?\\d+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode captcha() throws Exception {
        String body = mockMvc.perform(get("/api/auth/captcha"))
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(body).get("data");
        Matcher matcher = EXPRESSION.matcher(data.get("question").asText());
        assertThat(matcher.find()).isTrue();
        int left = Integer.parseInt(matcher.group(1));
        int right = Integer.parseInt(matcher.group(3));
        int answer = "+".equals(matcher.group(2)) ? left + right : left - right;
        return objectMapper.createObjectNode()
                .put("captchaId", data.get("captchaId").asText())
                .put("captchaAnswer", answer);
    }

    private String login(String account, String password) throws Exception {
        JsonNode challenge = captcha();
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", account,
                                "password", password,
                                "captchaId", challenge.get("captchaId").asText(),
                                "captchaAnswer", challenge.get("captchaAnswer").asInt()))))
                .andReturn().getResponse().getContentAsString();
        JsonNode payload = objectMapper.readTree(body);
        assertThat(payload.get("code").asInt()).isZero();
        return payload.get("data").get("token").asText();
    }

    @Test
    @DisplayName("一次性交接码只能兑换一次，兑换后令牌可用")
    void handoffIsSingleUse() throws Exception {
        String token = login("admin", "admin123456");

        String codeBody = mockMvc.perform(post("/api/auth/handoff")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        String code = objectMapper.readTree(codeBody).get("data").get("code").asText();
        assertThat(code).isNotBlank();

        String exchangeBody = mockMvc.perform(post("/api/auth/handoff/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        String exchanged = objectMapper.readTree(exchangeBody).get("data").get("token").asText();
        assertThat(exchanged).isNotBlank();

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + exchanged))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/handoff/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", code))))
                .andExpect(jsonPath("$.code").value(40100));
    }
}
