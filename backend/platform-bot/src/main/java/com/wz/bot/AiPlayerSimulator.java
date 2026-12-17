package com.wz.bot;

import com.wz.baccarat.BaccaratService;
import com.wz.blackjack.BlackjackService;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.holdem.HoldemEngine;
import com.wz.holdem.HoldemService;
import com.wz.lottery.LotteryService;
import com.wz.roulette.RouletteService;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import com.wz.slot.SlotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 每轮按实际在线分配调度单人游戏并同步心跳。多步牌局优先续局，
 * 定时调度每个账号每轮至多推进一次，后台手动模拟可将该局连续推进至结算。
 */
@Service
public class AiPlayerSimulator {

    private static final Logger log = LoggerFactory.getLogger(AiPlayerSimulator.class);
    private static final List<String> SIMULATED_SINGLE_GAMES = List.of(
            GameCodes.SLOT,
            GameCodes.ROULETTE,
            GameCodes.LOTTERY,
            GameCodes.BLACKJACK,
            GameCodes.BACCARAT,
            GameCodes.HOLDEM
    );
    private static final long PRESENCE_REFRESH_INTERVAL_MS = 25_000L;
    private static final int MAX_BOT_TICKETS_PER_LOTTERY_ISSUE = 18;

    private final AiPlayerPoolService poolService;
    private final AiPlayerConfigRepository configRepository;
    private final AiPlayerProperties properties;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SlotService slotService;
    private final RouletteService rouletteService;
    private final LotteryService lotteryService;
    private final BaccaratService baccaratService;
    private final BlackjackService blackjackService;
    private final HoldemService holdemService;
    private final HoldemEngine holdemEngine = new HoldemEngine();
    private final StringRedisTemplate redis;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<Long> actedThisTick = new HashSet<>();
    private long lastPresenceRefreshMs;
    private Map<Long, String> publishedPresence = Map.of();
    private final ConcurrentHashMap<String, AtomicLong> gameRounds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, BotActivity> botActivities = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> lotteryIssueTickets = new ConcurrentHashMap<>();

    public record BotActivity(long roundsPlayed, String lastGame, LocalDateTime lastActionAt) {
    }

    private enum Step { OK, UNAVAILABLE, NO_PLAYER, NOT_READY, LIMIT, NO_FUNDS, REJECTED, ERROR }

    public record BurstResult(int executedActions, Map<String, Integer> byGame,
                              Map<String, String> skippedByGame, String status) {
    }

    public AiPlayerSimulator(AiPlayerPoolService poolService,
                             AiPlayerConfigRepository configRepository,
                             AiPlayerProperties properties,
                             GameCatalogRepository gameCatalogRepository,
                             CoinLedger coinLedger,
                             SlotService slotService,
                             RouletteService rouletteService,
                             LotteryService lotteryService,
                             BaccaratService baccaratService,
                             BlackjackService blackjackService,
                             HoldemService holdemService,
                             @Autowired(required = false) StringRedisTemplate redis) {
        this.poolService = poolService;
        this.configRepository = configRepository;
        this.properties = properties;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.slotService = slotService;
        this.rouletteService = rouletteService;
        this.lotteryService = lotteryService;
        this.baccaratService = baccaratService;
        this.blackjackService = blackjackService;
        this.holdemService = holdemService;
        this.redis = redis;
    }

    @Scheduled(fixedDelayString = "${platform.ai-players.tick-ms:3000}",
            initialDelayString = "${platform.ai-players.initial-delay-ms:10000}")
    public void scheduledTick() {
        if (properties.isSchedulerEnabled()) {
            try {
                run(false);
            } catch (RuntimeException e) {
                log.warn("AI 玩家调度失败，将在下轮重试", e);
            }
        }
    }

    public BurstResult runBurst() {
        return run(true);
    }

    boolean schedulerEnabled() {
        return properties.isSchedulerEnabled();
    }

    private BurstResult run(boolean burst) {
        if (!running.compareAndSet(false, true)) {
            return new BurstResult(0, Map.of(), Map.of(), "BUSY");
        }
        try {
            AiPlayerConfig config = configRepository.get();
            AiPlayerConfig playable = playableConfig(config);
            poolService.syncOnlineRoster(playable);
            if (!config.enabled() || config.targetOnline() <= 0 || config.enabledGames().isEmpty()) {
                return new BurstResult(0, Map.of(), Map.of(), "PAUSED");
            }
            return runTickInternal(config, playable, burst);
        } finally {
            try {
                refreshPresence(burst);
            } finally {
                actedThisTick.clear();
                running.set(false);
            }
        }
    }

    AiPlayerConfig playableConfig(AiPlayerConfig config) {
        if (!config.enabled() || config.targetOnline() <= 0) {
            return config;
        }
        Set<String> games = new LinkedHashSet<>();
        for (String game : config.enabledGames()) {
            if (isCatalogPlayable(game)) {
                games.add(game);
            }
        }
        return new AiPlayerConfig(true, config.disguiseTables(), config.targetOnline(), config.activityLevel(),
                games, config.updatedBy(), config.updatedAt());
    }

    void syncRoster(AiPlayerConfig config) {
        poolService.syncOnlineRoster(playableConfig(config));
        refreshPresence(false);
    }

    private BurstResult runTickInternal(AiPlayerConfig config, AiPlayerConfig playable, boolean burst) {
        Map<String, Integer> executed = new LinkedHashMap<>();
        Map<String, String> skipped = new LinkedHashMap<>();
        List<String> games = new ArrayList<>();
        for (String code : SIMULATED_SINGLE_GAMES) {
            if (playable.isGameEnabled(code)) {
                games.add(code);
            } else if (config.isGameEnabled(code)) {
                skipped.put(code, "UNAVAILABLE");
            }
        }
        if (games.isEmpty() && skipped.isEmpty()) {
            return new BurstResult(0, Map.of(), Map.of(), "TABLES_ONLY");
        }

        // 手动模拟每个游戏至多一次。自动调度先续局，再按游戏权重分配剩余操作。
        List<String> continuing = new ArrayList<>();
        if (!burst) {
            Map<Long, AiPlayerPoolService.OnlineAssignment> online = poolService.onlineSnapshot();
            Map<Long, String> pending = poolService.pendingHandsSnapshot();
            games.removeIf(game -> online.values().stream().noneMatch(a -> game.equals(a.gameCode())));
            for (var assignment : online.values()) {
                String game = assignment.gameCode();
                if (game.equals(pending.get(assignment.userId())) && games.contains(game) && !continuing.contains(game)) {
                    continuing.add(game);
                }
            }
        }
        int budget = burst ? games.size() : Math.max(continuing.isEmpty() ? 0 : 1, decideActionCount(config.activityLevel()));
        int total = 0;
        while (!games.isEmpty() && total < budget) {
            String game = burst ? games.getFirst() : pickWeightedGame(continuing.isEmpty() ? games : continuing);
            continuing.remove(game);
            Step step = simulateGameStep(game, burst);
            if (step == Step.OK) {
                executed.merge(game, 1, Integer::sum);
                total++;
            } else {
                skipped.put(game, step.name());
            }
            if (burst || step != Step.OK) {
                games.remove(game);
            }
        }
        return new BurstResult(total, executed, skipped, "DONE");
    }

    private int decideActionCount(String activityLevel) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        return switch (activityLevel) {
            case "LOW" -> rng.nextInt(100) < 35 ? 1 : 0;
            case "HIGH" -> rng.nextInt(2, 5);
            default -> rng.nextInt(100) < 75 ? 1 : 2;
        };
    }

    private String pickWeightedGame(List<String> playable) {
        int totalWeight = 0;
        int[] weights = new int[playable.size()];
        for (int i = 0; i < playable.size(); i++) {
            int w = switch (playable.get(i)) {
                case GameCodes.ROULETTE -> 26;
                case GameCodes.SLOT -> 24;
                case GameCodes.BACCARAT -> 20;
                case GameCodes.BLACKJACK -> 18;
                case GameCodes.HOLDEM -> 16;
                case GameCodes.LOTTERY -> 7;
                default -> 10;
            };
            weights[i] = w;
            totalWeight += w;
        }
        int roll = ThreadLocalRandom.current().nextInt(totalWeight);
        int acc = 0;
        for (int i = 0; i < playable.size(); i++) {
            acc += weights[i];
            if (roll < acc) {
                return playable.get(i);
            }
        }
        return playable.get(0);
    }

    private Step simulateGameStep(String gameCode, boolean finishMultiStep) {
        Optional<AiPlayerPoolService.BotAccount> botOpt = poolService.pickOnlineBot(gameCode, actedThisTick);
        if (botOpt.isEmpty()) {
            return Step.NO_PLAYER;
        }
        AiPlayerPoolService.BotAccount bot = botOpt.get();
        actedThisTick.add(bot.userId());
        try {
            return switch (gameCode) {
                case GameCodes.SLOT -> playSlot(bot);
                case GameCodes.ROULETTE -> playRoulette(bot);
                case GameCodes.LOTTERY -> playLottery(bot);
                case GameCodes.BACCARAT -> playBaccarat(bot);
                case GameCodes.BLACKJACK -> playBlackjack(bot, finishMultiStep);
                case GameCodes.HOLDEM -> playHoldem(bot, finishMultiStep);
                default -> Step.UNAVAILABLE;
            };
        } catch (BizException e) {
            log.debug("AI [{}] 模拟 {} 跳过: {}", bot.userId(), gameCode, e.getMessage());
            return Step.REJECTED;
        } catch (RuntimeException e) {
            log.warn("AI [{}] 模拟 {} 异常", bot.userId(), gameCode, e);
            return Step.ERROR;
        }
    }

    /**
     * 检查并保障当前 AI 账号余额；若余额与专用钱包额度均耗尽，则自动切换至另一个有可用余额的 AI 账号。
     */
    private Optional<AiPlayerPoolService.BotAccount> ensureFundsOrSwitch(AiPlayerPoolService.BotAccount bot,
                                                                         String gameCode,
                                                                         int minNeeded) {
        if (poolService.tryEnsureBotFunds(bot.userId(), minNeeded).isPresent()) {
            return Optional.of(bot);
        }
        var replacement = poolService.switchExhaustedAccount(bot.userId(), gameCode, minNeeded, actedThisTick);
        replacement.ifPresent(next -> actedThisTick.add(next.userId()));
        return replacement;
    }

    private Step playSlot(AiPlayerPoolService.BotAccount bot) {
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.SLOT);
        int bet = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 5, new int[]{10, 25, 50, 100, 250});
        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.SLOT, bet).orElse(null);
        if (activeBot == null) {
            return Step.NO_FUNDS;
        }
        slotService.spin(activeBot.userId(), bet, reqId("slot"));
        recordActivity(activeBot.userId(), GameCodes.SLOT);
        return Step.OK;
    }

    private Step playBaccarat(AiPlayerPoolService.BotAccount bot) {
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.BACCARAT);
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int mainBet = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50, 100, 200});
        String primary = rng.nextInt(100) < 51 ? "BANKER" : "PLAYER";

        List<BaccaratService.BetInput> bets = new ArrayList<>();
        bets.add(new BaccaratService.BetInput(primary, mainBet));
        int totalNeeded = mainBet;

        if (rng.nextInt(100) < 16) {
            int sideBet = pickBetAmount("CONSERVATIVE", cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50});
            String[] sides = {"TIE", "BANKER_PAIR", "PLAYER_PAIR"};
            bets.add(new BaccaratService.BetInput(sides[rng.nextInt(sides.length)], sideBet));
            totalNeeded = Math.addExact(totalNeeded, sideBet);
        }

        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.BACCARAT, totalNeeded).orElse(null);
        if (activeBot == null) {
            return Step.NO_FUNDS;
        }
        baccaratService.deal(activeBot.userId(), bets, reqId("bacc"));
        recordActivity(activeBot.userId(), GameCodes.BACCARAT);
        return Step.OK;
    }

    private Step playRoulette(AiPlayerPoolService.BotAccount bot) {
        RouletteService.RouletteStateView state = rouletteService.currentState();
        if (!state.enabled() || state.round() == null || !"BETTING".equals(state.round().status())) {
            return Step.NOT_READY;
        }
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.ROULETTE);
        int bet = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 1, new int[]{10, 20, 50, 100, 200});
        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.ROULETTE, bet).orElse(null);
        if (activeBot == null) {
            return Step.NO_FUNDS;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int roll = rng.nextInt(100);
        String betType;
        Integer betNumber = null;
        if (roll < 55) {
            String[] evenMoney = {"RED", "BLACK", "ODD", "EVEN", "LOW", "HIGH"};
            betType = evenMoney[rng.nextInt(evenMoney.length)];
        } else if (roll < 82) {
            String[] dozens = {"DOZEN_1", "DOZEN_2", "DOZEN_3"};
            betType = dozens[rng.nextInt(dozens.length)];
        } else {
            betType = "STRAIGHT";
            betNumber = rng.nextInt(0, 37);
        }

        rouletteService.placeBet(activeBot.userId(), betType, betNumber, bet, reqId("roul"));
        recordActivity(activeBot.userId(), GameCodes.ROULETTE);
        return Step.OK;
    }

    private Step playLottery(AiPlayerPoolService.BotAccount bot) {
        LotteryService.LotteryConfigView cfgView = lotteryService.config();
        if (!cfgView.enabled() || cfgView.currentIssue() == null || !"OPEN".equals(cfgView.currentIssue().status())) {
            return Step.NOT_READY;
        }
        String issueNo = cfgView.currentIssue().issueNo();
        AtomicLong issueCount = lotteryIssueTickets.computeIfAbsent(issueNo, k -> new AtomicLong(0));
        if (issueCount.get() >= MAX_BOT_TICKETS_PER_LOTTERY_ISSUE) {
            return Step.LIMIT;
        }
        if (lotteryIssueTickets.size() > 12) {
            lotteryIssueTickets.keySet().removeIf(k -> !k.equals(issueNo));
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int unit = cfgView.unitPrice();
        if (unit <= 0) {
            return Step.UNAVAILABLE;
        }
        int minMult = Math.max(1, Math.ceilDiv(cfgView.minBet(), unit));
        int maxMult = cfgView.maxBet() / unit;
        if (minMult > maxMult) {
            return Step.UNAVAILABLE;
        }
        int preferredMax = switch (bot.style()) {
            case "BOLD" -> 4;
            case "NORMAL" -> 3;
            default -> 1;
        };
        int desiredMult = minMult >= preferredMax ? minMult : rng.nextInt(minMult, Math.min(preferredMax, maxMult) + 1);
        int totalCost = desiredMult * cfgView.unitPrice();
        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.LOTTERY, totalCost).orElse(null);
        if (activeBot == null) {
            return Step.NO_FUNDS;
        }

        Set<Integer> reds = new TreeSet<>();
        while (reds.size() < 6) {
            reds.add(rng.nextInt(1, 34));
        }
        int blue = rng.nextInt(1, 17);

        lotteryService.buyTicket(activeBot.userId(), new ArrayList<>(reds), blue, desiredMult, reqId("lot"));
        issueCount.incrementAndGet();
        recordActivity(activeBot.userId(), GameCodes.LOTTERY);
        return Step.OK;
    }

    private Step playBlackjack(AiPlayerPoolService.BotAccount bot, boolean finishHand) {
        BlackjackService.HandView hand = blackjackService.activeHand(bot.userId()).orElse(null);
        boolean starting = hand == null;
        if (starting) {
            GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.BLACKJACK);
            int bet = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50, 100, 200});
            bot = ensureFundsOrSwitch(bot, GameCodes.BLACKJACK, Math.multiplyExact(bet, 2)).orElse(null);
            if (bot == null) {
                return Step.NO_FUNDS;
            }
            hand = blackjackService.start(bot.userId(), bet, reqId("bj"));
        }
        if ("PLAYING".equals(hand.status())) {
            poolService.trackHand(bot.userId(), GameCodes.BLACKJACK, true);
        }
        int steps = finishHand ? 12 : starting ? 0 : 1;
        while ("PLAYING".equals(hand.status()) && steps-- > 0) {
            hand = stepBlackjackDecision(bot, hand, Long.parseLong(hand.handId()));
        }
        if ("SETTLED".equals(hand.status())) {
            poolService.trackHand(bot.userId(), GameCodes.BLACKJACK, false);
            recordActivity(bot.userId(), GameCodes.BLACKJACK);
        }
        return Step.OK;
    }

    private BlackjackService.HandView stepBlackjackDecision(AiPlayerPoolService.BotAccount bot,
                                                            BlackjackService.HandView hand,
                                                            long handId) {
        int total = hand.playerTotal();
        int dealerUp = hand.dealerTotal();
        if (hand.canDouble()
                && ((total == 11) || (total == 10 && dealerUp <= 9) || (total == 9 && dealerUp >= 3 && dealerUp <= 6))
                && coinLedger.balanceOf(bot.userId()) >= hand.betAmount()) {
            return blackjackService.doubleDown(bot.userId(), handId);
        }
        boolean shouldHit;
        if (hand.playerSoft()) {
            shouldHit = total <= 17 || (total == 18 && dealerUp >= 9);
        } else {
            if (total <= 11) {
                shouldHit = true;
            } else if (total == 12) {
                shouldHit = dealerUp < 4 || dealerUp > 6;
            } else if (total <= 16) {
                shouldHit = dealerUp >= 7;
            } else {
                shouldHit = false;
            }
        }
        if ((shouldHit || !hand.canStand()) && hand.canHit()) {
            return blackjackService.hit(bot.userId(), handId);
        }
        if (hand.canStand()) {
            return blackjackService.stand(bot.userId(), handId);
        }
        throw new IllegalStateException("21 点牌局没有可用操作");
    }

    private Step playHoldem(AiPlayerPoolService.BotAccount bot, boolean finishHand) {
        HoldemService.HandView hand = holdemService.activeHand(bot.userId()).orElse(null);
        boolean starting = hand == null;
        if (starting) {
            GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.HOLDEM);
            int ante = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50, 100});
            bot = ensureFundsOrSwitch(bot, GameCodes.HOLDEM, Math.multiplyExact(ante, 6)).orElse(null);
            if (bot == null) {
                return Step.NO_FUNDS;
            }
            hand = holdemService.start(bot.userId(), ante, reqId("hd"));
        }
        if ("PLAYING".equals(hand.status())) {
            poolService.trackHand(bot.userId(), GameCodes.HOLDEM, true);
        }
        int steps = finishHand ? 6 : starting ? 0 : 1;
        while ("PLAYING".equals(hand.status()) && steps-- > 0) {
            hand = stepHoldemDecision(bot, hand, Long.parseLong(hand.handId()));
        }
        if ("SETTLED".equals(hand.status())) {
            poolService.trackHand(bot.userId(), GameCodes.HOLDEM, false);
            recordActivity(bot.userId(), GameCodes.HOLDEM);
        }
        return Step.OK;
    }

    private HoldemService.HandView stepHoldemDecision(AiPlayerPoolService.BotAccount bot,
                                                      HoldemService.HandView hand,
                                                      long handId) {
        if (hand.canBet1x() || hand.canBet2x()) {
            double equity = holdemEngine.playerEquity(handId, hand.street(), hand.playerCards(), hand.communityCards());
            double threshold = switch (bot.style()) {
                case "BOLD" -> 0.53;
                case "CONSERVATIVE" -> 0.65;
                default -> 0.58;
            };
            int balance = coinLedger.balanceOf(bot.userId());
            if (equity >= threshold + 0.16 && hand.canBet2x() && balance >= 2L * hand.anteAmount()) {
                return holdemService.bet(bot.userId(), handId, 2);
            }
            if (equity >= threshold && hand.canBet1x() && balance >= hand.anteAmount()) {
                return holdemService.bet(bot.userId(), handId, 1);
            }
        }
        // 当前玩法允许免费过牌，弱牌也不必无故放弃已经投入的底池。
        if (hand.canCheck()) {
            return holdemService.check(bot.userId(), handId);
        }
        if (hand.canFold()) {
            return holdemService.fold(bot.userId(), handId);
        }
        throw new IllegalStateException("德州牌局没有可用操作");
    }

    /** 轮换、关闭和停用时撤销本实例写过的旧游戏心跳，不碰真人或其他玩家。 */
    synchronized void refreshPresence(boolean force) {
        if (redis == null) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        Map<Long, String> current = new LinkedHashMap<>();
        poolService.onlineSnapshot().forEach((id, assignment) -> current.put(id, assignment.gameCode()));
        if (current.equals(publishedPresence) && (current.isEmpty()
                || (!force && nowMs - lastPresenceRefreshMs < PRESENCE_REFRESH_INTERVAL_MS))) {
            return;
        }
        try {
            redis.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
                publishedPresence.forEach((id, game) -> {
                    if (!game.equals(current.get(id))) {
                        connection.zSetCommands().zRem(presenceKey(game), id.toString().getBytes(StandardCharsets.UTF_8));
                    }
                });
                current.forEach((id, game) -> connection.zSetCommands().zAdd(
                        presenceKey(game), nowMs, id.toString().getBytes(StandardCharsets.UTF_8)));
                for (String game : new HashSet<>(current.values())) {
                    byte[] key = presenceKey(game);
                    connection.zSetCommands().zRemRangeByScore(key, 0, nowMs - 90_000L);
                    connection.keyCommands().expire(key, 180L);
                }
                return null;
            });
            publishedPresence = current;
            lastPresenceRefreshMs = nowMs;
        } catch (RuntimeException e) {
            log.debug("刷新 AI 在线心跳失败，将在下轮重试: {}", e.getMessage());
        }
    }

    private static byte[] presenceKey(String game) {
        return ("wz:presence:" + game).getBytes(StandardCharsets.UTF_8);
    }

    private boolean isCatalogPlayable(String gameCode) {
        return gameCatalogRepository.findByCode(gameCode)
                .map(cfg -> cfg.enabled() && !cfg.comingSoon())
                .orElse(false);
    }

    private int pickBetAmount(String style, int minBet, int maxBet, int step, int[] preferred) {
        List<Integer> candidates = new ArrayList<>();
        for (int amt : preferred) {
            if (amt >= minBet && amt <= maxBet && amt % step == 0) {
                candidates.add(amt);
            }
        }
        if (candidates.isEmpty()) {
            long aligned = (long) Math.ceilDiv(Math.max(1, minBet), step) * step;
            if (aligned > maxBet) {
                throw new BizException(ErrorCode.BET_OUT_OF_RANGE, "当前限额内没有合法档位");
            }
            return (int) aligned;
        }
        int n = candidates.size();
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        return switch (style) {
            case "CONSERVATIVE" -> candidates.get(rng.nextInt(Math.max(1, (n + 1) / 2)));
            case "BOLD" -> candidates.get(rng.nextInt(n / 2, n));
            default -> candidates.get(rng.nextInt(n));
        };
    }

    private void recordActivity(long userId, String gameCode) {
        gameRounds.computeIfAbsent(gameCode, k -> new AtomicLong(0)).incrementAndGet();
        LocalDateTime now = LocalDateTime.now();
        botActivities.compute(userId, (k, old) -> new BotActivity(
                old == null ? 1L : old.roundsPlayed() + 1L,
                gameCode,
                now));
    }

    private static String reqId(String prefix) {
        return "ai-" + prefix + "-" + UUID.randomUUID().toString().substring(0, 12);
    }

    public Map<String, Long> simulatedRoundsByGame() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String game : AiPlayerConfig.ALL_GAMES) {
            AtomicLong counter = gameRounds.get(game);
            result.put(game, counter == null ? 0L : counter.get());
        }
        return result;
    }

    public Map<Long, BotActivity> botActivitiesSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(botActivities));
    }
}
