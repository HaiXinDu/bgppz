package com.wz.boot;

import com.wz.mahjong.MahjongService;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 第 4 阶段端到端：欢乐麻将开放状态、好友房创建、人机补位与落库校验。
 */
@SpringBootTest
class MahjongFlowTest {

    private static final long USER_MJ = 8501L;

    @Autowired
    private MahjongService mahjongService;

    @Autowired
    private GameCatalogRepository gameCatalogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM mahjong_player_record WHERE user_id = ?", USER_MJ);
        jdbcTemplate.update("DELETE FROM coin_ledger WHERE user_id = ?", USER_MJ);
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", USER_MJ);
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, coin_balance, role, status, created_at, updated_at) "
                        + "VALUES (?, ?, 1000, 'PLAYER', 'ACTIVE', NOW(), NOW())",
                USER_MJ, "MjTester");
    }

    @Test
    @DisplayName("麻将开放售卖且好友房补齐人机后正常开局")
    void mahjongFriendRoomAndBots() {
        GameConfig cfg = gameCatalogRepository.findByCode("mahjong").orElseThrow();
        assertThat(cfg.enabled()).isTrue();
        assertThat(cfg.comingSoon()).isFalse();

        MahjongService.MahjongTableView created = mahjongService.createFriendRoom(USER_MJ, "MjTester", 5);
        assertThat(created.status()).isEqualTo("WAITING");
        assertThat(created.roomCode()).hasSize(6);

        MahjongService.MahjongTableView started = mahjongService.fillBotsAndStart(Long.parseLong(created.tableId()), USER_MJ);
        assertThat(started.status()).isEqualTo("PLAYING");
        assertThat(started.seats()).allSatisfy(s -> assertThat(s.occupied()).isTrue());

        mahjongService.dissolveTable(Long.parseLong(started.tableId()));
    }
}
