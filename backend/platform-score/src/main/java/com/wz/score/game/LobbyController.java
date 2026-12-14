package com.wz.score.game;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.score.DailyCheckinService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class LobbyController {
    private final DailyCheckinService checkins;
    private final GameCatalogRepository catalog;
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;

    public LobbyController(DailyCheckinService checkins, GameCatalogRepository catalog,
                           StringRedisTemplate redis, JdbcTemplate jdbc) {
        this.checkins = checkins;
        this.catalog = catalog;
        this.redis = redis;
        this.jdbc = jdbc;
    }

    @GetMapping("/wallet/checkin")
    public ApiResult<DailyCheckinService.Result> status(@RequestAttribute("userId") long userId) {
        return ApiResult.ok(checkins.status(userId));
    }

    @PostMapping("/wallet/checkin")
    public ApiResult<DailyCheckinService.Result> claim(@RequestAttribute("userId") long userId) {
        return ApiResult.ok(checkins.claim(userId));
    }

    @PostMapping("/lobby/presence")
    public ApiResult<Void> presence(@RequestAttribute("userId") long userId, @RequestParam String gameCode) {
        GameConfig game = catalog.findByCode(gameCode).orElseThrow(() ->
                new BizException(ErrorCode.NOT_FOUND, "游戏不存在"));
        String key = "wz:presence:" + game.gameCode();
        long now = System.currentTimeMillis();
        redis.opsForZSet().add(key, String.valueOf(userId), now);
        redis.opsForZSet().removeRangeByScore(key, 0, now - 90_000);
        redis.expire(key, Duration.ofMinutes(3));
        return ApiResult.ok(null);
    }

    @GetMapping("/lobby/online")
    public ApiResult<Map<String, Long>> online() {
        Map<String, Long> counts = new LinkedHashMap<>();
        long since = System.currentTimeMillis() - 90_000;
        for (GameConfig game : catalog.findAll()) {
            counts.put(game.gameCode(), redis.opsForZSet().count("wz:presence:" + game.gameCode(),
                    since, Double.POSITIVE_INFINITY));
        }
        return ApiResult.ok(counts);
    }

    public record Payout(String gameCode, int amount) {}

    @GetMapping("/lobby/payouts")
    public ApiResult<List<Payout>> payouts() {
        // Public feed contains only anonymous gross payouts, never player identifiers or balances.
        return ApiResult.ok(jdbc.query("""
                SELECT game_code, delta FROM coin_ledger
                WHERE created_at >= CURRENT_TIMESTAMP - INTERVAL 1 DAY AND delta > 0
                  AND source IN ('SETTLE','GAME_WIN','BLACKJACK_WIN','HOLDEM_WIN')
                ORDER BY created_at DESC, id DESC LIMIT 10
                """, (rs, row) -> new Payout(rs.getString(1), rs.getInt(2))));
    }
}
