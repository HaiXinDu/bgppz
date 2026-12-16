package com.wz.room.api;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.ddzz.hand.GameMode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.util.List;

/**
 * 个人战绩：只返回当前登录用户已结算的对局，按结束时间倒序。
 */
@RestController
@RequestMapping("/api/hands")
public class HandHistoryController {

    private final JdbcTemplate jdbcTemplate;

    public HandHistoryController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/recent")
    public ApiResult<List<HandHistoryView>> recent(
            @RequestParam(defaultValue = "30") int limit,
            HttpServletRequest request) {
        long userId = requireUserId(request);
        int size = Math.min(50, Math.max(1, limit));
        String sql = """
                SELECT gh.id AS hand_id, gh.table_id, gh.game_mode, gh.base_score, gh.multiplier,
                       gh.landlord_seat, gh.started_at, gh.ended_at,
                       gs.seat_no, gs.won, gs.final_score,
                       EXISTS (SELECT 1 FROM game_session peer
                               WHERE peer.hand_id = gh.id AND peer.user_id < 0) AS practice
                FROM game_session gs
                JOIN game_hand gh ON gh.id = gs.hand_id
                WHERE gs.user_id = ? AND gh.status = 'SETTLE'
                ORDER BY gh.ended_at DESC, gh.id DESC
                LIMIT ?
                """;
        List<HandHistoryView> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            int seat = rs.getInt("seat_no");
            int landlord = rs.getInt("landlord_seat");
            Object won = rs.getObject("won");
            String gameMode = GameMode.parseOrDefault(rs.getString("game_mode")).name();
            return new HandHistoryView(
                    rs.getLong("hand_id"),
                    rs.getLong("table_id"),
                    gameMode,
                    rs.getInt("base_score"),
                    rs.getInt("multiplier"),
                    landlord,
                    seat,
                    won != null && rs.getInt("won") == 1,
                    (Integer) rs.getObject("final_score"),
                    seat == landlord ? "LANDLORD" : "FARMER",
                    format(rs.getTimestamp("started_at")),
                    format(rs.getTimestamp("ended_at")),
                    rs.getBoolean("practice"));
        }, userId, size);
        return ApiResult.ok(rows);
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    private String format(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toString();
    }

    public record HandHistoryView(long handId, long tableId, String gameMode, int baseScore, int multiplier,
                                  int landlordSeat, int seat, boolean won, Integer finalScore,
                                  String role, String startedAt, String endedAt, boolean practice) {
    }
}
