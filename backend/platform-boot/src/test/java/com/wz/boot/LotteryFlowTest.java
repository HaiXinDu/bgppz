package com.wz.boot;

import com.wz.lottery.LotteryEngine;
import com.wz.lottery.LotteryRepository;
import com.wz.lottery.LotteryService;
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
 * 第 2 阶段端到端：双色球期号创建、投注扣款、幂等、立即开奖与批量兑奖落库。
 */
@SpringBootTest
class LotteryFlowTest {

    private static final long USER_LOTTERY = 8301L;

    @Autowired
    private LotteryService lotteryService;

    @Autowired
    private LotteryRepository lotteryRepository;

    @Autowired
    private LotteryEngine lotteryEngine;

    @Autowired
    private CoinService coinService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM lottery_ticket WHERE user_id = ?", USER_LOTTERY);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_LOTTERY);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_LOTTERY);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 1000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_LOTTERY, "LotteryTester");
    }

    @Test
    @DisplayName("双色球开放售卖、投注扣款幂等、开奖兑奖写入game_code=lottery流水")
    void lotteryBuyAndDrawFlow() {
        GameConfig cfg = gameCatalogRepository.findByCode("lottery").orElseThrow();
        assertThat(cfg.enabled()).isTrue();
        assertThat(cfg.comingSoon()).isFalse();

        LotteryService.LotteryConfigView view = lotteryService.config();
        String issueNo = view.currentIssue().issueNo();
        String seed = lotteryRepository.findByIssueNo(issueNo).orElseThrow().serverSeed();
        LotteryEngine.DrawResult draw = lotteryEngine.drawWithSeed(seed, issueNo);

        LotteryService.TicketView ticket = lotteryService.buyTicket(
                USER_LOTTERY, draw.redBalls(), draw.blueBall(), 1, "it-lottery-1");
        assertThat(ticket.balanceAfter()).isEqualTo(990);

        LotteryService.TicketView replay = lotteryService.buyTicket(
                USER_LOTTERY, draw.redBalls(), draw.blueBall(), 1, "it-lottery-1");
        assertThat(replay.ticketId()).isEqualTo(ticket.ticketId());

        LotteryService.IssueView settled = lotteryService.drawNow(issueNo);
        assertThat(settled.status()).isEqualTo("SETTLED");
        assertThat(settled.serverSeed()).isEqualTo(seed);
        assertThat(coinService.balanceOf(USER_LOTTERY)).isEqualTo(990 + 100_000);

        List<CoinLedger.Entry> ledger = coinService.recent(USER_LOTTERY, "lottery", 10);
        assertThat(ledger).extracting(CoinLedger.Entry::source).containsExactly("GAME_WIN", "GAME_BET");
    }
}
