package com.wz.score;

import com.wz.common.api.ApiResult;
import com.wz.common.cache.TtlCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/leaderboard")
public class LeaderboardController {

    private static final Logger log = LoggerFactory.getLogger(LeaderboardController.class);
    private final RedisScoreBoard scoreBoard;
    private final JdbcTemplate jdbcTemplate;
    private final TtlCache<String, List<Map<String, Object>>> topCache = new TtlCache<>(10_000L, 64);

    public LeaderboardController(RedisScoreBoard scoreBoard, JdbcTemplate jdbcTemplate) {
        this.scoreBoard = scoreBoard;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public ApiResult<List<Map<String, Object>>> top(@RequestParam(defaultValue = "global") String gameCode,
                                                    @RequestParam(defaultValue = "20") int limit,
                                                    @RequestParam(defaultValue = "total") String period) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String cacheKey = gameCode + ":" + period + ":" + safeLimit;
        var rows = topCache.get(cacheKey, () -> loadTop(gameCode, safeLimit, period));
        return ApiResult.ok(rows == null ? List.of() : rows);
    }

    private List<Map<String, Object>> loadTop(String gameCode, int safeLimit, String period) {
        if ("global".equals(gameCode) && ("day".equals(period) || "daily".equals(period) || "week".equals(period))) {
            java.time.LocalDate date = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
            if ("week".equals(period)) date = date.with(java.time.DayOfWeek.MONDAY);
            List<ScoreBoard.Entry> rows = jdbcTemplate.query("""
                    SELECT user_id, SUM(delta) AS net FROM coin_ledger
                    WHERE created_at >= ? AND game_code IS NOT NULL AND game_code <> 'platform'
                    GROUP BY user_id HAVING SUM(delta) > 0 ORDER BY net DESC, user_id ASC LIMIT ?
                    """, (rs, i) -> new ScoreBoard.Entry(rs.getLong(1), "", rs.getLong(2), i + 1L),
                    java.sql.Timestamp.valueOf(date.atStartOfDay()), safeLimit);
            return List.copyOf(decorate(rows));
        }
        List<ScoreBoard.Entry> entries;
        try {
            entries = "daily".equals(period)
                    ? scoreBoard.dailyTop(gameCode, safeLimit)
                    : scoreBoard.top(gameCode, safeLimit);
        } catch (RuntimeException ex) {
            log.warn("Redis leaderboard unavailable, game={}, period={}", gameCode, period, ex);
            return null; // TtlCache skips null, so a recovered Redis is queried immediately.
        }
        return List.copyOf(decorate(entries));
    }

    @GetMapping("/me")
    public ApiResult<Map<String, Object>> me(@RequestParam(defaultValue = "global") String gameCode,
                                             @RequestAttribute(value = "userId", required = false) Long userId) {
        Map<String, Object> body = new LinkedHashMap<>();
        long id = userId == null ? -1 : userId;
        body.put("userId", id);
        Long rank = null;
        if (id >= 0) {
            try {
                rank = scoreBoard.rank(gameCode, id);
            } catch (RuntimeException ex) {
                log.warn("Redis rank unavailable, game={}, userId={}", gameCode, id, ex);
            }
        }
        body.put("rank", rank == null ? -1 : rank);
        return ApiResult.ok(body);
    }

    private List<Map<String, Object>> decorate(List<ScoreBoard.Entry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }
        List<Long> ids = entries.stream().map(ScoreBoard.Entry::userId).toList();
        String placeholders = String.join(",", ids.stream().map(id -> "?").toList());
        Map<Long, String> nicknames = new HashMap<>();
        jdbcTemplate.query(
                "SELECT id, nickname FROM app_user WHERE id IN (" + placeholders + ")",
                rs -> {
                    nicknames.put(rs.getLong("id"), rs.getString("nickname"));
                },
                ids.toArray());

        List<Map<String, Object>> rows = new ArrayList<>(entries.size());
        for (ScoreBoard.Entry entry : entries) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("rank", entry.rank());
            row.put("userId", entry.userId());
            row.put("nickname", nicknames.getOrDefault(entry.userId(), "玩家" + entry.userId()));
            row.put("coin", entry.score());
            rows.add(row);
        }
        return rows;
    }
}
