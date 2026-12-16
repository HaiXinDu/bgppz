package com.wz.score.game;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.cache.TtlCache;
import com.wz.common.exception.BizException;
import com.wz.score.DailyCheckinService;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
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
    private final TtlCache<String, Map<String, Long>> onlineCache = new TtlCache<>(2_000L, 4);
    private final TtlCache<String, List<Payout>> payoutsCache = new TtlCache<>(3_000L, 4);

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
        byte[] keyBytes = ("wz:presence:" + game.gameCode()).getBytes(StandardCharsets.UTF_8);
        byte[] memberBytes = String.valueOf(userId).getBytes(StandardCharsets.UTF_8);
        long now = System.currentTimeMillis();
        long cutoff = now - 90_000L;
        redis.executePipelined((RedisCallback<Object>) connection -> {
            connection.zSetCommands().zAdd(keyBytes, now, memberBytes);
            connection.zSetCommands().zRemRangeByScore(keyBytes, 0, cutoff);
            connection.keyCommands().expire(keyBytes, 180L);
            return null;
        });
        return ApiResult.ok(null);
    }

    @GetMapping("/lobby/online")
    public ApiResult<Map<String, Long>> online() {
        return ApiResult.ok(onlineCache.get("online", this::loadOnlineCounts));
    }

    private Map<String, Long> loadOnlineCounts() {
        List<GameConfig> games = catalog.findAll();
        if (games.isEmpty()) {
            return Map.of();
        }
        long since = System.currentTimeMillis() - 90_000L;
        List<Object> results = redis.executePipelined((RedisCallback<Object>) connection -> {
            for (GameConfig game : games) {
                byte[] keyBytes = ("wz:presence:" + game.gameCode()).getBytes(StandardCharsets.UTF_8);
                connection.zSetCommands().zCount(keyBytes, since, Double.POSITIVE_INFINITY);
            }
            return null;
        });
        Map<String, Long> counts = new LinkedHashMap<>(games.size());
        for (int i = 0; i < games.size(); i++) {
            Object raw = results != null && i < results.size() ? results.get(i) : null;
            counts.put(games.get(i).gameCode(), raw instanceof Number n ? n.longValue() : 0L);
        }
        return Collections.unmodifiableMap(counts);
    }

    public record Payout(String gameCode, int amount) {}

    @GetMapping("/lobby/payouts")
    public ApiResult<List<Payout>> payouts() {
        // Public feed contains only anonymous gross payouts, never player identifiers or balances.
        return ApiResult.ok(payoutsCache.get("payouts", () -> List.copyOf(jdbc.query("""
                SELECT game_code, delta FROM coin_ledger
                WHERE created_at >= CURRENT_TIMESTAMP - INTERVAL 1 DAY AND delta > 0
                  AND source IN ('SETTLE','GAME_WIN','BLACKJACK_WIN','HOLDEM_WIN')
                ORDER BY created_at DESC, id DESC LIMIT 10
                """, (rs, row) -> new Payout(rs.getString(1), rs.getInt(2))))));
    }
}
