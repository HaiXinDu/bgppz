package com.wz.boot;

import com.wz.blackjack.BlackjackService;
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
 * 第 5 阶段端到端：21 点目录与预留目录、开局发牌扣款、停牌结算派奖、流水 game_code='blackjack'。
 */
@SpringBootTest
class BlackjackFlowTest {

    private static final long USER_BJ = 8601L;

    @Autowired
    private BlackjackService blackjackService;

    @Autowired
    private CoinService coinService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM blackjack_hand WHERE user_id = ?", USER_BJ);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_BJ);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_BJ);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 1000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_BJ, "BlackjackTester");
    }

    @Test
    @DisplayName("游戏目录包含 blackjack/baccarat/holdem 且 21 点完整开局停牌结算落库")
    void blackjackStartStandAndLedgerFlow() {
        List<GameConfig> games = gameCatalogRepository.findAll();
        assertThat(games).extracting(GameConfig::gameCode)
                .contains("blackjack", "baccarat", "holdem");

        BlackjackService.HandView start = blackjackService.start(USER_BJ, 50, "it-bj-1");
        BlackjackService.HandView replay = blackjackService.start(USER_BJ, 50, "it-bj-1");
        assertThat(replay.handId()).isEqualTo(start.handId());

        BlackjackService.HandView finalView = "PLAYING".equals(start.status())
                ? blackjackService.stand(USER_BJ, Long.parseLong(start.handId()))
                : start;

        assertThat(finalView.status()).isEqualTo("SETTLED");
        assertThat(finalView.serverSeed()).isNotBlank();
        assertThat(coinService.balanceOf(USER_BJ)).isEqualTo(finalView.balanceAfter());

        List<CoinLedger.Entry> entries = coinService.recent(USER_BJ, "blackjack", 10);
        assertThat(entries).isNotEmpty();
        assertThat(entries).allSatisfy(entry -> assertThat(entry.gameCode()).isEqualTo("blackjack"));
    }
}
