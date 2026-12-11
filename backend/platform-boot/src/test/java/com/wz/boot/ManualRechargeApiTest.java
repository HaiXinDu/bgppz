package com.wz.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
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
 * 站内手工充值的 HTTP 闭环：玩家同意协议提交申请，管理员通过后加蛙币，拒绝不加币。
 */
@SpringBootTest(properties = "platform.mail.resend-api-key=")
@AutoConfigureMockMvc
class ManualRechargeApiTest {

    private static final Pattern EXPRESSION = Pattern.compile("(-?\\d+)\\s*([+-])\\s*(-?\\d+)");
    private static final String PACKAGE = "wz_manual_api_test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<String> createdUsernames = new ArrayList<>();

    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT IGNORE INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, "
                        + "enabled, sort_no, created_at, updated_at) "
                        + "VALUES (1502, ?, '6 元接口档', 600, 600, 0, 1, 1, NOW(), NOW())", PACKAGE);
    }

    @AfterEach
    void tearDown() {
        for (String username : createdUsernames) {
            jdbcTemplate.update("DELETE FROM recharge_application WHERE user_id IN "
                    + "(SELECT id FROM app_user WHERE username = ?)", username);
            jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id IN "
                    + "(SELECT id FROM app_user WHERE username = ?)", username);
            jdbcTemplate.update("DELETE FROM control_audit WHERE user_id IN "
                    + "(SELECT id FROM app_user WHERE username = ?)", username);
            jdbcTemplate.update("DELETE FROM app_user WHERE username = ?", username);
        }
        createdUsernames.clear();
        jdbcTemplate.update("DELETE FROM recharge_package WHERE code = ?", PACKAGE);
    }

    @Test
    @DisplayName("玩家申请、管理员通过加币、拒绝不加币，玩家不能访问后台")
    void manualRechargeEndToEnd() throws Exception {
        String username = register();
        String playerToken = login(username, "secret123");
        long userId = me(playerToken).get("userId").asLong();
        jdbcTemplate.update("UPDATE app_user SET coin_balance = 0 WHERE id = ?", userId);

        mockMvc.perform(post("/api/recharge/applications")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "packageCode", PACKAGE, "agreed", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40000));

        String applyNo = apply(playerToken, "测试备注");
        mockMvc.perform(get("/api/admin/recharge/applications")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isForbidden());

        String adminToken = login("admin", "admin123456");
        String listBody = mockMvc.perform(get("/api/admin/recharge/applications?status=PENDING&keyword=" + applyNo)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].applyNo").value(applyNo))
                .andExpect(jsonPath("$.data.items[0].agreementVersion").value("v1"))
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(listBody).get("data").get("items").get(0).get("id").asText();

        mockMvc.perform(post("/api/admin/recharge/applications/" + id + "/approve")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("remark", "已核对"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.coin").value(600))
                .andExpect(jsonPath("$.data.balance").value(600));

        assertThat(me(playerToken).get("coin").asInt()).isEqualTo(600);
        mockMvc.perform(get("/api/recharge/applications")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(jsonPath("$.data[0].status").value("APPROVED"));

        String secondNo = apply(playerToken, null);
        String secondList = mockMvc.perform(get("/api/admin/recharge/applications?status=PENDING&keyword=" + secondNo)
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        String secondId = objectMapper.readTree(secondList).get("data").get("items").get(0).get("id").asText();

        mockMvc.perform(post("/api/admin/recharge/applications/" + secondId + "/reject")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "未收到支付"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        assertThat(me(playerToken).get("coin").asInt()).isEqualTo(600);
        mockMvc.perform(get("/api/recharge/applications")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(jsonPath("$.data[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.data[0].reviewRemark").value("未收到支付"));
    }

    @Test
    @DisplayName("自定义金额 100 元提交后，管理员通过到账 10000 蛙币")
    void customAmountEndToEnd() throws Exception {
        String username = register();
        String playerToken = login(username, "secret123");
        long userId = me(playerToken).get("userId").asLong();
        jdbcTemplate.update("UPDATE app_user SET coin_balance = 0 WHERE id = ?", userId);

        mockMvc.perform(get("/api/recharge/manual/config")
                        .header("Authorization", "Bearer " + playerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customEnabled").value(true))
                .andExpect(jsonPath("$.data.customMinFen").value(100))
                .andExpect(jsonPath("$.data.customMaxFen").value(1000000));

        String body = objectMapper.writeValueAsString(Map.of(
                "customAmountFen", 10_000, "agreed", true, "remark", "自定义 100 元"));
        String response = mockMvc.perform(post("/api/recharge/applications")
                        .header("Authorization", "Bearer " + playerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.packageName").value("自定义充值"))
                .andExpect(jsonPath("$.data.amountFen").value(10_000))
                .andExpect(jsonPath("$.data.coin").value(10_000))
                .andReturn().getResponse().getContentAsString();
        String applyNo = objectMapper.readTree(response).get("data").get("applyNo").asText();

        String adminToken = login("admin", "admin123456");
        String listBody = mockMvc.perform(get("/api/admin/recharge/applications?status=PENDING&keyword=" + applyNo)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].packageCode").value("custom"))
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(listBody).get("data").get("items").get(0).get("id").asText();

        mockMvc.perform(post("/api/admin/recharge/applications/" + id + "/approve")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("remark", "已核对"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(10_000));

        assertThat(me(playerToken).get("coin").asInt()).isEqualTo(10_000);
    }

    private String apply(String token, String remark) throws Exception {
        Map<String, Object> body = remark == null
                ? Map.of("packageCode", PACKAGE, "agreed", true)
                : Map.of("packageCode", PACKAGE, "agreed", true, "remark", remark);
        String response = mockMvc.perform(post("/api/recharge/applications")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("data").get("applyNo").asText();
    }

    private JsonNode me(String token) throws Exception {
        String body = mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("data");
    }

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

    private String register() throws Exception {
        JsonNode challenge = captcha();
        String username = "mr" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "nickname", "手工充值测试",
                                "password", "secret123",
                                "captchaId", challenge.get("captchaId").asText(),
                                "captchaAnswer", challenge.get("captchaAnswer").asInt()))))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).get("code").asInt()).isZero();
        createdUsernames.add(username);
        return username;
    }
}
