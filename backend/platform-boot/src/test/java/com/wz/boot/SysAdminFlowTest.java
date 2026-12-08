package com.wz.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 超级管理员权限：分级访问、封禁、改角色立即生效、改分与重置密码。
 */
@SpringBootTest(properties = "platform.mail.resend-api-key=")
@AutoConfigureMockMvc
class SysAdminFlowTest {

    private static final Pattern EXPRESSION = Pattern.compile("(-?\\d+)\\s*([+-])\\s*(-?\\d+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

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

    private String register(String tag) throws Exception {
        JsonNode challenge = captcha();
        String username = "sa" + tag + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "nickname", "超管测试" + tag,
                                "password", "secret123",
                                "captchaId", challenge.get("captchaId").asText(),
                                "captchaAnswer", challenge.get("captchaAnswer").asInt()))))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).get("code").asInt()).isZero();
        return username;
    }

    private String userIdOf(String adminToken, String username) throws Exception {
        String body = mockMvc.perform(get("/api/sys/users?keyword=" + username)
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        JsonNode items = objectMapper.readTree(body).get("data").get("items");
        assertThat(items.size()).isEqualTo(1);
        return items.get(0).get("id").asText();
    }

    @Test
    @DisplayName("普通玩家无法访问管理接口，超级管理员可以")
    void roleSeparation() throws Exception {
        String username = register("A");
        String playerToken = login(username, "secret123");
        String adminToken = login("admin", "admin123456");

        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/policies").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isNumber());
    }

    @Test
    @DisplayName("封禁后无法登录，解封后恢复")
    void banAndUnban() throws Exception {
        String username = register("B");
        String adminToken = login("admin", "admin123456");
        String userId = userIdOf(adminToken, username);

        mockMvc.perform(post("/api/sys/users/" + userId + "/status?status=BANNED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(0));

        JsonNode challenge = captcha();
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", username,
                                "password", "secret123",
                                "captchaId", challenge.get("captchaId").asText(),
                                "captchaAnswer", challenge.get("captchaAnswer").asInt()))))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).get("message").asText()).contains("封禁");

        mockMvc.perform(post("/api/sys/users/" + userId + "/status?status=ACTIVE")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(0));
        login(username, "secret123");
    }

    @Test
    @DisplayName("改角色立即生效：旧令牌无需重新登录")
    void roleChangeTakesEffectImmediately() throws Exception {
        String username = register("C");
        String playerToken = login(username, "secret123");
        String adminToken = login("admin", "admin123456");
        String userId = userIdOf(adminToken, username);

        mockMvc.perform(post("/api/sys/users/" + userId + "/role?role=ADMIN")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(0));

        // 仍用玩家登录时拿到的旧令牌，应当已经具备管理员权限
        mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk());

        // 但依然进不了超级管理员接口
        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/sys/users/" + userId + "/role?role=PLAYER")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("改蛙币与重置密码可用，且不能操作自己")
    void coinAndPassword() throws Exception {
        String username = register("D");
        String adminToken = login("admin", "admin123456");
        String userId = userIdOf(adminToken, username);

        mockMvc.perform(post("/api/sys/users/" + userId + "/coin?delta=321&remark=test")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(0));

        String me = mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + login(username, "secret123")))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(me).get("data").get("coin").asInt()).isEqualTo(1321);

        String reset = mockMvc.perform(post("/api/sys/users/" + userId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        JsonNode resetData = objectMapper.readTree(reset).get("data");
        assertThat(resetData.get("emailSent").asBoolean()).isTrue();
        assertThat(resetData.has("password")).isFalse();

        String resetCode = redisTemplate.opsForValue().get("wz:reset:code:" + username);
        assertThat(resetCode).isNotNull().matches("\\d{6}");
        mockMvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", username,
                                "code", resetCode,
                                "newPassword", "resetpass123"))))
                .andExpect(jsonPath("$.code").value(0));
        login(username, "resetpass123");

        String adminId = userIdOf(adminToken, "admin");
        mockMvc.perform(post("/api/sys/users/" + adminId + "/role?role=PLAYER")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.message").value("不能修改自己的角色"));
        mockMvc.perform(post("/api/sys/users/" + adminId + "/status?status=BANNED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.message").value("不能封禁自己"));
    }

    @Test
    @DisplayName("在线牌桌可以列出并解散")
    void tableDissolve() throws Exception {
        String adminToken = login("admin", "admin123456");

        String created = mockMvc.perform(post("/api/tables")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        String tableId = objectMapper.readTree(created).get("data").get("tableId").asText();

        String list = mockMvc.perform(get("/api/sys/tables").header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        assertThat(list).contains(tableId);

        mockMvc.perform(post("/api/sys/tables/" + tableId + "/dissolve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(0));

        String after = mockMvc.perform(get("/api/sys/tables").header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        assertThat(after).doesNotContain(tableId);
    }
}
