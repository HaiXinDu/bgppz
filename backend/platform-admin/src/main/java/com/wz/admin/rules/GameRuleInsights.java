package com.wz.admin.rules;

import com.fasterxml.jackson.databind.JsonNode;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import com.wz.score.game.rules.GameRuleService;
import com.wz.score.game.rules.GameRuleStatsRepository;
import com.wz.score.game.rules.GameRuleValidator;
import com.wz.score.game.rules.RoundRules.Snapshot;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
public class GameRuleInsights {
    private final GameRuleService rules;
    private final GameCatalogRepository catalog;
    private final GameRuleStatsRepository stats;
    private final Semaphore simulationSlots = new Semaphore(2);

    public GameRuleInsights(GameRuleService rules, GameCatalogRepository catalog, GameRuleStatsRepository stats) {
        this.rules = rules;
        this.catalog = catalog;
        this.stats = stats;
    }

    public record Command(Map<String, Object> rules, BigDecimal samples, String seed, Integer betAmount) {}

    public record Preview(String gameCode, String rulesHash, JsonNode rules, String strategy, String seed,
                          int rounds, int betAmount, int payoutLimit, long totalBet, long totalPayout,
                          Double rtp, Double winRate, int maxPayout, boolean capReached, long elapsedMs) {}

    public record VersionStats(int version, long rounds, long totalBet, long totalPayout,
                               Double actualRtp, Double expectedRtp) {}

    public record Report(String gameCode, String strategy, String referenceMethod, Integer betAmount,
                         int payoutLimit, List<VersionStats> versions) {}

    public Preview simulate(String code, Command command) {
        long start = System.nanoTime();
        int count = sampleCount(command.samples());
        if (command.seed() != null && command.seed().length() > 128) throw bad("固定种子最多 128 个字符");
        GameConfig cfg = config(code);
        var checked = rules.previewRules(code, command.rules());
        JsonNode values = checked.rules();
        String hash = checked.rulesHash();
        int cap = cfg.maxPayout();
        if (competitive(code)) {
            return new Preview(code, hash, values, strategy(code), null, 0, 0, cap, 0, 0,
                    null, null, 0, false, elapsed(start));
        }

        int bet = RuleSampler.bet(cfg, command.betAmount());
        String seed = command.seed() == null || command.seed().isBlank()
                ? UUID.randomUUID().toString() : command.seed();
        var sampler = new RuleSampler(code, new Snapshot(0, values, cap), bet);
        var seeds = new RuleSampler.Seeds(seed);
        if (!simulationSlots.tryAcquire()) throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "模拟任务繁忙，请稍后重试");
        try {
            long invested = 0, paid = 0;
            int hits = 0, peak = 0;
            for (int i = 0; i < count; i++) {
                var result = sampler.play(seeds.next(i), i);
                invested += result.stake();
                paid += result.payout();
                if (result.payout() > 0) hits++;
                peak = Math.max(peak, result.payout());
            }
            return new Preview(code, hash, values, strategy(code), seed, count, bet, cap, invested, paid,
                    percent(paid, invested), percent(hits, count), peak, cap > 0 && peak >= cap, elapsed(start));
        } finally {
            simulationSlots.release();
        }
    }

    public Report versionStats(String code) {
        GameConfig cfg = config(code);
        Integer bet = null;
        if (!competitive(code)) {
            try {
                bet = RuleSampler.bet(cfg, null);
            } catch (BizException ignored) {
                // Invalid current limits must not hide valid historical totals.
            }
        }
        Integer unit = bet;
        var versions = stats.totals(code).stream().map(row -> {
            Double expected = unit == null ? null : new RuleSampler(code,
                    new Snapshot(row.version(), row.rules(), cfg.maxPayout()), unit).reference();
            return new VersionStats(row.version(), row.rounds(), row.stake(), row.payout(),
                    row.stake() == 0 ? null : percent(row.payout(), row.stake()), expected);
        }).toList();
        String method = switch (code) {
            case "slot" -> "理论值未计整局封顶";
            case "lottery", "roulette" -> "按当前限额计算理论值";
            case "blackjack", "baccarat" -> "固定种子抽样 10000 局，按当前限额估算";
            default -> "竞技玩法不提供固定预期";
        };
        if (!competitive(code) && unit == null) method = "当前限额下没有合法基准投入";
        return new Report(code, strategy(code), method, unit, cfg.maxPayout(), versions);
    }

    private GameConfig config(String code) {
        if (!GameRuleValidator.supported(code)) throw bad("不支持规则配置的游戏");
        return catalog.findByCode(code).orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "游戏不存在"));
    }

    private static boolean competitive(String code) {
        return "ddzz".equals(code) || "mahjong".equals(code) || "holdem".equals(code);
    }

    private static String strategy(String code) {
        return switch (code) {
            case "slot" -> "五条线均分投入，按整盘结算";
            case "roulette" -> "十种区域轮流单注，单号固定为 17";
            case "lottery" -> "固定红球 1 至 6，蓝球 1，每期一票";
            case "baccarat" -> "五种区域轮流单注，按八副牌发牌";
            case "blackjack" -> "起手 11 点加倍，其他情况补至 17 点停牌";
            case "ddzz" -> "发牌策略受总开关和适用条件约束，无法据此推算玩家胜率。";
            case "mahjong" -> "机器人难度仅影响人机对局，不能代表真人胜率。";
            case "holdem" -> "抽水和跟注偏移以基点计，实际返还取决于玩家决策。";
            default -> throw bad("不支持规则配置的游戏");
        };
    }

    private static int sampleCount(BigDecimal samples) {
        if (samples == null) return 10_000;
        if (samples.compareTo(BigDecimal.ONE) < 0 || samples.compareTo(BigDecimal.valueOf(100_000)) > 0
                || samples.stripTrailingZeros().scale() > 0) throw bad("抽样次数必须是 1 至 100000 的整数");
        return samples.intValueExact();
    }

    private static double percent(long amount, long total) {
        return amount * 100.0 / total;
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static BizException bad(String message) {
        return new BizException(ErrorCode.BAD_REQUEST, message);
    }
}
