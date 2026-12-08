package com.wz.boot;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.play.Play;
import com.wz.room.model.Table;
import com.wz.room.model.TableStatus;
import com.wz.room.service.TableService;
import com.wz.score.ScoreBoard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端：真实 Spring 容器 + 真实 MySQL + 真实 Redis + 真实 Flyway 迁移。
 * 走完整流程：入座 → 准备 → 发牌 → 叫地主 → 出牌 → 结算 → 落库 → 入榜。
 */
@SpringBootTest
class PlatformIntegrationTest {

    private static final long USER_A = 7001;
    private static final long USER_B = 7002;
    private static final long USER_C = 7003;

    @Autowired
    private TableService tableService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ScoreBoard scoreBoard;

    @Test
    @DisplayName("三名玩家打完一局，发牌与出牌落库且蛙币入榜")
    void fullHandIsPersisted() {
        ensureUsers();
        Table table = tableService.createTable(1);
        tableService.join(table.id(), USER_A, "甲", "sess-a");
        tableService.join(table.id(), USER_B, "乙", "sess-b");
        tableService.join(table.id(), USER_C, "丙", "sess-c");
        for (int seat = 0; seat < 3; seat++) {
            tableService.ready(table.id(), seat, table.seat(seat).userId(), true);
        }

        assertThat(table.status()).isEqualTo(TableStatus.PLAYING);

        RuleBotStrategy bot = new RuleBotStrategy(BotLevel.NORMAL, 20260101L);
        int steps = 0;
        while (steps++ < 600 && table.status() == TableStatus.PLAYING) {
            HandState state = table.hand().state();
            int seat = state.currentSeat();
            if (state.status() == HandStatus.BIDDING) {
                tableService.bid(table.id(), seat, table.seat(seat).userId(), 3);
                continue;
            }
            int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
            Play choice = bot.choose(new BotContext(seat, state.handOf(seat), state.lastPlay(),
                    state.lastPlaySeat(), state.landlordSeat(), sizes));
            if (choice.isPass()) {
                tableService.pass(table.id(), seat, table.seat(seat).userId());
            } else {
                tableService.play(table.id(), seat, table.seat(seat).userId(),
                        choice.cards().stream().map(Card::code).toList());
            }
        }

        assertThat(table.status()).isEqualTo(TableStatus.SETTLE);
        long handId = table.hand().handId();

        Long sessions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM game_session WHERE hand_id = ?", Long.class, handId);
        assertThat(sessions).isEqualTo(3);

        List<Map<String, Object>> seeds = jdbcTemplate.queryForList(
                "SELECT deal_seed, deal_seed_commit FROM game_session WHERE hand_id = ? LIMIT 1", handId);
        assertThat(seeds).hasSize(1);
        assertThat((String) seeds.get(0).get("deal_seed")).hasSize(64);

        Long plays = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM play_record WHERE hand_id = ?", Long.class, handId);
        assertThat(plays).isPositive();

        Map<String, Object> hand = jdbcTemplate.queryForMap(
                "SELECT status, landlord_seat, multiplier FROM game_hand WHERE id = ?", handId);
        assertThat(hand.get("status")).isEqualTo("SETTLE");
        assertThat(hand.get("landlord_seat")).isNotNull();

        assertThat(scoreBoard.rank("ddzz", USER_A)).isNotNull();
        assertThat(scoreBoard.top("ddzz", 10)).isNotEmpty();
    }

    /**
     * 固定测试用户可能已存在，保证每轮开局前余额足够扣底注。
     */
    private void ensureUsers() {
        for (long userId : List.of(USER_A, USER_B, USER_C)) {
            jdbcTemplate.update(
                    "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                            + "VALUES (?, ?, 100, 'PLAYER', 'ACTIVE', NOW(), NOW()) "
                            + "ON DUPLICATE KEY UPDATE coin_balance = GREATEST(coin_balance, 100), updated_at = NOW()",
                    userId, "玩家" + userId);
        }
    }
}
