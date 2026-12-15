package com.wz.boot.bot;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Repository
public class AiPlayerConfigRepository {

    private final JdbcTemplate jdbcTemplate;
    private volatile AiPlayerConfig cached;

    public AiPlayerConfigRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AiPlayerConfig get() {
        AiPlayerConfig current = cached;
        if (current != null) {
            return current;
        }
        AiPlayerConfig loaded = loadFromDb();
        cached = loaded;
        return loaded;
    }

    public synchronized AiPlayerConfig save(boolean enabled, boolean disguiseTables,
                                            int targetOnline, String activityLevel,
                                            Set<String> enabledGames, String updatedBy) {
        int clampedOnline = Math.max(0, Math.min(targetOnline, 64));
        String normalizedActivity = AiPlayerConfig.normalizeActivity(activityLevel);
        Set<String> filteredGames = enabledGames == null
                ? Set.of()
                : AiPlayerConfig.parseGames(String.join(",", enabledGames));
        LocalDateTime now = LocalDateTime.now();
        AiPlayerConfig next = new AiPlayerConfig(
                enabled, disguiseTables, clampedOnline, normalizedActivity, filteredGames,
                updatedBy == null ? "admin" : updatedBy, now);

        Timestamp ts = Timestamp.valueOf(now);
        int updated = jdbcTemplate.update(
                "UPDATE ai_bot_config SET enabled = ?, disguise_tables = ?, target_online = ?, "
                        + "activity_level = ?, enabled_games = ?, updated_by = ?, updated_at = ? WHERE id = 1",
                next.enabled() ? 1 : 0,
                next.disguiseTables() ? 1 : 0,
                next.targetOnline(),
                next.activityLevel(),
                next.enabledGamesCsv(),
                next.updatedBy(),
                ts);
        if (updated == 0) {
            jdbcTemplate.update(
                    "INSERT INTO ai_bot_config (id, enabled, disguise_tables, target_online, "
                            + "activity_level, enabled_games, updated_by, updated_at) "
                            + "VALUES (1, ?, ?, ?, ?, ?, ?, ?)",
                    next.enabled() ? 1 : 0,
                    next.disguiseTables() ? 1 : 0,
                    next.targetOnline(),
                    next.activityLevel(),
                    next.enabledGamesCsv(),
                    next.updatedBy(),
                    ts);
        }
        cached = next;
        return next;
    }

    public void invalidateCache() {
        cached = null;
    }

    private AiPlayerConfig loadFromDb() {
        List<AiPlayerConfig> rows = jdbcTemplate.query(
                "SELECT enabled, disguise_tables, target_online, activity_level, enabled_games, updated_by, updated_at "
                        + "FROM ai_bot_config WHERE id = 1",
                AiPlayerConfigRepository::map);
        if (rows.isEmpty()) {
            return AiPlayerConfig.defaults();
        }
        return rows.get(0);
    }

    private static AiPlayerConfig map(ResultSet rs, int rowNum) throws SQLException {
        Timestamp updatedAt = rs.getTimestamp("updated_at");
        return new AiPlayerConfig(
                rs.getBoolean("enabled"),
                rs.getBoolean("disguise_tables"),
                rs.getInt("target_online"),
                AiPlayerConfig.normalizeActivity(rs.getString("activity_level")),
                AiPlayerConfig.parseGames(rs.getString("enabled_games")),
                rs.getString("updated_by"),
                updatedAt == null ? LocalDateTime.now() : updatedAt.toLocalDateTime());
    }
}
