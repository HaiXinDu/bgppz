package com.wz.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.auth.rbac.RbacService;
import com.wz.auth.repo.UserRepository;
import com.wz.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RBAC 分权：默认角色矩阵、接口注解、自定义角色、敏感权限和最后一个超管保护。
 */
@SpringBootTest(properties = "platform.mail.resend-api-key=")
@AutoConfigureMockMvc
class RbacFlowTest {

    private static final Pattern EXPRESSION = Pattern.compile("(-?\\d+)\\s*([+-])\\s*(-?\\d+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RbacService rbacService;

    @Autowired
    private UserRepository userRepository;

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

    private String register(String tag) throws Exception {
        JsonNode challenge = captcha();
        String username = "rb" + tag + System.nanoTime();
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "nickname", "RBAC" + tag,
                                "password", "secret123",
                                "captchaId", challenge.get("captchaId").asText(),
                                "captchaAnswer", challenge.get("captchaAnswer").asInt()))))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).get("code").asInt()).isZero();
        return username;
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

    private String userIdOf(String adminToken, String username) throws Exception {
        String body = mockMvc.perform(get("/api/sys/users?keyword=" + username)
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        JsonNode items = objectMapper.readTree(body).get("data").get("items");
        assertThat(items.size()).isEqualTo(1);
        return items.get(0).get("id").asText();
    }

    private void assignRoles(String adminToken, String userId, List<String> roles) throws Exception {
        mockMvc.perform(put("/api/sys/users/" + userId + "/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roles", roles))))
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("超级管理员拥有全部后台权限，玩家无法访问")
    void superAdminAndPlayerSeparation() throws Exception {
        String adminToken = login("admin", "admin123456");
        String username = register("P");
        String playerToken = login(username, "secret123");

        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/sys/rbac/roles").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/policies").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("运营可配策略但不能操作总开关，审计只能读")
    void operatorAndAuditorPermissions() throws Exception {
        String adminToken = login("admin", "admin123456");

        String operator = register("O");
        String operatorId = userIdOf(adminToken, operator);
        assignRoles(adminToken, operatorId, List.of("OPERATOR"));
        String operatorToken = login(operator, "secret123");

        mockMvc.perform(get("/api/admin/policies").header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/kill-switch?enabled=true")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isForbidden());

        String auditor = register("A");
        String auditorId = userIdOf(adminToken, auditor);
        assignRoles(adminToken, auditorId, List.of("AUDITOR"));
        String auditorToken = login(auditor, "secret123");

        mockMvc.perform(get("/api/admin/policies").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/audits").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/policies")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("客服可管用户和牌桌，但不能读策略")
    void supportPermissions() throws Exception {
        String adminToken = login("admin", "admin123456");
        String support = register("S");
        String supportId = userIdOf(adminToken, support);
        assignRoles(adminToken, supportId, List.of("SUPPORT"));
        String supportToken = login(support, "secret123");

        String target = register("T");
        String targetId = userIdOf(adminToken, target);

        mockMvc.perform(get("/api/sys/users").header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sys/users/" + targetId + "/status?status=BANNED")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/admin/policies").header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("自定义角色只能获得非敏感权限")
    void customRoleAndSensitivePermission() throws Exception {
        String adminToken = login("admin", "admin123456");
        String code = "READONLY_" + System.nanoTime();

        mockMvc.perform(post("/api/sys/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", code,
                                "name", "只读角色",
                                "description", "测试",
                                "permissions", List.of("policy:read")))))
                .andExpect(jsonPath("$.code").value(0));

        String username = register("C");
        String userId = userIdOf(adminToken, username);
        assignRoles(adminToken, userId, List.of(code));
        String token = login(username, "secret123");

        mockMvc.perform(get("/api/admin/policies").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/policies")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/sys/rbac/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "SENS_" + System.nanoTime(),
                                "name", "敏感角色",
                                "permissions", List.of("system:config")))))
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    @DisplayName("内置角色不能删除，最后一个超级管理员不能被降权")
    void builtInAndLastSuperProtection() throws Exception {
        String adminToken = login("admin", "admin123456");

        mockMvc.perform(delete("/api/sys/rbac/roles/ADMIN")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value(40910));

        UserRepository.UserRow admin = userRepository.findByUsername("admin").orElseThrow();
        assertThatThrownBy(() -> rbacService.assignRoles(admin.id(), List.of("PLAYER"), "test"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("超级管理员");
    }
}
