package com.wz.baccarat;

import com.wz.score.game.rules.RoundRules;
import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class BaccaratService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.BACCARAT;
    private static final List<Integer> DEFAULT_CHIPS = List.of(10, 20, 50, 100, 200, 500, 1000);

    private final BaccaratEngine engine;
    private final BaccaratRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;

    @Autowired
    public BaccaratService(BaccaratRepository repository,
                           GameCatalogRepository gameCatalogRepository,
                           CoinLedger coinLedger,
                           SnowflakeIdGenerator idGenerator) {
        this(new BaccaratEngine(), repository, gameCatalogRepository, coinLedger, idGenerator);
    }

    public BaccaratService(BaccaratEngine engine,
                           BaccaratRepository repository,
                           GameCatalogRepository gameCatalogRepository,
                           CoinLedger coinLedger,
                           SnowflakeIdGenerator idGenerator) {
        this.engine = engine;
        this.repository = repository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
    }

    public BaccaratConfigView config() {
        GameConfig cfg = gameCatalogRepository.requireConfig(GAME_CODE);
        List<Integer> chips = DEFAULT_CHIPS.stream()
                .filter(c -> c >= cfg.minBet() && c <= cfg.maxBet())
                .toList();
        if (chips.isEmpty()) {
            chips = List.of(cfg.minBet());
        }
        return new BaccaratConfigView(cfg.enabled(), cfg.comingSoon(),
                cfg.minBet(), cfg.maxBet(), cfg.maxPayout(), chips, "八副牌百家乐 · 赔率为含本金返还倍数",
                roundRules.current(GAME_CODE, cfg.maxPayout()).values());
    }

    public List<RoundView> history(long userId, int limit) {
        return repository.recentByUser(userId, limit).stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public RoundView deal(long userId, List<BetInput> rawBets, String clientReqId) {
        GameConfig cfg = requireAvailableGame();
        if (rawBets == null || rawBets.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请至少在一个投注区下注");
        }

        Map<BaccaratBetType, Integer> aggregated = new EnumMap<>(BaccaratBetType.class);
        for (BetInput item : rawBets) {
            if (item == null || item.amount() == null || item.amount() <= 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "投注金额必须大于 0");
            }
            BaccaratBetType type = BaccaratBetType.parse(item.betType())
                    .orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "未知投注区域: " + item.betType()));
            aggregated.merge(type, item.amount(), Integer::sum);
        }

        int totalBet = 0;
        for (Map.Entry<BaccaratBetType, Integer> entry : aggregated.entrySet()) {
            int amount = entry.getValue();
            if (amount < cfg.minBet() || amount > cfg.maxBet() || amount % 10 != 0) {
                throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                        entry.getKey().label() + " 下注需在 " + cfg.minBet() + " ~ " + cfg.maxBet()
                                + " 之间且为 10 的倍数");
            }
            totalBet += amount;
        }

        String normalizedReqId = (clientReqId == null || clientReqId.isBlank()) ? null : clientReqId.trim();
        if (normalizedReqId != null) {
            Optional<BaccaratRoundRecord> existing = repository.findByUserAndReqId(userId, normalizedReqId);
            if (existing.isPresent()) {
                return toView(existing.get());
            }
        }

        long roundId = idGenerator.nextId();
        var rules = roundRules.start(GAME_CODE, roundId, cfg.maxPayout());
        String serverSeed = ProvableRandom.newServerSeed();
        String seedCommit = ProvableRandom.commit(serverSeed);
        BaccaratEngine.DealResult deal = engine.deal(serverSeed);

        List<BaccaratEngine.SettledBet> settledBets = new ArrayList<>(aggregated.size());
        long rawPayout = 0;
        for (Map.Entry<BaccaratBetType, Integer> entry : aggregated.entrySet()) {
            BaccaratEngine.SettledBet settled = engine.settleBet(entry.getKey(), entry.getValue(), deal, rules);
            settledBets.add(settled);
            rawPayout += settled.payoutAmount();
        }
        int totalPayout = (int) Math.min(rawPayout, rules.maxPayout() > 0 ? rules.maxPayout() : Integer.MAX_VALUE);
        int netAmount = totalPayout - totalBet;

        int balanceAfter = coinLedger.betAndSettle(
                userId, totalBet, totalPayout, GAME_CODE,
                "bacc:" + roundId, roundId, "百家乐(" + deal.winner() + ")");

        BaccaratRoundRecord record = new BaccaratRoundRecord(
                roundId,
                userId,
                normalizedReqId,
                List.copyOf(settledBets),
                totalBet,
                totalPayout,
                netAmount,
                deal.playerCards(),
                deal.bankerCards(),
                deal.playerPoints(),
                deal.bankerPoints(),
                deal.winner(),
                deal.playerPair(),
                deal.bankerPair(),
                deal.bankerSix(),
                balanceAfter,
                serverSeed,
                seedCommit,
                LocalDateTime.now());
        repository.insert(record);
        return toView(record);
    }

    private GameConfig requireAvailableGame() {
        GameConfig cfg = gameCatalogRepository.findByCode(GAME_CODE)
                .orElseThrow(() -> new BizException(ErrorCode.GAME_DISABLED, "百家乐暂未开放"));
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "百家乐维护中");
        }
        return cfg;
    }

    private RoundView toView(BaccaratRoundRecord record) {
        return new RoundView(
                String.valueOf(record.id()),
                record.bets(),
                record.totalBet(),
                record.totalPayout(),
                record.netAmount(),
                record.playerCards(),
                record.bankerCards(),
                record.playerPoints(),
                record.bankerPoints(),
                record.winner(),
                record.playerPair(),
                record.bankerPair(),
                record.bankerSix(),
                record.balanceAfter(),
                record.seedCommit(),
                record.serverSeed(),
                record.createdAt());
    }

    public record BetInput(String betType, Integer amount) {
    }

    public record BaccaratConfigView(
            boolean enabled,
            boolean comingSoon,
            int minBet,
            int maxBet,
            int maxPayout,
            List<Integer> chipOptions,
            String ruleSummary,
            com.fasterxml.jackson.databind.JsonNode rules
    ) {
    }

    public record RoundView(
            String roundId,
            List<BaccaratEngine.SettledBet> bets,
            int totalBet,
            int totalPayout,
            int netAmount,
            List<String> playerCards,
            List<String> bankerCards,
            int playerPoints,
            int bankerPoints,
            String winner,
            boolean playerPair,
            boolean bankerPair,
            boolean bankerSix,
            int balanceAfter,
            String seedCommit,
            String serverSeed,
            LocalDateTime createdAt
    ) {
    }
}
