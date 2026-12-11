package com.wz.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.score.recharge.PartnerSignature;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第三方平台开放充值：验签、绑定、查余额、发货加币、幂等与冲突。
 */
@SpringBootTest(properties = {
        "platform.open-api.enabled=true",
        "platform.open-api.apps.test-partner.secret=test_secret_123456",
        "platform.open-api.apps.test-partner.name=测试合作方"
})
@AutoConfigureMockMvc
class OpenApiFlowTest {

    private static final String APP_ID = "test-partner";
    private static final String SECRET = "test_secret_123456";
    private static final long USER_ID = 8401;
    private static final long OTHER_USER_ID = 8402;
    private static final String USERNAME = "openapi_test_user";
    private static final String OTHER_USERNAME = "openapi_other_user";
    private static final String PACKAGE = "wz_open_test";
    private static final String OTHER_PACKAGE = "wz_open_other";
    private static final String EXTERNAL = "ext_user_1";
    private static final String PARTNER_ORDER = "PO_20261210_001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id IN (?, ?)", USER_ID, OTHER_USER_ID);
        jdbcTemplate.update("DELETE FROM open_recharge_order WHERE app_id = ?", APP_ID);
        jdbcTemplate.update("DELETE FROM open_user_binding WHERE app_id = ?", APP_ID);
        jdbcTemplate.update("DELETE FROM app_user WHERE id IN (?, ?)", USER_ID, OTHER_USER_ID);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, username, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, '开放接口测试', 0, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_ID, USERNAME);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, username, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, '开放接口冲突用户', 0, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                OTHER_USER_ID, OTHER_USERNAME);
        jdbcTemplate.update(
                "INSERT IGNORE INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, "
                        + "enabled, sort_no, created_at, updated_at) "
                        + "VALUES (1601, ?, '6 元开放档', 600, 600, 0, 1, 1, NOW(), NOW())", PACKAGE);
        jdbcTemplate.update(
                "INSERT IGNORE INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, "
                        + "enabled, sort_no, created_at, updated_at) "
                        + "VALUES (1602, ?, '3 元开放档', 300, 300, 0, 1, 2, NOW(), NOW())", OTHER_PACKAGE);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM open_recharge_order WHERE app_id = ?", APP_ID);
        jdbcTemplate.update("DELETE FROM open_user_binding WHERE app_id = ?", APP_ID);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id IN (?, ?)", USER_ID, OTHER_USER_ID);
        jdbcTemplate.update("DELETE FROM app_user WHERE id IN (?, ?)", USER_ID, OTHER_USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_package WHERE code IN (?, ?)", PACKAGE, OTHER_PACKAGE);
    }

    @Test
    @DisplayName("开放接口必须带签名，签名后可查询档位")
    void requiresSignature() throws Exception {
        mockMvc.perform(get("/api/open/v1/packages"))
                .andExpect(status().isUnauthorized());

        String path = "/api/open/v1/packages";
        String body = mockMvc.perform(signed(get(path), "GET", path, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        JsonNode packages = objectMapper.readTree(body).get("data");
        boolean found = false;
        for (JsonNode item : packages) {
            if (PACKAGE.equals(item.get("code").asText())) {
                found = true;
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    @DisplayName("绑定、查余额、发货加币，重复发货不重复加币")
    void bindBalanceDeliverIdempotent() throws Exception {
        String bindBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL, "username", USERNAME));
        mockMvc.perform(signed(post("/api/open/v1/users/bind"), "POST", "/api/open/v1/users/bind", bindBody)
                        .contentType(MediaType.APPLICATION_JSON).content(bindBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(String.valueOf(USER_ID)))
                .andExpect(jsonPath("$.data.coin").value(0));

        String balancePath = "/api/open/v1/users/balance?externalUserId=" + EXTERNAL;
        mockMvc.perform(signed(get(balancePath), "GET", balancePath, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coin").value(0));

        String deliverBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL,
                "partnerOrderNo", PARTNER_ORDER,
                "packageCode", PACKAGE,
                "paidAmountFen", 600));
        String deliverPath = "/api/open/v1/recharge/deliver";
        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, deliverBody)
                        .contentType(MediaType.APPLICATION_JSON).content(deliverBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.coin").value(600))
                .andExpect(jsonPath("$.data.balance").value(600));

        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, deliverBody)
                        .contentType(MediaType.APPLICATION_JSON).content(deliverBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(600));

        assertThat(coinOf(USER_ID)).isEqualTo(600);
        assertThat(rechargeLedgerCount(USER_ID)).isEqualTo(1);

        String orderPath = "/api/open/v1/recharge/orders/" + PARTNER_ORDER;
        mockMvc.perform(signed(get(orderPath), "GET", orderPath, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.coin").value(600));
    }

    @Test
    @DisplayName("重复 Nonce、错误签名、未绑定用户都会被拒绝")
    void rejectsReplayWrongSignatureAndUnboundUser() throws Exception {
        String path = "/api/open/v1/packages";
        String timestamp = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        mockMvc.perform(signed(get(path), "GET", path, "", timestamp, nonce))
                .andExpect(status().isOk());
        mockMvc.perform(signed(get(path), "GET", path, "", timestamp, nonce))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get(path)
                        .header("X-Partner-Id", APP_ID)
                        .header("X-Timestamp", String.valueOf(System.currentTimeMillis()))
                        .header("X-Nonce", UUID.randomUUID().toString().replace("-", ""))
                        .header("X-Signature", "bad-signature"))
                .andExpect(status().isUnauthorized());

        String deliverBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", "not-bound",
                "partnerOrderNo", "PO_UNBOUND",
                "packageCode", PACKAGE));
        String deliverPath = "/api/open/v1/recharge/deliver";
        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, deliverBody)
                        .contentType(MediaType.APPLICATION_JSON).content(deliverBody))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("同一外部账号不能绑定不同站内用户，同一合作方订单不能换档位重复发货")
    void rejectsBindingAndOrderConflicts() throws Exception {
        String bindBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL, "username", USERNAME));
        mockMvc.perform(signed(post("/api/open/v1/users/bind"), "POST", "/api/open/v1/users/bind", bindBody)
                        .contentType(MediaType.APPLICATION_JSON).content(bindBody))
                .andExpect(status().isOk());

        String conflictBind = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL, "username", OTHER_USERNAME));
        mockMvc.perform(signed(post("/api/open/v1/users/bind"), "POST", "/api/open/v1/users/bind", conflictBind)
                        .contentType(MediaType.APPLICATION_JSON).content(conflictBind))
                .andExpect(status().isConflict());

        String deliverBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL,
                "partnerOrderNo", PARTNER_ORDER,
                "packageCode", PACKAGE));
        String deliverPath = "/api/open/v1/recharge/deliver";
        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, deliverBody)
                        .contentType(MediaType.APPLICATION_JSON).content(deliverBody))
                .andExpect(status().isOk());

        String conflictDeliver = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL,
                "partnerOrderNo", PARTNER_ORDER,
                "packageCode", OTHER_PACKAGE));
        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, conflictDeliver)
                        .contentType(MediaType.APPLICATION_JSON).content(conflictDeliver))
                .andExpect(status().isConflict());

        assertThat(coinOf(USER_ID)).isEqualTo(600);
        assertThat(rechargeLedgerCount(USER_ID)).isEqualTo(1);
    }

    @Test
    @DisplayName("开放接口支持自定义金额，重复订单号换金额会冲突")
    void customAmountDeliver() throws Exception {
        String bindBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL, "username", USERNAME));
        mockMvc.perform(signed(post("/api/open/v1/users/bind"), "POST", "/api/open/v1/users/bind", bindBody)
                        .contentType(MediaType.APPLICATION_JSON).content(bindBody))
                .andExpect(status().isOk());

        String configPath = "/api/open/v1/custom-config";
        mockMvc.perform(signed(get(configPath), "GET", configPath, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.minFen").value(100))
                .andExpect(jsonPath("$.data.maxFen").value(1000000));

        String deliverPath = "/api/open/v1/recharge/deliver";
        String customBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL,
                "partnerOrderNo", "PO_CUSTOM_001",
                "customAmountFen", 10_000));
        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, customBody)
                        .contentType(MediaType.APPLICATION_JSON).content(customBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.packageCode").value("custom"))
                .andExpect(jsonPath("$.data.coin").value(10_000))
                .andExpect(jsonPath("$.data.balance").value(10_000));

        String conflictBody = objectMapper.writeValueAsString(Map.of(
                "externalUserId", EXTERNAL,
                "partnerOrderNo", "PO_CUSTOM_001",
                "customAmountFen", 20_000));
        mockMvc.perform(signed(post(deliverPath), "POST", deliverPath, conflictBody)
                        .contentType(MediaType.APPLICATION_JSON).content(conflictBody))
                .andExpect(status().isConflict());

        assertThat(coinOf(USER_ID)).isEqualTo(10_000);
        assertThat(rechargeLedgerCount(USER_ID)).isEqualTo(1);
    }

    private MockHttpServletRequestBuilder signed(MockHttpServletRequestBuilder builder,
                                                 String method, String path, String body) {
        return signed(builder, method, path, body,
                String.valueOf(System.currentTimeMillis()),
                UUID.randomUUID().toString().replace("-", ""));
    }

    private MockHttpServletRequestBuilder signed(MockHttpServletRequestBuilder builder,
                                                 String method, String path, String body,
                                                 String timestamp, String nonce) {
        String signature = PartnerSignature.sign(SECRET, method, path, timestamp, nonce, body);
        return builder.header("X-Partner-Id", APP_ID)
                .header("X-Timestamp", timestamp)
                .header("X-Nonce", nonce)
                .header("X-Signature", signature);
    }

    private int coinOf(long userId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT coin_balance FROM app_user WHERE id = ?", Integer.class, userId);
        return value == null ? 0 : value;
    }

    private int rechargeLedgerCount(long userId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM coin_ledger WHERE user_id = ? AND source = 'RECHARGE'",
                Integer.class, userId);
        return value == null ? 0 : value;
    }
}
