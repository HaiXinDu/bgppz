package com.wz.boot;

import com.wz.holdem.HoldemService;
import com.wz.score.CoinLedger;
import com.wz.score.CoinService;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 第 7 阶段端到端：德州扑克目录开放、四街过牌摊牌落库与 game_code='holdem' 流水记录。
 */
@SpringBootTest
class HoldemFlowTest {

    private static final long USER_HOLDEM = 8801L;

    @Autowired
    private HoldemService holdemService;

    @Autowired
    private CoinService coinService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM holdem_hand WHERE user_id = ?", USER_HOLDEM);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_HOLDEM);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_HOLDEM);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 1000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_HOLDEM, "HoldemTester");
    }

    @Test
    @DisplayName("游戏目录开放 holdem 且四街摊牌落库并记录 game_code='holdem' 流水")
    void holdemFullHandAndLedgerFlow() {
        GameConfig cfg = gameCatalogRepository.findByCode("holdem").orElseThrow();
        assertThat(cfg.enabled()).isTrue();
        assertThat(cfg.comingSoon()).isFalse();

        HoldemService.HandView start = holdemService.start(USER_HOLDEM, 50, "it-holdem-1");
        HoldemService.HandView replay = holdemService.start(USER_HOLDEM, 50, "it-holdem-1");
        assertThat(replay.handId()).isEqualTo(start.handId());

        long handId = Long.parseLong(start.handId());
        holdemService.check(USER_HOLDEM, handId);
        holdemService.check(USER_HOLDEM, handId);
        holdemService.check(USER_HOLDEM, handId);
        HoldemService.HandView showdown = holdemService.check(USER_HOLDEM, handId);

        assertThat(showdown.status()).isEqualTo("SETTLED");
        assertThat(showdown.street()).isEqualTo("SHOWDOWN");
        assertThat(showdown.serverSeed()).isNotBlank();
        assertThat(coinService.balanceOf(USER_HOLDEM)).isEqualTo(showdown.balanceAfter());

        List<CoinLedger.Entry> entries = coinService.recent(USER_HOLDEM, "holdem", 10);
        assertThat(entries).isNotEmpty();
        assertThat(entries).allSatisfy(entry -> assertThat(entry.gameCode()).isEqualTo("holdem"));
    }
}
