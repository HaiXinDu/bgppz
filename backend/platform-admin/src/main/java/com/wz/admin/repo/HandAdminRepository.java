package com.wz.admin.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class HandAdminRepository {

    private final JdbcTemplate jdbcTemplate;

    public HandAdminRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 最近对局列表，带上玩家昵称与是否被干预，供复盘页直接点选。
     */
    public List<Map<String, Object>> recentHands(int limit, int offset) {
        return jdbcTemplate.queryForList("""
                SELECT CAST(h.id AS CHAR)       AS id,
                       CAST(h.table_id AS CHAR) AS table_id,
                       h.round_no,
                       h.status,
                       h.landlord_seat,
                       h.multiplier,
                       h.base_score,
                       h.started_at,
                       h.ended_at,
                       COUNT(s.id)                    AS player_count,
                       COALESCE(SUM(s.is_synthetic), 0) AS synthetic_count,
                       GROUP_CONCAT(u.nickname ORDER BY s.seat_no SEPARATOR '、') AS players
                FROM game_hand h
                         LEFT JOIN game_session s ON s.hand_id = h.id
                         LEFT JOIN app_user u ON u.id = s.user_id
                GROUP BY h.id
                ORDER BY h.started_at DESC
                LIMIT ? OFFSET ?
                """, Math.min(limit, 100), Math.max(offset, 0));
    }

    public long countHands() {
        Long value = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM game_hand", Long.class);
        return value == null ? 0 : value;
    }

    public long countSessionsByUser(long userId) {
        Long value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM game_session WHERE user_id = ?", Long.class, userId);
        return value == null ? 0 : value;
    }

    public long countAlertsByUser(long userId) {
        Long value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM distribution_alert WHERE user_id = ?", Long.class, userId);
        return value == null ? 0 : value;
    }

    /**
     * 某个用户最近的对局，用于用户详情页。
     */
    public List<Map<String, Object>> recentHandsByUser(long userId, int limit) {
        return jdbcTemplate.queryForList("""
                SELECT CAST(h.id AS CHAR)       AS id,
                       CAST(h.table_id AS CHAR) AS table_id,
                       h.round_no,
                       h.status,
                       h.multiplier,
                       h.started_at,
                       s.is_synthetic,
                       s.deal_policy_id
                FROM game_session s
                         JOIN game_hand h ON h.id = s.hand_id
                WHERE s.user_id = ?
                ORDER BY s.started_at DESC
                LIMIT ?
                """, userId, Math.min(limit, 50));
    }

    /**
     * 近 N 天按天聚合：对局数、发牌局数、被干预局数、出牌次数。
     * 缺数据的日期补 0，前端画图时不用再兜底。
     */
    public List<Map<String, Object>> trend(int days) {
        int span = Math.max(days, 1);
        LocalDate from = LocalDate.now().minusDays(span - 1L);
        Timestamp since = Timestamp.valueOf(from.atStartOfDay());

        Map<String, Map<String, Object>> buckets = new LinkedHashMap<>();
        for (int i = 0; i < span; i++) {
            String date = from.plusDays(i).toString();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date);
            row.put("hands", 0L);
            row.put("sessions", 0L);
            row.put("synthetic", 0L);
            row.put("plays", 0L);
            buckets.put(date, row);
        }

        jdbcTemplate.query("""
                        SELECT DATE(started_at) AS d, COUNT(*) AS c
                        FROM game_hand WHERE started_at >= ? GROUP BY d
                        """, rs -> {
                    merge(buckets, rs.getString("d"), "hands", rs.getLong("c"));
                }, since);

        jdbcTemplate.query("""
                        SELECT DATE(started_at) AS d, COUNT(*) AS c,
                               COALESCE(SUM(is_synthetic), 0) AS s
                        FROM game_session WHERE started_at >= ? GROUP BY d
                        """, rs -> {
                    merge(buckets, rs.getString("d"), "sessions", rs.getLong("c"));
                    merge(buckets, rs.getString("d"), "synthetic", rs.getLong("s"));
                }, since);

        jdbcTemplate.query("""
                        SELECT DATE(created_at) AS d, COUNT(*) AS c
                        FROM play_record WHERE created_at >= ? GROUP BY d
                        """, rs -> {
                    merge(buckets, rs.getString("d"), "plays", rs.getLong("c"));
                }, since);

        return new ArrayList<>(buckets.values());
    }

    private void merge(Map<String, Map<String, Object>> buckets, String date, String key, long value) {
        if (date == null) {
            return;
        }
        Map<String, Object> row = buckets.get(date.length() > 10 ? date.substring(0, 10) : date);
        if (row != null) {
            row.put(key, value);
        }
    }

    public LocalDateTime now() {
        return LocalDateTime.now();
    }
}
