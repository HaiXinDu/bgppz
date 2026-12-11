package com.wz.boot;

import com.wz.common.exception.BizException;
import com.wz.score.recharge.PartnerClient;
import com.wz.score.recharge.PartnerSignature;
import com.wz.score.recharge.RechargeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "platform.recharge.enabled=true",
        "platform.recharge.app-id=test_app",
        "platform.recharge.app-secret=test_secret",
        "platform.recharge.api-base-url=http://127.0.0.1:1",
        "platform.recharge.pay-base-url=http://pay.example",
        "platform.recharge.callback-url=http://127.0.0.1:8081/api/recharge/callback",
        "platform.recharge.timeout-ms=200"
})
class RechargeFlowTest {

    private static final long USER_ID = 8201;
    private static final String APP_ID = "test_app";
    private static final String SECRET = "test_secret";
    private static final String PACKAGE = "wz_test_6";

    @Autowired
    private RechargeService rechargeService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private PartnerClient partnerClient;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_order WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_ID);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, '充值测试', 0, 'PLAYER', 'ACTIVE', NOW(), NOW())", USER_ID);
        jdbcTemplate.update(
                "INSERT IGNORE INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, "
                        + "enabled, sort_no, created_at, updated_at) "
                        + "VALUES (1401, ?, '6 元测试档', 600, 600, 0, 1, 1, NOW(), NOW())", PACKAGE);
        when(partnerClient.createOrder(anyString(), anyString(), anyString(), any(BigDecimal.class)))
                .thenReturn(new PartnerClient.PartnerOrder("AW_TEST_1", "pending"));
        when(partnerClient.createTicket(anyString(), anyString()))
                .thenReturn(new PartnerClient.TicketResult("ticket_test",
                        "http://pay.example/recharge?ticket=ticket_test&appId=test_app"));
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_order WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_package WHERE code = ?", PACKAGE);
    }

    @Test
    @DisplayName("下单返回支付地址，支付回调幂等加蛙币")
    void createsOrderAndCreditsOnce() {
        RechargeService.CreateOrderResult created = rechargeService.createOrder(USER_ID, PACKAGE);
        assertThat(created.payUrl()).contains("pay.example");
        assertThat(rechargeService.myOrders(USER_ID)).hasSize(1);

        String callback = """
                {"eventId":"EVT_TEST_1","appId":"test_app","eventType":"PAYMENT_SUCCEEDED",
                 "orderNo":"AW_TEST_1","partnerOrderNo":"%s","externalUserId":"8201",
                 "packageCode":"wz_test_6","amount":6.00,"currencyAmount":600}
                """.formatted(created.orderNo());
        String timestamp = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String signature = PartnerSignature.sign(SECRET, "POST", "/api/recharge/callback",
                timestamp, nonce, callback);

        rechargeService.handleCallback(callback, APP_ID, timestamp, nonce, signature);

        assertThat(coinOf(USER_ID)).isEqualTo(600);
        assertThat(orderStatus(created.orderNo())).isEqualTo("PAID");
        assertThat(ledgerCount(USER_ID)).isEqualTo(1);

        String secondNonce = UUID.randomUUID().toString().replace("-", "");
        String secondSignature = PartnerSignature.sign(SECRET, "POST", "/api/recharge/callback",
                timestamp, secondNonce, callback);
        rechargeService.handleCallback(callback, APP_ID, timestamp, secondNonce, secondSignature);

        assertThat(coinOf(USER_ID)).isEqualTo(600);
        assertThat(ledgerCount(USER_ID)).isEqualTo(1);
    }

    @Test
    @DisplayName("回调金额与订单不一致时拒绝加币")
    void rejectsAmountMismatch() {
        RechargeService.CreateOrderResult created = rechargeService.createOrder(USER_ID, PACKAGE);
        String callback = """
                {"eventId":"EVT_TEST_2","appId":"test_app","eventType":"PAYMENT_SUCCEEDED",
                 "orderNo":"AW_TEST_1","partnerOrderNo":"%s","externalUserId":"8201",
                 "packageCode":"wz_test_6","amount":1.00}
                """.formatted(created.orderNo());
        String timestamp = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String signature = PartnerSignature.sign(SECRET, "POST", "/api/recharge/callback",
                timestamp, nonce, callback);

        assertThatThrownBy(() -> rechargeService.handleCallback(
                callback, APP_ID, timestamp, nonce, signature))
                .isInstanceOf(BizException.class);
        assertThat(coinOf(USER_ID)).isZero();
    }

    private int coinOf(long userId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT coin_balance FROM app_user WHERE id = ?", Integer.class, userId);
        return value == null ? 0 : value;
    }

    private String orderStatus(String orderNo) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM recharge_order WHERE order_no = ?", String.class, orderNo);
    }

    private int ledgerCount(long userId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM coin_ledger WHERE user_id = ? AND source = 'RECHARGE'",
                Integer.class, userId);
        return value == null ? 0 : value;
    }
}
