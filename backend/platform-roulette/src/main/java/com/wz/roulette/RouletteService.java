package com.wz.roulette;

import com.wz.score.game.rules.RoundRules;
import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class RouletteService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.ROULETTE;
    private static final Logger log = LoggerFactory.getLogger(RouletteService.class);
    private static final DateTimeFormatter ROUND_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final List<Integer> DEFAULT_CHIPS = List.of(10, 50, 100, 200, 500, 1000);

    private final RouletteEngine engine;
    private final RouletteRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final RouletteBroadcaster broadcaster;
    private final int bettingSeconds;
    private final int spinningSeconds;
    private final int resultSeconds;

    @Autowired
    public RouletteService(RouletteEngine engine,
                           RouletteRepository repository,
                           GameCatalogRepository gameCatalogRepository,
                           CoinLedger coinLedger,
                           SnowflakeIdGenerator idGenerator,
                           RouletteBroadcaster broadcaster,
                           @Value("${platform.roulette.betting-seconds:45}") int bettingSeconds,
                           @Value("${platform.roulette.spinning-seconds:8}") int spinningSeconds,
                           @Value("${platform.roulette.result-seconds:8}") int resultSeconds) {
        this.engine = engine;
        this.repository = repository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
        this.broadcaster = broadcaster;
        this.bettingSeconds = Math.max(5, bettingSeconds);
        this.spinningSeconds = Math.max(2, spinningSeconds);
        this.resultSeconds = Math.max(2, resultSeconds);
    }

    public RouletteService(RouletteEngine engine,
                           RouletteRepository repository,
                           GameCatalogRepository gameCatalogRepository,
                           CoinLedger coinLedger,
                           SnowflakeIdGenerator idGenerator,
                           RouletteBroadcaster broadcaster) {
        this(engine, repository, gameCatalogRepository, coinLedger, idGenerator, broadcaster, 45, 8, 8);
    }

    @Transactional
    public RouletteStateView currentState() {
        GameConfig cfg = currentConfig();
        boolean active = cfg.enabled() && !cfg.comingSoon();
        Optional<RouletteRound> latest = repository.findLatestRound();
        if (latest.isEmpty() && active) {
            latest = Optional.of(ensureActiveRound());
        }
        return buildState(cfg, latest.orElse(null));
    }

    @Transactional
    public synchronized RouletteRound ensureActiveRound() {
        Optional<RouletteRound> latest = repository.findLatestRound();
        if (latest.isPresent()) {
            return latest.get();
        }
        return createNextRound(LocalDateTime.now());
    }

    @Transactional
    public synchronized void tick() {
        GameConfig cfg = currentConfig();
        boolean active = cfg.enabled() && !cfg.comingSoon();
        LocalDateTime now = LocalDateTime.now();

        Optional<RouletteRound> latestOpt = repository.findLatestRound();
        if (latestOpt.isEmpty()) {
            if (active) {
                RouletteRound created = createNextRound(now);
                broadcaster.broadcastState(buildState(cfg, created));
            }
            return;
        }

        RouletteRound current = latestOpt.get();
        if ("BETTING".equals(current.status()) && !now.isBefore(current.betCloseAt())) {
            transitionToSpinning(current, now);
            RouletteRound refreshed = repository.findByRoundNo(current.roundNo()).orElse(current);
            broadcaster.broadcastState(buildState(cfg, refreshed));
            return;
        }
        if ("SPINNING".equals(current.status()) && !now.isBefore(current.settleAt())) {
            settleSpinningRound(current, cfg, now);
            RouletteRound refreshed = repository.findByRoundNo(current.roundNo()).orElse(current);
            broadcaster.broadcastState(buildState(cfg, refreshed));
            return;
        }
        if ("SETTLED".equals(current.status()) && !now.isBefore(current.nextRoundAt()) && active) {
            RouletteRound next = createNextRound(now);
            broadcaster.broadcastState(buildState(cfg, next));
        }
    }

    @Transactional
    public synchronized PlaceBetResult placeBet(long userId, String betType, Integer betNumber,
                                                int betAmount, String clientReqId) {
        String reqId = normalizeReqId(clientReqId);
        if (reqId != null) {
            Optional<RouletteBet> existing = repository.findBetByUserAndReqId(userId, reqId);
            if (existing.isPresent()) {
                RouletteBet bet = existing.get();
                return new PlaceBetResult(
                        BetView.from(bet),
                        coinLedger.balanceOf(userId),
                        repository.sumPoolByBetKey(bet.roundId()));
            }
        }

        GameConfig cfg = currentConfig();
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "幸运轮盘暂未开放或正在维护");
        }
        RouletteEngine.NormalizedBet norm = engine.validateBet(betType, betNumber);
        if (betAmount < cfg.minBet() || betAmount > cfg.maxBet()) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "单笔押注需在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 蛙币之间");
        }

        RouletteRound round = ensureActiveRound();
        LocalDateTime now = LocalDateTime.now();
        if (!"BETTING".equals(round.status()) || !now.isBefore(round.betCloseAt())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "本局已封盘开奖中，请等待下一局");
        }

        var rules = roundRules.forRound(GAME_CODE, round.id(), cfg.maxPayout());
        int existingUserTotal = repository.sumUserBetInRound(round.id(), userId);
        if ((long) existingUserTotal + betAmount > cfg.maxBet()) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "单局累计押注上限为 " + cfg.maxBet() + " 蛙币（已押 " + existingUserTotal + "）");
        }

        long betId = idGenerator.nextId();
        String remark = "轮盘 " + round.roundNo() + " " + norm.displayLabel();
        int balanceAfter = coinLedger.debit(
                userId, betAmount, GAME_CODE, "roulette:bet:" + betId, "GAME_BET", remark);

        RouletteBet bet = new RouletteBet(
                betId,
                round.id(),
                round.roundNo(),
                userId,
                reqId,
                norm.type(),
                norm.betNumber(),
                norm.betKey(),
                betAmount,
                rules.multiplier("returnMultipliers", norm.type()),
                "PENDING",
                0,
                now,
                null);
        repository.insertBet(bet);
        repository.incrementRoundBet(round.id(), betAmount, now);

        RouletteRound refreshed = repository.findByRoundNo(round.roundNo()).orElse(round);
        RouletteStateView state = buildState(cfg, refreshed);
        broadcaster.broadcastState(state);
        return new PlaceBetResult(BetView.from(bet), balanceAfter, state.areaTotals());
    }

    @Transactional
    public synchronized BatchBetResult placeBetBatch(long userId, List<BetCommand> items) {
        if (items == null || items.isEmpty() || items.size() > 20) {
            throw new BizException(ErrorCode.BAD_REQUEST, "批量续押数量必须在 1 到 20 笔之间");
        }
        GameConfig cfg = currentConfig();
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "幸运轮盘暂未开放或正在维护");
        }
        RouletteRound round = ensureActiveRound();
        LocalDateTime now = LocalDateTime.now();
        if (!"BETTING".equals(round.status()) || !now.isBefore(round.betCloseAt())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "本局已封盘开奖中，请等待下一局");
        }

        long batchTotal = 0;
        List<RouletteEngine.NormalizedBet> normalized = new ArrayList<>(items.size());
        for (BetCommand item : items) {
            if (item == null || item.betAmount() == null) {
                throw new BizException(ErrorCode.BAD_REQUEST, "押注参数不完整");
            }
            int amt = item.betAmount();
            if (amt < cfg.minBet() || amt > cfg.maxBet()) {
                throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                        "单笔押注需在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 蛙币之间");
            }
            normalized.add(engine.validateBet(item.betType(), item.betNumber()));
            batchTotal += amt;
        }

        var rules = roundRules.forRound(GAME_CODE, round.id(), cfg.maxPayout());
        int existingUserTotal = repository.sumUserBetInRound(round.id(), userId);
        if (existingUserTotal + batchTotal > cfg.maxBet()) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "单局累计押注上限为 " + cfg.maxBet() + " 蛙币（已押 " + existingUserTotal + "）");
        }

        List<BetView> created = new ArrayList<>(items.size());
        int balanceAfter = coinLedger.balanceOf(userId);
        for (int i = 0; i < items.size(); i++) {
            BetCommand item = items.get(i);
            RouletteEngine.NormalizedBet norm = normalized.get(i);
            String reqId = normalizeReqId(item.clientReqId());
            if (reqId != null) {
                Optional<RouletteBet> existing = repository.findBetByUserAndReqId(userId, reqId);
                if (existing.isPresent()) {
                    created.add(BetView.from(existing.get()));
                    continue;
                }
            }
            int amt = item.betAmount();
            long betId = idGenerator.nextId();
            balanceAfter = coinLedger.debit(
                    userId, amt, GAME_CODE, "roulette:bet:" + betId, "GAME_BET",
                    "轮盘 " + round.roundNo() + " " + norm.displayLabel());
            RouletteBet bet = new RouletteBet(
                    betId, round.id(), round.roundNo(), userId, reqId,
                    norm.type(), norm.betNumber(), norm.betKey(),
                    amt, rules.multiplier("returnMultipliers", norm.type()), "PENDING", 0, now, null);
            repository.insertBet(bet);
            repository.incrementRoundBet(round.id(), amt, now);
            created.add(BetView.from(bet));
        }

        RouletteRound refreshed = repository.findByRoundNo(round.roundNo()).orElse(round);
        RouletteStateView state = buildState(cfg, refreshed);
        broadcaster.broadcastState(state);
        return new BatchBetResult(created, balanceAfter, state.areaTotals());
    }

    @Transactional
    public synchronized RoundView settleCurrentNow() {
        GameConfig cfg = currentConfig();
        RouletteRound current = repository.findLatestRound()
                .orElseThrow(() -> new BizException(ErrorCode.ILLEGAL_STATE, "当前没有活跃轮盘局次"));
        LocalDateTime now = LocalDateTime.now();

        if ("SETTLED".equals(current.status())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前局次已结算，等待下一局开盘");
        }
        if ("BETTING".equals(current.status())) {
            transitionToSpinning(current, now);
            current = repository.findByRoundNo(current.roundNo()).orElse(current);
        }
        if ("SPINNING".equals(current.status())) {
            settleSpinningRound(current, cfg, now);
        }
        RouletteRound settled = repository.findByRoundNo(current.roundNo()).orElse(current);
        broadcaster.broadcastState(buildState(cfg, settled));
        return RoundView.from(settled);
    }

    public List<RoundView> recentSettled(int limit) {
        return repository.recentSettled(limit).stream()
                .map(RoundView::from)
                .toList();
    }

    public List<RoundView> recentAllForAdmin(int limit) {
        return repository.recentAll(limit).stream()
                .map(RoundView::from)
                .toList();
    }

    public List<BetView> myBets(long userId, int limit) {
        return repository.recentBetsByUser(userId, limit).stream()
                .map(BetView::from)
                .toList();
    }

    private RouletteRound createNextRound(LocalDateTime now) {
        String roundNo = nextRoundNo(now.toLocalDate());
        String serverSeed = ProvableRandom.newServerSeed();
        String seedCommit = ProvableRandom.commit(serverSeed);
        LocalDateTime betCloseAt = now.plusSeconds(bettingSeconds);
        LocalDateTime settleAt = betCloseAt.plusSeconds(spinningSeconds);
        LocalDateTime nextRoundAt = settleAt.plusSeconds(resultSeconds);

        RouletteRound round = new RouletteRound(
                idGenerator.nextId(),
                roundNo,
                "BETTING",
                now,
                betCloseAt,
                settleAt,
                nextRoundAt,
                null,
                serverSeed,
                seedCommit,
                null,
                null,
                0,
                0,
                0,
                0,
                now,
                now);
        try {
            repository.insertRound(round);
        } catch (DataIntegrityViolationException ex) {
            return repository.findLatestRound().orElseThrow(() -> ex);
        }
        roundRules.start(GAME_CODE, round.id(), currentConfig().maxPayout());
        return round;
    }

    private void transitionToSpinning(RouletteRound round, LocalDateTime now) {
        int winNum = engine.drawNumber(round.serverSeed(), round.roundNo());
        String winColor = engine.colorOf(winNum);
        repository.tryTransitionToSpinning(round.id(), winNum, winColor, now);
    }

    private void settleSpinningRound(RouletteRound round, GameConfig cfg, LocalDateTime now) {
        int winNum = round.winningNumber() != null
                ? round.winningNumber()
                : engine.drawNumber(round.serverSeed(), round.roundNo());
        int maxPayout = roundRules.forRound(GAME_CODE, round.id(), cfg.maxPayout()).maxPayout();

        List<RouletteBet> pending = repository.findPendingBetsByRound(round.id());
        for (RouletteBet bet : pending) {
            int payout = engine.computePayout(
                    bet.betType(), bet.betNumber(), winNum, bet.betAmount(), maxPayout, bet.multiplier());
            String nextStatus = payout > 0 ? "WON" : "LOST";
            boolean updated = repository.settleBet(bet.id(), nextStatus, payout, now);
            if (updated && payout > 0) {
                coinLedger.credit(
                        bet.userId(),
                        payout,
                        GAME_CODE,
                        "roulette:win:" + bet.id(),
                        "GAME_WIN",
                        "轮盘 " + round.roundNo() + " 中奖（号码 " + winNum + "）");
            }
        }

        List<RouletteBet> allBets = repository.findAllBetsByRound(round.id());
        int betCount = allBets.size();
        int totalBet = 0;
        int totalPayout = 0;
        int winnerCount = 0;
        for (RouletteBet bet : allBets) {
            totalBet += bet.betAmount();
            totalPayout += bet.payoutAmount();
            if ("WON".equals(bet.status())) {
                winnerCount++;
            }
        }
        if (repository.tryMarkSettled(round.id(), betCount, totalBet, totalPayout, winnerCount, now)) {
            log.info("轮盘结算完成 round={} number={}({}) bets={} winners={} payout={}",
                    round.roundNo(), winNum, engine.colorOf(winNum), betCount, winnerCount, totalPayout);
        }
    }

    private RouletteStateView buildState(GameConfig cfg, RouletteRound round) {
        List<Integer> chips = DEFAULT_CHIPS.stream()
                .filter(c -> c >= cfg.minBet() && c <= cfg.maxBet())
                .toList();
        if (chips.isEmpty()) {
            chips = List.of(cfg.minBet());
        }
        Map<String, Integer> pool = round == null ? Map.of() : repository.sumPoolByBetKey(round.id());
        var rules = round == null ? roundRules.current(GAME_CODE, cfg.maxPayout())
                : roundRules.forRound(GAME_CODE, round.id(), cfg.maxPayout());
        return new RouletteStateView(
                cfg.gameCode(),
                cfg.name(),
                cfg.enabled() && !cfg.comingSoon(),
                cfg.minBet(),
                cfg.maxBet(),
                rules.maxPayout(),
                rules.values().required("returnMultipliers"),
                bettingSeconds,
                spinningSeconds,
                resultSeconds,
                chips,
                RouletteEngine.WHEEL_ORDER,
                System.currentTimeMillis(),
                round == null ? null : RoundView.from(round),
                pool,
                recentSettled(20));
    }

    private String nextRoundNo(LocalDate today) {
        String prefix = today.format(ROUND_DATE) + "-";
        int nextSeq = repository.findLatestRoundNoByPrefix(prefix)
                .map(latest -> {
                    int dash = latest.lastIndexOf('-');
                    if (dash < 0 || dash + 1 >= latest.length()) {
                        return 1;
                    }
                    try {
                        return Integer.parseInt(latest.substring(dash + 1)) + 1;
                    } catch (NumberFormatException e) {
                        return 1;
                    }
                })
                .orElse(1);
        return prefix + String.format("%04d", nextSeq);
    }

    private GameConfig currentConfig() {
        return gameCatalogRepository.requireConfig(GAME_CODE);
    }

    private static String normalizeReqId(String clientReqId) {
        if (clientReqId == null) {
            return null;
        }
        String trimmed = clientReqId.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64);
    }

    private static Long epochMs(LocalDateTime dt) {
        return dt == null ? null : dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public record BetCommand(String betType, Integer betNumber, Integer betAmount, String clientReqId) {
    }

    public record RoundView(
            String roundId,
            String roundNo,
            String status,
            Long betOpenAtMs,
            Long betCloseAtMs,
            Long settleAtMs,
            Long nextRoundAtMs,
            Long settledAtMs,
            String settledAt,
            String seedCommit,
            String serverSeed,
            Integer winningNumber,
            String winningColor,
            int betCount,
            int totalBet,
            int totalPayout,
            int winnerCount
    ) {
        public static RoundView from(RouletteRound round) {
            boolean showNumber = !"BETTING".equals(round.status());
            boolean showSeed = "SETTLED".equals(round.status());
            return new RoundView(
                    String.valueOf(round.id()),
                    round.roundNo(),
                    round.status(),
                    epochMs(round.betOpenAt()),
                    epochMs(round.betCloseAt()),
                    epochMs(round.settleAt()),
                    epochMs(round.nextRoundAt()),
                    epochMs(round.settledAt()),
                    round.settledAt() == null ? null : round.settledAt().toString(),
                    round.seedCommit(),
                    showSeed ? round.serverSeed() : null,
                    showNumber ? round.winningNumber() : null,
                    showNumber ? round.winningColor() : null,
                    round.betCount(),
                    round.totalBet(),
                    round.totalPayout(),
                    round.winnerCount());
        }
    }

    public record RouletteStateView(
            String gameCode,
            String name,
            boolean enabled,
            int minBet,
            int maxBet,
            int maxPayout,
            com.fasterxml.jackson.databind.JsonNode returnMultipliers,
            int bettingSeconds,
            int spinningSeconds,
            int resultSeconds,
            List<Integer> chipPresets,
            List<Integer> wheelOrder,
            long serverTimeMs,
            RoundView round,
            Map<String, Integer> areaTotals,
            List<RoundView> recentHistory
    ) {
    }

    public record BetView(
            String betId,
            String roundId,
            String roundNo,
            String betType,
            String label,
            Integer betNumber,
            String betKey,
            int betAmount,
            int multiplier,
            String status,
            int payoutAmount,
            String createdAt
    ) {
        public static BetView from(RouletteBet bet) {
            String label = bet.betType() == RouletteBetType.STRAIGHT
                    ? "单号 " + bet.betNumber()
                    : bet.betType().label();
            return new BetView(
                    String.valueOf(bet.id()),
                    String.valueOf(bet.roundId()),
                    bet.roundNo(),
                    bet.betType().name(),
                    label,
                    bet.betNumber(),
                    bet.betKey(),
                    bet.betAmount(),
                    bet.multiplier(),
                    bet.status(),
                    bet.payoutAmount(),
                    bet.createdAt() == null ? null : bet.createdAt().toString());
        }
    }

    public record PlaceBetResult(BetView bet, int balanceAfter, Map<String, Integer> areaTotals) {
    }

    public record BatchBetResult(List<BetView> bets, int balanceAfter, Map<String, Integer> areaTotals) {
    }
}
