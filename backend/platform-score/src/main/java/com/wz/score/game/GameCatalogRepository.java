package com.wz.score.game;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class GameCatalogRepository {

    private final JdbcTemplate jdbcTemplate;

    public GameCatalogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<GameConfig> findAll() {
        return jdbcTemplate.query(
                "SELECT game_code, name, category, route_path, description, enabled, coming_soon, "
                        + "min_bet, max_bet, max_payout, sort_no, updated_at "
                        + "FROM game_catalog ORDER BY sort_no ASC, game_code ASC",
                GameCatalogRepository::mapRow);
    }

    public Optional<GameConfig> findByCode(String gameCode) {
        if (gameCode == null || gameCode.isBlank()) {
            return Optional.empty();
        }
        List<GameConfig> rows = jdbcTemplate.query(
                "SELECT game_code, name, category, route_path, description, enabled, coming_soon, "
                        + "min_bet, max_bet, max_payout, sort_no, updated_at "
                        + "FROM game_catalog WHERE game_code = ?",
                GameCatalogRepository::mapRow, gameCode.trim());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public GameConfig requireConfig(String code) {
        return findByCode(code).orElseThrow(() ->
                new BizException(ErrorCode.GAME_DISABLED, "游戏未配置"));
    }

    public int updateConfig(String gameCode, boolean enabled, int minBet, int maxBet, int maxPayout) {
        return jdbcTemplate.update(
                "UPDATE game_catalog SET enabled = ?, min_bet = ?, max_bet = ?, max_payout = ?, updated_at = ? "
                        + "WHERE game_code = ?",
                enabled ? 1 : 0, minBet, maxBet, maxPayout, Timestamp.valueOf(LocalDateTime.now()), gameCode);
    }

    public Map<String, GameFinanceStat> financeStats() {
        String sql = """
                SELECT game_code,
                       COUNT(DISTINCT user_id) AS unique_players,
                       SUM(CASE WHEN source IN ('ENTRY','GAME_BET','BLACKJACK_BET','HOLDEM_ANTE')
                                THEN 1 ELSE 0 END) AS rounds,
                       SUM(CASE WHEN delta < 0 AND source IN
                                ('ENTRY','GAME_BET','BLACKJACK_BET','BLACKJACK_DOUBLE','HOLDEM_ANTE','HOLDEM_BET','SETTLE')
                                THEN -delta ELSE 0 END) AS total_bet,
                       SUM(CASE WHEN delta > 0 AND source IN
                                ('SETTLE','GAME_WIN','REFUND','BLACKJACK_WIN','HOLDEM_WIN')
                                THEN delta ELSE 0 END) AS total_payout
                FROM coin_ledger
                WHERE game_code IS NOT NULL AND game_code <> 'platform'
                GROUP BY game_code
                """;
        Map<String, GameFinanceStat> result = new LinkedHashMap<>();
        jdbcTemplate.query(sql, rs -> {
            String code = rs.getString("game_code");
            long rounds = rs.getLong("rounds");
            long players = rs.getLong("unique_players");
            long totalBet = rs.getLong("total_bet");
            long totalPayout = rs.getLong("total_payout");
            long houseNet = totalBet - totalPayout;
            double rtp = totalBet > 0 ? Math.round((totalPayout * 10000.0) / totalBet) / 100.0 : 0.0;
            result.put(code, new GameFinanceStat(code, rounds, players, totalBet, totalPayout, houseNet, rtp));
        });
        return result;
    }

    private static GameConfig mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp updatedAt = rs.getTimestamp("updated_at");
        return new GameConfig(
                rs.getString("game_code"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("route_path"),
                rs.getString("description"),
                rs.getBoolean("enabled"),
                rs.getBoolean("coming_soon"),
                rs.getInt("min_bet"),
                rs.getInt("max_bet"),
                rs.getInt("max_payout"),
                rs.getInt("sort_no"),
                updatedAt == null ? null : updatedAt.toLocalDateTime());
    }
}
