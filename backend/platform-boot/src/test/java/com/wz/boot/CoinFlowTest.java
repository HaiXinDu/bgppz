package com.wz.boot;

import com.wz.common.exception.BizException;
import com.wz.score.CoinLedger;
import com.wz.score.CoinService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 蛙币账户端到端：注册赠送、底注扣除与退回、结算、后台调整和流水。
 */
@SpringBootTest
class CoinFlowTest {

    private static final long USER_A = 8101;
    private static final long USER_B = 8102;

    @Autowired
    private CoinService coinService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id IN (?, ?)", USER_A, USER_B);
        jdbcTemplate.update("DELETE FROM app_user WHERE id IN (?, ?)", USER_A, USER_B);
        insertUser(USER_A, 0);
        insertUser(USER_B, 1000);
    }

    @Test
    @DisplayName("注册赠送与后台调整都会更新余额并写入流水")
    void grantAndAdjust() {
        int balance = coinService.grantInitial(USER_A);
        assertThat(balance).isEqualTo(1000);

        int adjusted = coinService.adjust(USER_A, 200, "admin#1", "活动奖励");
        assertThat(adjusted).isEqualTo(1200);

        int deducted = coinService.adjust(USER_A, -300, "admin#1", "扣除");
        assertThat(deducted).isEqualTo(900);

        assertThatThrownBy(() -> coinService.adjust(USER_A, -1000, "admin#1", "扣超"))
                .isInstanceOf(BizException.class);

        List<CoinLedger.Entry> entries = coinService.recent(USER_A, 10);
        assertThat(entries).hasSize(3);
        assertThat(entries.get(0).source()).isEqualTo("ADMIN_ADJUST");
        assertThat(coinService.balanceOf(USER_A)).isEqualTo(900);
    }

    @Test
    @DisplayName("底注扣除余额不足时整批回滚，退款与结算按流水落库")
    void chargeRefundAndSettle() {
        jdbcTemplate.update("UPDATE app_user SET coin_balance = 5 WHERE id = ?", USER_A);

        assertThatThrownBy(() -> coinService.chargeEntries(9L, 1, 10, List.of(USER_A, USER_B)))
                .isInstanceOf(BizException.class);
        assertThat(coinService.balanceOf(USER_A)).isEqualTo(5);
        assertThat(coinService.balanceOf(USER_B)).isEqualTo(1000);
        assertThat(coinService.recent(USER_A, 10)).isEmpty();

        jdbcTemplate.update("UPDATE app_user SET coin_balance = 100 WHERE id = ?", USER_A);
        coinService.chargeEntries(9L, 1, 10, List.of(USER_A, USER_B));
        assertThat(coinService.balanceOf(USER_A)).isEqualTo(90);
        assertThat(coinService.balanceOf(USER_B)).isEqualTo(990);

        coinService.refundEntries(9L, 1, 10, List.of(USER_A, USER_B));
        assertThat(coinService.balanceOf(USER_A)).isEqualTo(100);
        assertThat(coinService.balanceOf(USER_B)).isEqualTo(1000);

        coinService.settle(USER_A, 77L, 30);
        assertThat(coinService.balanceOf(USER_A)).isEqualTo(130);
        assertThat(coinService.recent(USER_A, 10))
                .extracting(CoinLedger.Entry::source)
                .containsExactly("SETTLE", "REFUND", "ENTRY");
    }

    private void insertUser(long userId, int coin) {
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                userId, "玩家" + userId, coin);
    }
}
