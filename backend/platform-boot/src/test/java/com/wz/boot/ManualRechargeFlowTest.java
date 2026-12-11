package com.wz.boot;

import com.wz.common.exception.BizException;
import com.wz.score.recharge.RechargeApplicationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "platform.recharge.enabled=false",
        "platform.recharge.manual-enabled=true"
})
class ManualRechargeFlowTest {

    private static final long USER_ID = 8301;
    private static final String PACKAGE = "wz_manual_test";

    @Autowired
    private RechargeApplicationService applicationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_application WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_ID);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, '手工充值测试', 0, 'PLAYER', 'ACTIVE', NOW(), NOW())", USER_ID);
        jdbcTemplate.update(
                "INSERT IGNORE INTO recharge_package (id, code, name, price_fen, coin, bonus_coin, "
                        + "enabled, sort_no, created_at, updated_at) "
                        + "VALUES (1501, ?, '6 元手工档', 600, 600, 0, 1, 1, NOW(), NOW())", PACKAGE);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_application WHERE user_id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_ID);
        jdbcTemplate.update("DELETE FROM recharge_package WHERE code = ?", PACKAGE);
    }

    @Test
    @DisplayName("必须同意协议才能提交申请，审核通过只加一次蛙币")
    void appliesAndApprovesOnce() {
        assertThatThrownBy(() -> applicationService.apply(USER_ID, PACKAGE, false, null))
                .isInstanceOf(BizException.class);
        assertThat(applicationCount()).isZero();

        RechargeApplicationService.ApplyResult applied =
                applicationService.apply(USER_ID, PACKAGE, true, "测试备注");
        assertThat(applied.status()).isEqualTo("PENDING");
        assertThat(applied.applyNo()).startsWith("WZA");
        assertThat(applicationService.myApplications(USER_ID)).hasSize(1);

        RechargeApplicationService.AdminPage page =
                applicationService.adminPage("PENDING", applied.applyNo(), 20, 0);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).agreementVersion()).isEqualTo("v1");
        assertThat(page.summary().pending()).isGreaterThanOrEqualTo(1);

        long id = Long.parseLong(page.items().get(0).id());
        RechargeApplicationService.ReviewResult review =
                applicationService.approve(id, "tester#1", "已核对支付");
        assertThat(review.status()).isEqualTo("APPROVED");
        assertThat(review.coin()).isEqualTo(600);
        assertThat(review.balance()).isEqualTo(600);
        assertThat(coinOf(USER_ID)).isEqualTo(600);
        assertThat(rechargeLedgerCount()).isEqualTo(1);

        RechargeApplicationService.ReviewResult again =
                applicationService.approve(id, "tester#1", "重复点击");
        assertThat(again.balance()).isEqualTo(600);
        assertThat(coinOf(USER_ID)).isEqualTo(600);
        assertThat(rechargeLedgerCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("拒绝申请不发放蛙币，拒绝后可重复查看")
    void rejectsWithoutCoin() {
        RechargeApplicationService.ApplyResult applied =
                applicationService.apply(USER_ID, PACKAGE, true, null);
        RechargeApplicationService.AdminPage page =
                applicationService.adminPage("PENDING", applied.applyNo(), 20, 0);
        long id = Long.parseLong(page.items().get(0).id());

        RechargeApplicationService.ReviewResult review =
                applicationService.reject(id, "tester#1", "未收到支付");
        assertThat(review.status()).isEqualTo("REJECTED");
        assertThat(review.coin()).isZero();
        assertThat(coinOf(USER_ID)).isZero();
        assertThat(rechargeLedgerCount()).isZero();

        assertThat(applicationService.reject(id, "tester#1", "重复拒绝").status())
                .isEqualTo("REJECTED");
        assertThatThrownBy(() -> applicationService.approve(id, "tester#1", null))
                .isInstanceOf(BizException.class);
        assertThat(coinOf(USER_ID)).isZero();
    }

    @Test
    @DisplayName("同一用户最多保留 3 笔待审核申请")
    void limitsPendingApplications() {
        applicationService.apply(USER_ID, PACKAGE, true, null);
        applicationService.apply(USER_ID, PACKAGE, true, null);
        applicationService.apply(USER_ID, PACKAGE, true, null);

        assertThatThrownBy(() -> applicationService.apply(USER_ID, PACKAGE, true, null))
                .isInstanceOf(BizException.class);
        assertThat(applicationCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("自定义金额按整数元提交，审核通过后 1 元加 100 蛙币")
    void appliesCustomAmount() {
        RechargeApplicationService.ApplyResult applied =
                applicationService.apply(USER_ID, null, 10_000, true, "自定义 100 元");
        assertThat(applied.status()).isEqualTo("PENDING");
        assertThat(applied.packageName()).isEqualTo("自定义充值");
        assertThat(applied.amountFen()).isEqualTo(10_000);
        assertThat(applied.coin()).isEqualTo(10_000);

        RechargeApplicationService.AdminPage page =
                applicationService.adminPage("PENDING", applied.applyNo(), 20, 0);
        assertThat(page.items().get(0).packageCode()).isEqualTo("custom");
        long id = Long.parseLong(page.items().get(0).id());
        RechargeApplicationService.ReviewResult review =
                applicationService.approve(id, "tester#1", "自定义充值已核对");
        assertThat(review.coin()).isEqualTo(10_000);
        assertThat(review.balance()).isEqualTo(10_000);
        assertThat(coinOf(USER_ID)).isEqualTo(10_000);
        assertThat(rechargeLedgerCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("自定义金额必须是整数元且在配置区间内")
    void rejectsInvalidCustomAmount() {
        assertThatThrownBy(() -> applicationService.apply(USER_ID, null, 50, true, null))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> applicationService.apply(USER_ID, null, 10_050, true, null))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> applicationService.apply(USER_ID, null, 1_000_100, true, null))
                .isInstanceOf(BizException.class);
        assertThat(applicationCount()).isZero();
    }

    @Test
    @DisplayName("充值审核权限已授予 ADMIN，且允许角色编辑")
    void seedsAdminPermissions() {
        Integer granted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rbac_role_permission "
                        + "WHERE role_code = 'ADMIN' AND permission_code = 'recharge:manage'",
                Integer.class);
        Integer sensitive = jdbcTemplate.queryForObject(
                "SELECT sensitive_flag FROM rbac_permission WHERE code = 'recharge:manage'",
                Integer.class);
        assertThat(granted).isEqualTo(1);
        assertThat(sensitive).isZero();
    }

    private int applicationCount() {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recharge_application WHERE user_id = ?", Integer.class, USER_ID);
        return value == null ? 0 : value;
    }

    private int coinOf(long userId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT coin_balance FROM app_user WHERE id = ?", Integer.class, userId);
        return value == null ? 0 : value;
    }

    private int rechargeLedgerCount() {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM coin_ledger WHERE user_id = ? AND source = 'RECHARGE'",
                Integer.class, USER_ID);
        return value == null ? 0 : value;
    }
}
