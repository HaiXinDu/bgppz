package com.wz.score;

import com.wz.common.api.ApiResult;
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

    private final RedisScoreBoard scoreBoard;
    private final JdbcTemplate jdbcTemplate;

    public LeaderboardController(RedisScoreBoard scoreBoard, JdbcTemplate jdbcTemplate) {
        this.scoreBoard = scoreBoard;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public ApiResult<List<Map<String, Object>>> top(@RequestParam(defaultValue = "global") String gameCode,
                                                    @RequestParam(defaultValue = "20") int limit,
                                                    @RequestParam(defaultValue = "total") String period) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        List<ScoreBoard.Entry> entries = "daily".equals(period)
                ? scoreBoard.dailyTop(gameCode, safeLimit)
                : scoreBoard.top(gameCode, safeLimit);
        return ApiResult.ok(decorate(entries));
    }

    @GetMapping("/me")
    public ApiResult<Map<String, Object>> me(@RequestParam(defaultValue = "global") String gameCode,
                                             @RequestAttribute(value = "userId", required = false) Long userId) {
        Map<String, Object> body = new LinkedHashMap<>();
        long id = userId == null ? -1 : userId;
        body.put("userId", id);
        Long rank = id < 0 ? null : scoreBoard.rank(gameCode, id);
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
