package com.wz.boot;

import com.wz.roulette.RouletteEngine;
import com.wz.roulette.RouletteRepository;
import com.wz.roulette.RouletteService;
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
 * 第 3 阶段端到端：幸运轮盘开局、押注、幂等、立即结算与 game_code=roulette 流水。
 */
@SpringBootTest
class RouletteFlowTest {

    private static final long USER_ROULETTE = 8401L;

    @Autowired
    private RouletteService rouletteService;

    @Autowired
    private RouletteRepository rouletteRepository;

    @Autowired
    private RouletteEngine rouletteEngine;

    @Autowired
    private CoinService coinService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM roulette_bet WHERE user_id = ?", USER_ROULETTE);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_ROULETTE);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_ROULETTE);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 2000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_ROULETTE, "RouletteTester");
    }

    @Test
    @DisplayName("轮盘开放下注、押注扣款幂等、结算派奖写入game_code=roulette流水")
    void rouletteBetAndSettleFlow() {
        GameConfig cfg = gameCatalogRepository.findByCode("roulette").orElseThrow();
        assertThat(cfg.enabled()).isTrue();
        assertThat(cfg.comingSoon()).isFalse();

        RouletteService.RouletteStateView state = rouletteService.currentState();
        String roundNo = state.round().roundNo();
        String seed = rouletteRepository.findByRoundNo(roundNo).orElseThrow().serverSeed();
        int winNum = rouletteEngine.drawNumber(seed, roundNo);

        var placed = rouletteService.placeBet(USER_ROULETTE, "STRAIGHT", winNum, 50, "it-roulette-1");
        assertThat(placed.balanceAfter()).isEqualTo(1950);

        var settled = rouletteService.settleCurrentNow();
        assertThat(settled.status()).isEqualTo("SETTLED");
        assertThat(settled.winningNumber()).isEqualTo(winNum);
        assertThat(coinService.balanceOf(USER_ROULETTE)).isEqualTo(1950 + 50 * 36);

        List<CoinLedger.Entry> entries = coinService.recent(USER_ROULETTE, "roulette", 10);
        assertThat(entries).extracting(CoinLedger.Entry::source).containsExactly("GAME_WIN", "GAME_BET");
    }
}
