package com.wz.bot;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.BotStrategy;
import com.wz.ai.bot.BotStyle;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.winrate.WinRateTable;
import com.wz.baccarat.BaccaratService;
import com.wz.blackjack.BlackjackService;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.hand.Settlement;
import com.wz.ddzz.play.Play;
import com.wz.deal.CommitReveal;
import com.wz.deal.DealPipeline;
import com.wz.deal.DealRequest;
import com.wz.deal.DealResult;
import com.wz.holdem.HoldemEvaluator;
import com.wz.holdem.HoldemService;
import com.wz.lottery.LotteryService;
import com.wz.mahjong.MahjongBot;
import com.wz.mahjong.MahjongGameState;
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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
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
 * 3. 低频在内存驱动斗地主与麻将的多人 AI 互打自对弈（不污染真人匹配池，零和结算）；
 * 4. 与斗地主、麻将的 BotPersonaProvider 配合，让匹配牌桌中的 AI 伪装为真人对局。
 */
@Service
public class AiPlayerSimulator {

    private static final Logger log = LoggerFactory.getLogger(AiPlayerSimulator.class);
    private static final List<String> SIMULATED_GAMES = List.of(
            GameCodes.SLOT,
            GameCodes.ROULETTE,
            GameCodes.LOTTERY,
            GameCodes.BLACKJACK,
            GameCodes.BACCARAT,
            GameCodes.HOLDEM,
            GameCodes.DDZZ,
            GameCodes.MAHJONG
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

    private final HoldemEvaluator holdemEvaluator = new HoldemEvaluator();
    private final DealPipeline ddzzDealPipeline = new DealPipeline(WinRateTable.empty());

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
            for (String game : SIMULATED_GAMES) {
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
        for (String game : SIMULATED_GAMES) {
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
                case GameCodes.ROULETTE -> 24;
                case GameCodes.SLOT -> 22;
                case GameCodes.BACCARAT -> 18;
                case GameCodes.BLACKJACK -> 16;
                case GameCodes.HOLDEM -> 15;
                case GameCodes.DDZZ -> 10;
                case GameCodes.MAHJONG -> 8;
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
        if (GameCodes.DDZZ.equals(gameCode)) {
            try {
                return playDdzzSimulation();
            } catch (RuntimeException e) {
                log.debug("AI 斗地主自对弈跳过: {}", e.getMessage());
                return false;
            }
        }
        if (GameCodes.MAHJONG.equals(gameCode)) {
            try {
                return playMahjongSimulation();
            } catch (RuntimeException e) {
                log.debug("AI 麻将自对弈跳过: {}", e.getMessage());
                return false;
            }
        }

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

    private List<AiPlayerPoolService.BotAccount> pickFundedBots(String gameCode, int count, int minNeeded) {
        List<AiPlayerPoolService.BotAccount> candidates = poolService.pickOnlineBots(gameCode, count + 4);
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<AiPlayerPoolService.BotAccount> funded = new ArrayList<>(count);
        Set<Long> usedIds = new HashSet<>();
        for (AiPlayerPoolService.BotAccount candidate : candidates) {
            if (!usedIds.add(candidate.userId())) {
                continue;
            }
            Optional<AiPlayerPoolService.BotAccount> active = ensureFundsOrSwitch(candidate, gameCode, minNeeded);
            if (active.isEmpty()) {
                continue;
            }
            AiPlayerPoolService.BotAccount chosen = active.get();
            if (chosen.userId() != candidate.userId() && !usedIds.add(chosen.userId())) {
                continue;
            }
            funded.add(chosen);
            if (funded.size() >= count) {
                return funded;
            }
        }
        return funded;
    }

    /**
     * 内存斗地主 AI 互打（3 名不同 AI 使用 HARD 策略 + 各自人设风格，不创建真人匹配桌，零和结算）。
     */
    boolean playDdzzSimulation() {
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.DDZZ);
        int maxBase = Math.max(cfg.minBet(), Math.min(cfg.maxBet(), 20));
        int baseScore = pickBetAmount("NORMAL", cfg.minBet(), maxBase, 1, new int[]{1, 2, 5, 10});
        List<AiPlayerPoolService.BotAccount> players = pickFundedBots(GameCodes.DDZZ, 3, baseScore * 6);
        if (players.size() < 3) {
            return false;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        GameMode mode = rng.nextInt(100) < 30 ? GameMode.NO_SHUFFLE : GameMode.CLASSIC;
        BotStrategy[] strategies = new BotStrategy[3];
        BotStyle[] styles = new BotStyle[3];
        for (int s = 0; s < 3; s++) {
            strategies[s] = new RuleBotStrategy(BotLevel.HARD, rng.nextLong());
            styles[s] = BotStyle.parse(players.get(s).style());
        }

        HandState settledState = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            String seed = CommitReveal.newServerSeed();
            long simTableId = rng.nextLong(100_000L, 9_999_999L);
            DealResult deal = ddzzDealPipeline.deal(new DealRequest(simTableId, attempt + 1, seed, null, -1, mode));
            HandState state = HandState.standard(deal.hands(), deal.bottom(), rng.nextInt(3), baseScore);
            if (cfg.maxPayout() > 0) {
                state.limitPayout(cfg.maxPayout());
            }

            int[] playedCounts = new int[Card.RANK_BIG_JOKER + 1];
            int steps = 0;
            while ((state.status() == HandStatus.BIDDING || state.status() == HandStatus.PLAYING) && steps++ < 400) {
                int seat = state.currentSeat();
                if (state.status() == HandStatus.BIDDING) {
                    int bid = strategies[seat].chooseBid(
                            state.handOf(seat), state.highestBid(), state.bidsMade(), mode, styles[seat]);
                    state.bid(seat, bid);
                } else {
                    int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
                    Play choice = strategies[seat].choose(new BotContext(
                            seat, state.handOf(seat), state.lastPlay(), state.lastPlaySeat(),
                            state.landlordSeat(), sizes, playedCounts, mode, styles[seat]));
                    if (choice.isPass()) {
                        state.pass(seat);
                    } else {
                        state.play(seat, choice.cards());
                        for (Card card : choice.cards()) {
                            playedCounts[card.rank()]++;
                        }
                    }
                }
            }
            if (state.status() == HandStatus.SETTLE && state.settlement() != null) {
                settledState = state;
                break;
            }
        }
        if (settledState == null) {
            return false;
        }

        Settlement settlement = settledState.settlement();
        String simId = reqId("ddzz");
        int collected = 0;
        List<Integer> winners = new ArrayList<>(2);
        for (int s = 0; s < 3; s++) {
            int delta = settlement.deltaOf(s);
            if (delta < 0) {
                long uid = players.get(s).userId();
                int bal = coinLedger.balanceOf(uid);
                int charge = Math.min(-delta, Math.max(0, bal));
                if (charge > 0) {
                    coinLedger.debit(uid, charge, GameCodes.DDZZ, simId + ":s" + s,
                            "GAME_BET", "AI斗地主对局结算");
                    collected += charge;
                }
            } else if (delta > 0) {
                winners.add(s);
            }
        }
        if (collected > 0 && !winners.isEmpty()) {
            if (winners.size() == 1) {
                int ws = winners.get(0);
                coinLedger.credit(players.get(ws).userId(), collected, GameCodes.DDZZ, simId + ":s" + ws,
                        "GAME_WIN", "AI斗地主对局结算");
            } else {
                int share0 = collected / winners.size();
                int remainder = collected - share0 * winners.size();
                for (int i = 0; i < winners.size(); i++) {
                    int ws = winners.get(i);
                    int payout = share0 + (i == 0 ? remainder : 0);
                    if (payout > 0) {
                        coinLedger.credit(players.get(ws).userId(), payout, GameCodes.DDZZ, simId + ":s" + ws,
                                "GAME_WIN", "AI斗地主对局结算");
                    }
                }
            }
        }

        recordMultiPlayerActivity(players, GameCodes.DDZZ);
        return true;
    }

    /**
     * 内存麻将 AI 互打（4 名不同 AI 使用 HARD 策略 + 各自人设风格，不污染真人匹配桌，零和结算）。
     */
    boolean playMahjongSimulation() {
        GameConfig cfg = gameCatalogRepository.requireConfig(GameCodes.MAHJONG);
        int maxBase = Math.max(cfg.minBet(), Math.min(cfg.maxBet(), 10));
        int baseScore = pickBetAmount("NORMAL", cfg.minBet(), maxBase, 1, new int[]{1, 2, 5, 10});
        List<AiPlayerPoolService.BotAccount> players = pickFundedBots(GameCodes.MAHJONG, 4, baseScore * 8);
        if (players.size() < 4) {
            return false;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        long nowMs = System.currentTimeMillis();
        long matchId = rng.nextLong(100_000L, 999_999_999L);
        MahjongGameState state = MahjongGameState.deal(
                matchId, 1, baseScore, cfg.maxPayout(), rng.nextInt(4), ProvableRandom.newServerSeed(), nowMs);

        int steps = 0;
        while (!"SETTLED".equals(state.phase()) && steps++ < 400) {
            if ("CLAIMING".equals(state.phase())) {
                for (Integer seatNo : List.copyOf(state.pendingSeats())) {
                    String action = MahjongBot.decideClaim(
                            state, seatNo, state.pendingActionsOf(seatNo), "HARD", players.get(seatNo).style());
                    state.submitClaim(seatNo, action, nowMs);
                    if (!"CLAIMING".equals(state.phase())) {
                        break;
                    }
                }
            } else if ("PLAYING".equals(state.phase())) {
                int seatNo = state.currentSeat();
                MahjongBot.TurnDecision decision = MahjongBot.decideTurn(
                        state, seatNo, "HARD", players.get(seatNo).style());
                switch (decision.action()) {
                    case "ZIMO" -> state.zimo(seatNo, nowMs);
                    case "KONG" -> state.turnKong(seatNo, decision.tile(), nowMs);
                    default -> state.discard(seatNo, decision.tile(), nowMs);
                }
            } else {
                break;
            }
        }
        if (!"SETTLED".equals(state.phase())) {
            return false;
        }

        Integer winnerSeat = state.winnerSeat();
        if (winnerSeat != null) {
            int[] deltas = state.deltas();
            String simId = reqId("mj");
            int collected = 0;
            for (int s = 0; s < MahjongGameState.SEAT_COUNT; s++) {
                if (s == winnerSeat || deltas[s] >= 0) {
                    continue;
                }
                long uid = players.get(s).userId();
                int bal = coinLedger.balanceOf(uid);
                int charge = Math.min(-deltas[s], Math.max(0, bal));
                if (charge > 0) {
                    coinLedger.debit(uid, charge, GameCodes.MAHJONG, simId + ":s" + s,
                            "GAME_BET", "AI麻将对局结算");
                    collected += charge;
                }
            }
            if (collected > 0) {
                coinLedger.credit(players.get(winnerSeat).userId(), collected, GameCodes.MAHJONG,
                        simId + ":s" + winnerSeat, "GAME_WIN", "AI麻将对局结算");
            }
        }

        recordMultiPlayerActivity(players, GameCodes.MAHJONG);
        return true;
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
        int bal = coinLedger.balanceOf(bot.userId());
        String action = decideHoldemAction(bot.style(), hand, bal, ThreadLocalRandom.current().nextInt(100));
        return switch (action) {
            case "BET2" -> holdemService.bet(bot.userId(), handId, 2);
            case "BET1" -> holdemService.bet(bot.userId(), handId, 1);
            case "FOLD" -> holdemService.fold(bot.userId(), handId);
            default -> holdemService.check(bot.userId(), handId);
        };
    }

    /**
     * 德州扑克 AI 决策（零作弊、按底牌质量 + 公共牌真实贡献 + 听牌评估 + 风格调节；免费过牌时绝不白白弃牌）。
     */
    String decideHoldemAction(String styleRaw, HoldemService.HandView hand, int balance, int roll0to99) {
        String style = styleRaw == null ? "NORMAL" : styleRaw;
        int ante = hand.anteAmount();
        boolean canBet1 = hand.canBet1x() && balance >= ante;
        boolean canBet2 = hand.canBet2x() && balance >= ante * 2;
        boolean canCheck = hand.canCheck();
        List<String> hole = hand.playerCards();
        List<String> board = hand.communityCards();

        if ("PREFLOP".equals(hand.street())) {
            int preflopTier = evaluatePreflopTier(hole);
            if (preflopTier >= 3) {
                if (canBet2 && (!"CONSERVATIVE".equals(style) || roll0to99 < 60)) {
                    return "BET2";
                }
                if (canBet1) {
                    return "BET1";
                }
            } else if (preflopTier == 2) {
                int betChance = "BOLD".equals(style) ? 85 : "CONSERVATIVE".equals(style) ? 45 : 68;
                if (canBet1 && roll0to99 < betChance) {
                    return "BET1";
                }
            } else if (preflopTier == 1) {
                int betChance = "BOLD".equals(style) ? 32 : "CONSERVATIVE".equals(style) ? 5 : 15;
                if (canBet1 && roll0to99 < betChance) {
                    return "BET1";
                }
            }
            return canCheck ? "CHECK" : (canBet1 && preflopTier >= 1 ? "BET1" : "FOLD");
        }

        // 翻后评估真实手牌强度（区分公共牌公对 vs 自己击中顶对/超对/两对+/强听牌）
        PostflopStrength strength = evaluatePostflopStrength(hole, board, hand.playerHandRank());
        if (strength == PostflopStrength.MONSTER) {
            if (canBet2 && roll0to99 < ("CONSERVATIVE".equals(style) ? 70 : 88)) {
                return "BET2";
            }
            if (canBet1) {
                return "BET1";
            }
        } else if (strength == PostflopStrength.STRONG_MADE) {
            int bet2Chance = "BOLD".equals(style) ? 35 : "CONSERVATIVE".equals(style) ? 10 : 20;
            if (canBet2 && roll0to99 < bet2Chance) {
                return "BET2";
            }
            int bet1Chance = "BOLD".equals(style) ? 82 : "CONSERVATIVE".equals(style) ? 52 : 68;
            if (canBet1 && roll0to99 < bet1Chance) {
                return "BET1";
            }
        } else if (strength == PostflopStrength.STRONG_DRAW) {
            int semiBluffChance = "BOLD".equals(style) ? 45 : "CONSERVATIVE".equals(style) ? 10 : 24;
            if (canBet1 && roll0to99 < semiBluffChance) {
                return "BET1";
            }
        } else if (strength == PostflopStrength.MEDIUM_MADE) {
            int thinValueChance = "BOLD".equals(style) ? 32 : "CONSERVATIVE".equals(style) ? 8 : 18;
            if (canBet1 && roll0to99 < thinValueChance) {
                return "BET1";
            }
        }

        // 过牌免费时绝不白扔底池权益
        return canCheck ? "CHECK" : "FOLD";
    }

    /**
     * 翻前起手牌分档：3=顶级(AA-JJ/AK/AQs), 2=强牌(TT-88/AJ-AT/KQ/KJ/QJs), 1=可玩投机牌, 0=弱牌。
     */
    private int evaluatePreflopTier(List<String> hole) {
        if (hole == null || hole.size() < 2) {
            return 1;
        }
        int r0 = holdemEvaluator.rankValue(hole.get(0));
        int r1 = holdemEvaluator.rankValue(hole.get(1));
        int hi = Math.max(r0, r1);
        int lo = Math.min(r0, r1);
        boolean suited = holdemEvaluator.suitOf(hole.get(0)) == holdemEvaluator.suitOf(hole.get(1));
        boolean pair = hi == lo;
        int gap = hi - lo;

        if (pair) {
            if (hi >= 11) return 3; // AA, KK, QQ, JJ
            if (hi >= 8) return 2;  // TT, 99, 88
            return 1;               // 77..22
        }
        if (hi == 14) {
            if (lo == 13 || (lo == 12 && suited)) return 3; // AK, AQs
            if (lo >= 10 || (suited && lo >= 8)) return 2;  // AQ, AJ, AT, A9s, A8s
            if (suited || lo >= 7) return 1;
            return 0;
        }
        if (hi == 13 && lo >= 11) {
            return 2; // KQ, KJ
        }
        if (suited && hi >= 10 && lo >= 9) {
            return 2; // QJs, QTs, JTs, KTs
        }
        if (suited && gap <= 2 && lo >= 5) {
            return 1; // 同花连张/隔张
        }
        if (hi >= 12 && lo >= 10) {
            return 1; // QJo, KTo, QTo
        }
        return 0;
    }

    private enum PostflopStrength {
        WEAK,
        MEDIUM_MADE,
        STRONG_DRAW,
        STRONG_MADE,
        MONSTER
    }

    private PostflopStrength evaluatePostflopStrength(List<String> hole, List<String> board, String fallbackRank) {
        if (hole == null || hole.size() < 2 || board == null || board.size() < 3) {
            if (fallbackRank == null || "HIGH_CARD".equals(fallbackRank)) {
                return PostflopStrength.WEAK;
            }
            if ("ONE_PAIR".equals(fallbackRank)) {
                return PostflopStrength.MEDIUM_MADE;
            }
            return PostflopStrength.MONSTER;
        }

        List<String> all = new ArrayList<>(hole.size() + board.size());
        all.addAll(hole);
        all.addAll(board);
        HoldemEvaluator.EvaluatedHand eval = holdemEvaluator.evaluateBest(all);

        int[] boardRankCounts = new int[15];
        int maxBoardRank = 0;
        for (String card : board) {
            int r = holdemEvaluator.rankValue(card);
            boardRankCounts[r]++;
            if (r > maxBoardRank) {
                maxBoardRank = r;
            }
        }
        int r0 = holdemEvaluator.rankValue(hole.get(0));
        int r1 = holdemEvaluator.rankValue(hole.get(1));
        int hiHole = Math.max(r0, r1);
        int loHole = Math.min(r0, r1);
        boolean pocketPair = r0 == r1;

        // 若河牌 5 张公共牌本身就等于最佳成牌（纯玩公共牌），不按强牌加注
        if (board.size() == 5 && holdemEvaluator.evaluateFive(board).compareTo(eval) >= 0) {
            return PostflopStrength.WEAK;
        }

        return switch (eval.category()) {
            case ROYAL_FLUSH, STRAIGHT_FLUSH, FOUR_OF_A_KIND, FULL_HOUSE, FLUSH, STRAIGHT -> PostflopStrength.MONSTER;
            case THREE_OF_A_KIND -> {
                int tripsRank = eval.tiebreakers().get(0);
                if (boardRankCounts[tripsRank] >= 3) {
                    yield hiHole >= 13 ? PostflopStrength.MEDIUM_MADE : PostflopStrength.WEAK;
                }
                yield PostflopStrength.MONSTER;
            }
            case TWO_PAIR -> {
                int p1 = eval.tiebreakers().get(0);
                int p2 = eval.tiebreakers().get(1);
                boolean p1OnBoard = boardRankCounts[p1] >= 2;
                boolean p2OnBoard = boardRankCounts[p2] >= 2;
                if (p1OnBoard && p2OnBoard) {
                    yield PostflopStrength.WEAK;
                }
                if (p1OnBoard || p2OnBoard) {
                    yield (p1 == maxBoardRank || (pocketPair && r0 > maxBoardRank))
                            ? PostflopStrength.STRONG_MADE
                            : PostflopStrength.MEDIUM_MADE;
                }
                yield PostflopStrength.MONSTER;
            }
            case ONE_PAIR -> {
                int pairRank = eval.tiebreakers().get(0);
                // 仅公共牌成对、己方底牌未击中时按弱牌处理
                if (boardRankCounts[pairRank] >= 2) {
                    yield hasStrongDraw(hole, board) ? PostflopStrength.STRONG_DRAW : PostflopStrength.WEAK;
                }
                if (pocketPair && r0 > maxBoardRank) {
                    yield PostflopStrength.STRONG_MADE; // 超对
                }
                if (pairRank == maxBoardRank) {
                    int kicker = (r0 == pairRank) ? r1 : r0;
                    yield kicker >= 10 ? PostflopStrength.STRONG_MADE : PostflopStrength.MEDIUM_MADE;
                }
                yield hasStrongDraw(hole, board) ? PostflopStrength.STRONG_DRAW : PostflopStrength.MEDIUM_MADE;
            }
            case HIGH_CARD -> hasStrongDraw(hole, board) ? PostflopStrength.STRONG_DRAW : PostflopStrength.WEAK;
        };
    }

    private boolean hasStrongDraw(List<String> hole, List<String> board) {
        if (board.size() >= 5) {
            return false; // 河牌没有听牌机会
        }
        int[] suitCounts = new int[4];
        int[] holeSuitCounts = new int[4];
        int rankMask = 0;
        int holeRankMask = 0;
        for (String card : hole) {
            int s = suitIndex(holdemEvaluator.suitOf(card));
            suitCounts[s]++;
            holeSuitCounts[s]++;
            int bit = 1 << (holdemEvaluator.rankValue(card) - 2);
            rankMask |= bit;
            holeRankMask |= bit;
        }
        for (String card : board) {
            suitCounts[suitIndex(holdemEvaluator.suitOf(card))]++;
            rankMask |= 1 << (holdemEvaluator.rankValue(card) - 2);
        }
        for (int s = 0; s < 4; s++) {
            if (suitCounts[s] == 4 && holeSuitCounts[s] >= 1) {
                return true; // 4 张同花听牌
            }
        }
        // 两头顺听牌（4 张连续点数且至少含 1 张底牌）
        for (int start = 0; start <= 9; start++) {
            int four = 0xF << start;
            if ((rankMask & four) == four && (holeRankMask & four) != 0) {
                return true;
            }
        }
        return false;
    }

    private static int suitIndex(char suit) {
        return switch (suit) {
            case 'S' -> 0;
            case 'H' -> 1;
            case 'D' -> 2;
            default -> 3;
        };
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

    private void recordMultiPlayerActivity(List<AiPlayerPoolService.BotAccount> players, String gameCode) {
        gameRounds.computeIfAbsent(gameCode, k -> new AtomicLong(0)).incrementAndGet();
        LocalDateTime now = LocalDateTime.now();
        for (AiPlayerPoolService.BotAccount bot : players) {
            botActivities.compute(bot.userId(), (k, old) -> new BotActivity(
                    old == null ? 1L : old.roundsPlayed() + 1L,
                    gameCode,
                    now));
        }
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
