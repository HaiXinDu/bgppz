package com.wz.bot;

import com.wz.baccarat.BaccaratService;
import com.wz.blackjack.BlackjackService;
import com.wz.common.exception.BizException;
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

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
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
 * AI 模拟玩家行为调度引擎：
 * 1. 定期刷新在线心跳（wz:presence:<gameCode>），让首页及大厅在线人数自然波动；
 * 2. 按真实玩家节奏模拟游玩老虎机、轮盘、双色球、21点、百家乐、德州扑克，
 *    当某个 AI 账号余额与专用钱包额度耗尽时自动切换至其他有余额的 AI 账号；
 * 3. 与斗地主、麻将的 BotPersonaProvider 配合，让匹配牌桌中的 AI 伪装为真人对局。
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
    private final StringRedisTemplate redis;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong lastPresenceRefreshMs = new AtomicLong(0L);
    private final ConcurrentHashMap<String, AtomicLong> gameRounds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, BotActivity> botActivities = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> lotteryIssueTickets = new ConcurrentHashMap<>();

    public record BotActivity(long roundsPlayed, String lastGame, LocalDateTime lastActionAt) {
    }

    public record BurstResult(int executedActions, Map<String, Integer> byGame) {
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
        if (!properties.isSchedulerEnabled()) {
            return;
        }
        AiPlayerConfig config = configRepository.get();
        if (!config.enabled()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            runTickInternal(config, false);
        } catch (RuntimeException e) {
            log.debug("AI 模拟调度 tick 跳过: {}", e.getMessage());
        } finally {
            running.set(false);
        }
    }

    /**
     * 供运营后台手动触发一轮模拟，立即刷新在线心跳并在每个已启用游戏中执行一次模拟操作。
     */
    public BurstResult runBurst() {
        AiPlayerConfig config = configRepository.get();
        if (!config.enabled()) {
            return new BurstResult(0, Map.of());
        }
        return runTickInternal(config, true);
    }

    BurstResult runTickInternal(AiPlayerConfig config, boolean burst) {
        poolService.syncOnlineRoster(config);
        long nowMs = System.currentTimeMillis();
        if (burst || nowMs - lastPresenceRefreshMs.get() >= PRESENCE_REFRESH_INTERVAL_MS) {
            refreshPresence(nowMs);
            lastPresenceRefreshMs.set(nowMs);
        }

        Map<String, Integer> executed = new LinkedHashMap<>();
        int total = 0;

        if (burst) {
            for (String game : SIMULATED_SINGLE_GAMES) {
                if (config.isGameEnabled(game) && isCatalogPlayable(game)) {
                    if (simulateGameStep(game, true)) {
                        executed.merge(game, 1, Integer::sum);
                        total++;
                    }
                }
            }
            return new BurstResult(total, executed);
        }

        int actions = decideActionCount(config.activityLevel());
        if (actions <= 0) {
            return new BurstResult(0, executed);
        }

        List<String> playable = new ArrayList<>();
        for (String game : SIMULATED_SINGLE_GAMES) {
            if (config.isGameEnabled(game) && isCatalogPlayable(game)) {
                playable.add(game);
            }
        }
        if (playable.isEmpty()) {
            return new BurstResult(0, executed);
        }

        for (int i = 0; i < actions; i++) {
            String pickedGame = pickWeightedGame(playable);
            if (simulateGameStep(pickedGame, false)) {
                executed.merge(pickedGame, 1, Integer::sum);
                total++;
            }
        }
        return new BurstResult(total, executed);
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

    private boolean simulateGameStep(String gameCode, boolean finishMultiStep) {
        Optional<AiPlayerPoolService.BotAccount> botOpt = poolService.pickOnlineBot(gameCode);
        if (botOpt.isEmpty()) {
            return false;
        }
        AiPlayerPoolService.BotAccount bot = botOpt.get();
        try {
            return switch (gameCode) {
                case GameCodes.SLOT -> playSlot(bot);
                case GameCodes.ROULETTE -> playRoulette(bot);
                case GameCodes.LOTTERY -> playLottery(bot);
                case GameCodes.BACCARAT -> playBaccarat(bot);
                case GameCodes.BLACKJACK -> playBlackjack(bot, finishMultiStep);
                case GameCodes.HOLDEM -> playHoldem(bot, finishMultiStep);
                default -> false;
            };
        } catch (BizException e) {
            log.debug("AI [{}] 模拟 {} 跳过: {}", bot.nickname(), gameCode, e.getMessage());
            return false;
        } catch (RuntimeException e) {
            log.debug("AI [{}] 模拟 {} 异常: {}", bot.nickname(), gameCode, e.getMessage());
            return false;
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
        return poolService.switchExhaustedAccount(bot.userId(), gameCode, minNeeded);
    }

    private boolean playSlot(AiPlayerPoolService.BotAccount bot) {
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.SLOT);
        int bet = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 5, new int[]{10, 25, 50, 100, 250});
        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.SLOT, bet).orElse(null);
        if (activeBot == null) {
            return false;
        }
        slotService.spin(activeBot.userId(), bet, reqId("slot"));
        recordActivity(activeBot.userId(), GameCodes.SLOT);
        return true;
    }

    private boolean playBaccarat(AiPlayerPoolService.BotAccount bot) {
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
            totalNeeded += sideBet;
        }

        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.BACCARAT, totalNeeded).orElse(null);
        if (activeBot == null) {
            return false;
        }
        baccaratService.deal(activeBot.userId(), bets, reqId("bacc"));
        recordActivity(activeBot.userId(), GameCodes.BACCARAT);
        return true;
    }

    private boolean playRoulette(AiPlayerPoolService.BotAccount bot) {
        RouletteService.RouletteStateView state = rouletteService.currentState();
        if (!state.enabled() || state.round() == null || !"BETTING".equals(state.round().status())) {
            return false;
        }
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.ROULETTE);
        int bet = pickBetAmount(bot.style(), cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50, 100, 200});
        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.ROULETTE, bet).orElse(null);
        if (activeBot == null) {
            return false;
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
        return true;
    }

    private boolean playLottery(AiPlayerPoolService.BotAccount bot) {
        LotteryService.LotteryConfigView cfgView = lotteryService.config();
        if (!cfgView.enabled() || cfgView.currentIssue() == null || !"OPEN".equals(cfgView.currentIssue().status())) {
            return false;
        }
        String issueNo = cfgView.currentIssue().issueNo();
        AtomicLong issueCount = lotteryIssueTickets.computeIfAbsent(issueNo, k -> new AtomicLong(0));
        if (issueCount.get() >= MAX_BOT_TICKETS_PER_LOTTERY_ISSUE) {
            return false;
        }
        if (lotteryIssueTickets.size() > 12) {
            lotteryIssueTickets.keySet().removeIf(k -> !k.equals(issueNo));
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int maxMult = Math.max(1, cfgView.maxBet() / Math.max(1, cfgView.unitPrice()));
        int desiredMult = switch (bot.style()) {
            case "BOLD" -> rng.nextInt(1, Math.min(4, maxMult) + 1);
            case "NORMAL" -> rng.nextInt(1, Math.min(3, maxMult) + 1);
            default -> 1;
        };
        int totalCost = desiredMult * cfgView.unitPrice();
        AiPlayerPoolService.BotAccount activeBot = ensureFundsOrSwitch(bot, GameCodes.LOTTERY, totalCost).orElse(null);
        if (activeBot == null) {
            return false;
        }

        Set<Integer> reds = new TreeSet<>();
        while (reds.size() < 6) {
            reds.add(rng.nextInt(1, 34));
        }
        int blue = rng.nextInt(1, 17);

        lotteryService.buyTicket(activeBot.userId(), new ArrayList<>(reds), blue, desiredMult, reqId("lot"));
        issueCount.incrementAndGet();
        recordActivity(activeBot.userId(), GameCodes.LOTTERY);
        return true;
    }

    private boolean playBlackjack(AiPlayerPoolService.BotAccount bot, boolean finishHand) {
        AiPlayerPoolService.BotAccount activeBot = bot;
        Optional<BlackjackService.HandView> activeOpt = blackjackService.activeHand(activeBot.userId());
        BlackjackService.HandView hand;
        if (activeOpt.isEmpty()) {
            GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.BLACKJACK);
            int bet = pickBetAmount(activeBot.style(), cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50, 100, 200});
            activeBot = ensureFundsOrSwitch(activeBot, GameCodes.BLACKJACK, bet * 2).orElse(null);
            if (activeBot == null) {
                return false;
            }
            hand = blackjackService.start(activeBot.userId(), bet, reqId("bj"));
            if (!"PLAYING".equals(hand.status())) {
                recordActivity(activeBot.userId(), GameCodes.BLACKJACK);
                return true;
            }
            if (!finishHand) {
                return true;
            }
        } else {
            hand = activeOpt.get();
        }

        int guard = 0;
        while ("PLAYING".equals(hand.status()) && guard++ < 8) {
            long handId = Long.parseLong(hand.handId());
            hand = stepBlackjackDecision(activeBot, hand, handId);
            if (!finishHand) {
                break;
            }
        }
        if (!"PLAYING".equals(hand.status())) {
            recordActivity(activeBot.userId(), GameCodes.BLACKJACK);
        }
        return true;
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
        if (shouldHit && hand.canHit()) {
            return blackjackService.hit(bot.userId(), handId);
        }
        return blackjackService.stand(bot.userId(), handId);
    }

    private boolean playHoldem(AiPlayerPoolService.BotAccount bot, boolean finishHand) {
        AiPlayerPoolService.BotAccount activeBot = bot;
        Optional<HoldemService.HandView> activeOpt = holdemService.activeHand(activeBot.userId());
        HoldemService.HandView hand;
        if (activeOpt.isEmpty()) {
            GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.HOLDEM);
            int ante = pickBetAmount(activeBot.style(), cfg.minBet(), cfg.maxBet(), 10, new int[]{10, 20, 50, 100});
            activeBot = ensureFundsOrSwitch(activeBot, GameCodes.HOLDEM, ante * 6).orElse(null);
            if (activeBot == null) {
                return false;
            }
            hand = holdemService.start(activeBot.userId(), ante, reqId("hd"));
            if (!finishHand) {
                return true;
            }
        } else {
            hand = activeOpt.get();
        }

        int guard = 0;
        while ("PLAYING".equals(hand.status()) && guard++ < 6) {
            long handId = Long.parseLong(hand.handId());
            hand = stepHoldemDecision(activeBot, hand, handId);
            if (!finishHand) {
                break;
            }
        }
        if (!"PLAYING".equals(hand.status())) {
            recordActivity(activeBot.userId(), GameCodes.HOLDEM);
        }
        return true;
    }

    private HoldemService.HandView stepHoldemDecision(AiPlayerPoolService.BotAccount bot,
                                                      HoldemService.HandView hand,
                                                      long handId) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        String rank = hand.playerHandRank();
        boolean strongMade = rank != null && !rank.equals("HIGH_CARD");
        boolean monster = rank != null && (rank.equals("TWO_PAIR") || rank.equals("THREE_OF_A_KIND")
                || rank.equals("STRAIGHT") || rank.equals("FLUSH") || rank.equals("FULL_HOUSE")
                || rank.equals("FOUR_OF_A_KIND") || rank.equals("STRAIGHT_FLUSH"));

        int bal = coinLedger.balanceOf(bot.userId());
        int ante = hand.anteAmount();

        if (monster && bal >= ante * 2 && rng.nextInt(100) < 75) {
            return holdemService.bet(bot.userId(), handId, rng.nextInt(100) < 55 ? 2 : 1);
        }
        if (strongMade && bal >= ante && rng.nextInt(100) < (bot.style().equals("BOLD") ? 65 : 42)) {
            return holdemService.bet(bot.userId(), handId, 1);
        }
        if ("PREFLOP".equals(hand.street()) && bal >= ante && rng.nextInt(100) < (bot.style().equals("BOLD") ? 35 : 18)) {
            return holdemService.bet(bot.userId(), handId, 1);
        }
        if (("TURN".equals(hand.street()) || "RIVER".equals(hand.street()))
                && !strongMade
                && rng.nextInt(100) < 12) {
            return holdemService.fold(bot.userId(), handId);
        }
        return holdemService.check(bot.userId(), handId);
    }

    private void refreshPresence(long nowMs) {
        if (redis == null) {
            return;
        }
        try {
            Map<Long, AiPlayerPoolService.OnlineAssignment> snapshot = poolService.onlineSnapshot();
            if (snapshot.isEmpty()) {
                return;
            }
            java.util.Set<String> touchedKeys = new java.util.HashSet<>();
            long cutoff = nowMs - 90_000L;
            long ttlSec = 180L;
            redis.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
                for (AiPlayerPoolService.OnlineAssignment assignment : snapshot.values()) {
                    String keyStr = "wz:presence:" + assignment.gameCode();
                    byte[] keyBytes = keyStr.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    byte[] memberBytes = String.valueOf(assignment.userId()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    connection.zSetCommands().zAdd(keyBytes, nowMs, memberBytes);
                    touchedKeys.add(keyStr);
                }
                for (String keyStr : touchedKeys) {
                    byte[] keyBytes = keyStr.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    connection.zSetCommands().zRemRangeByScore(keyBytes, 0, cutoff);
                    connection.keyCommands().expire(keyBytes, ttlSec);
                }
                return null;
            });
        } catch (RuntimeException e) {
            log.debug("刷新 AI 在线心跳失败（Redis 可能未启动）: {}", e.getMessage());
        }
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
            int aligned = ((minBet + step - 1) / step) * step;
            return Math.min(maxBet, Math.max(minBet, aligned));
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
