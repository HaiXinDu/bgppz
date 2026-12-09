package com.wz.boot;

import com.wz.score.CoinLedger;
import com.wz.score.CoinService;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import com.wz.slot.SlotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 第 1 阶段端到端：游戏目录初始化、老虎机旋转扣款派奖、流水 game_code 记录与幂等。
 */
@SpringBootTest
class SlotFlowTest {

    private static final long USER_SLOT = 8201L;

    @Autowired
    private SlotService slotService;

    @Autowired
    private CoinService coinService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM slot_spin WHERE user_id = ?", USER_SLOT);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_SLOT);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_SLOT);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 1000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_SLOT, "SlotTester");
    }

    @Test
    @DisplayName("游戏目录包含5个游戏且老虎机旋转落库并记入game_code流水")
    void slotSpinAndCatalogFlow() {
        List<GameConfig> games = gameCatalogRepository.findAll();
        assertThat(games).extracting(GameConfig::gameCode)
                .contains("ddzz", "slot", "lottery", "roulette", "mahjong");

        SlotService.SlotSpinResponse res = slotService.spin(USER_SLOT, 50, "it-req-1");
        assertThat(res.betAmount()).isEqualTo(50);
        assertThat(res.balanceAfter()).isEqualTo(1000 - 50 + res.payoutAmount());

        // 同 clientReqId 重放不重复扣款
        SlotService.SlotSpinResponse replay = slotService.spin(USER_SLOT, 50, "it-req-1");
        assertThat(replay.spinId()).isEqualTo(res.spinId());
        assertThat(coinService.balanceOf(USER_SLOT)).isEqualTo(res.balanceAfter());

        List<CoinLedger.Entry> entries = coinService.recent(USER_SLOT, "slot", 10);
        assertThat(entries).isNotEmpty();
        assertThat(entries).allSatisfy(entry -> assertThat(entry.gameCode()).isEqualTo("slot"));
    }
}
