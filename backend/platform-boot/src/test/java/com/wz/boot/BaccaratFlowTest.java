package com.wz.boot;

import com.wz.baccarat.BaccaratService;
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
 * 第 6 阶段端到端：百家乐目录开放、多区投注结算落库、幂等重放与 game_code='baccarat' 流水记录。
 */
@SpringBootTest
class BaccaratFlowTest {

    private static final long USER_BACC = 8701L;

    @Autowired
    private BaccaratService baccaratService;

    @Autowired
    private CoinService coinService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM baccarat_round WHERE user_id = ?", USER_BACC);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_BACC);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_BACC);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 1000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_BACC, "BaccaratTester");
    }

    @Test
    @DisplayName("游戏目录开放 baccarat 且下注开奖落库记入 game_code='baccarat' 流水")
    void baccaratDealAndLedgerFlow() {
        GameConfig cfg = gameCatalogRepository.findByCode("baccarat").orElseThrow();
        assertThat(cfg.enabled()).isTrue();
        assertThat(cfg.comingSoon()).isFalse();

        List<BaccaratService.BetInput> bets = List.of(
                new BaccaratService.BetInput("BANKER", 50),
                new BaccaratService.BetInput("PLAYER_PAIR", 20));

        BaccaratService.RoundView round = baccaratService.deal(USER_BACC, bets, "it-bacc-1");
        assertThat(round.totalBet()).isEqualTo(70);
        assertThat(coinService.balanceOf(USER_BACC)).isEqualTo(round.balanceAfter());

        BaccaratService.RoundView replay = baccaratService.deal(USER_BACC, bets, "it-bacc-1");
        assertThat(replay.roundId()).isEqualTo(round.roundId());
        assertThat(coinService.balanceOf(USER_BACC)).isEqualTo(round.balanceAfter());

        List<CoinLedger.Entry> entries = coinService.recent(USER_BACC, "baccarat", 10);
        assertThat(entries).isNotEmpty();
        assertThat(entries).allSatisfy(entry -> assertThat(entry.gameCode()).isEqualTo("baccarat"));
    }
}
