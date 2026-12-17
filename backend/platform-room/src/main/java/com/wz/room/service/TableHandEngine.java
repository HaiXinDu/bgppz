package com.wz.room.service;

import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.BotStrategy;
import com.wz.common.bot.BotStyle;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.deal.CommitReveal;
import com.wz.deal.DealPipeline;
import com.wz.deal.DealRequest;
import com.wz.deal.DealResult;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.DealPolicyResolver;
import com.wz.deal.policy.KillSwitch;
import com.wz.deal.policy.PolicyContext;
import com.wz.room.model.HandRuntime;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;
import com.wz.room.model.TableStatus;
import com.wz.room.repo.GameRepository;
import com.wz.room.snapshot.TableSnapshot;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import com.wz.score.game.rules.RoundRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 斗地主局内状态流转引擎：开局发牌、叫分、出牌、不出、提示、托管、超时自动出牌与快捷语。
 */
final class TableHandEngine {

    private static final Logger log = LoggerFactory.getLogger(TableHandEngine.class);
    private static final long ROBOT_TURN_DELAY_MS = 800;
    private static final int TIMEOUTS_BEFORE_TAKEOVER = 2;
    private static final String SOURCE_HUMAN = "HUMAN";
    private static final String SOURCE_BOT = "BOT";
    private static final String SOURCE_TIMEOUT = "TIMEOUT";
    private static final int HINT_LIMIT = 8;

    private static final Set<String> STICKERS = Set.of(
            "naiwa_like", "naiwa_think", "naiwa_shrug", "naiwa_laugh", "naiwa_idle");
    private static final Set<String> QUICK_CHATS = Set.of(
            "快点吧，我等的花儿都谢了",
            "你是 GG 还是 MM",
            "和你合作真是太愉快了",
            "不好意思，我要离开一会",
            "不要吵了，专心玩吧",
            "你的牌打得也太好了",
            "大家好，很高兴见到各位",
            "倒茶",
            "👍",
            "😂",
            "👏",
            "💣",
            "☕",
            "🌹");

    private final DealPipeline dealPipeline;
    private final DealPolicyProvider policyProvider;
    private final KillSwitch killSwitch;
    private final GameRepository repository;
    private final TableBroadcaster broadcaster;
    private final CoinLedger coinLedger;
    private final TableSettlementAndRecovery settlement;
    private final LongSupplier clock;
    private final Supplier<RoundRules> roundRulesSupplier;
    private final IntFunction<GameConfig> catalogChecker;
    private final Supplier<UserPolicyStatsStore> userPolicyStatsStore;

    TableHandEngine(DealPipeline dealPipeline,
                    DealPolicyProvider policyProvider,
                    KillSwitch killSwitch,
                    GameRepository repository,
                    TableBroadcaster broadcaster,
                    CoinLedger coinLedger,
                    TableSettlementAndRecovery settlement,
                    LongSupplier clock,
                    Supplier<RoundRules> roundRulesSupplier,
                    IntFunction<GameConfig> catalogChecker) {
        this(dealPipeline, policyProvider, killSwitch, repository, broadcaster, coinLedger,
                settlement, clock, roundRulesSupplier, catalogChecker, () -> null);
    }

    TableHandEngine(DealPipeline dealPipeline,
                    DealPolicyProvider policyProvider,
                    KillSwitch killSwitch,
                    GameRepository repository,
                    TableBroadcaster broadcaster,
                    CoinLedger coinLedger,
                    TableSettlementAndRecovery settlement,
                    LongSupplier clock,
                    Supplier<RoundRules> roundRulesSupplier,
                    IntFunction<GameConfig> catalogChecker,
                    Supplier<UserPolicyStatsStore> userPolicyStatsStore) {
        this.dealPipeline = dealPipeline;
        this.policyProvider = policyProvider;
        this.killSwitch = killSwitch;
        this.repository = repository;
        this.broadcaster = broadcaster;
        this.coinLedger = coinLedger;
        this.settlement = settlement;
        this.clock = clock;
        this.roundRulesSupplier = roundRulesSupplier;
        this.catalogChecker = catalogChecker;
        this.userPolicyStatsStore = userPolicyStatsStore == null ? () -> null : userPolicyStatsStore;
    }

    void bid(Table table, Seat seat, int score) {
        HandRuntime hand = requireHand(table);
        seat.resetTimeout();
        hand.state().bid(seat.no(), score);
        hand.record(TableSnapshot.ActionRecord.bid(seat.no(), score));
        persistBid(hand, seat.no(), score, SOURCE_HUMAN);
        afterBid(table, hand);
        settlement.broadcast(table);
    }

    void play(Table table, Seat seat, List<String> cardCodes) {
        HandRuntime hand = requireHand(table);
        List<Card> cards = cardCodes.stream().map(Card::parse).toList();
        seat.resetTimeout();
        hand.state().play(seat.no(), cards);
        hand.record(TableSnapshot.ActionRecord.play(seat.no(), cardCodes));
        Play play = PlayParser.parse(cards);
        persistPlay(hand, seat.no(), play, SOURCE_HUMAN);
        afterAction(table, hand);
        settlement.sendHandIfPresent(table, seat.no());
        settlement.broadcast(table);
    }

    void pass(Table table, Seat seat) {
        HandRuntime hand = requireHand(table);
        seat.resetTimeout();
        hand.state().pass(seat.no());
        hand.record(TableSnapshot.ActionRecord.pass(seat.no()));
        persistPlay(hand, seat.no(), Play.pass(), SOURCE_HUMAN);
        afterAction(table, hand);
        settlement.broadcast(table);
    }

    List<List<String>> hint(Table table, int seatNo) {
        HandRuntime hand = requireHand(table);
        HandState state = hand.state();
        if (state.currentSeat() != seatNo) {
            throw new BizException(ErrorCode.NOT_YOUR_TURN, "还没轮到你出牌");
        }
        List<Play> candidates = new ArrayList<>();
        if (state.lastPlay() == null) {
            SplitResult split = HandSplitter.splitForPlay(state.handOf(seatNo));
            candidates.addAll(split.plays());
            candidates.sort(Comparator
                    .comparingInt((Play play) -> play.bomb() ? 1 : 0)
                    .thenComparingInt(play -> -play.length())
                    .thenComparingInt(Play::mainRank));
        } else {
            // 同一主牌可能有多种带法，先给每个点数和炸弹各留一个提示位置。
            List<Play> alternatives = new ArrayList<>();
            for (Play play : PlayGenerator.beating(state.handOf(seatNo), state.lastPlay())) {
                Play previous = candidates.isEmpty() ? null : candidates.getLast();
                if (previous != null && previous.type() == play.type() && previous.mainRank() == play.mainRank()) {
                    alternatives.add(play);
                } else {
                    candidates.add(play);
                }
            }
            candidates.addAll(alternatives);
        }
        return candidates.stream().limit(HINT_LIMIT)
                .map(play -> play.cards().stream().map(Card::code).toList())
                .toList();
    }

    void trustee(Table table, Seat seat) {
        if (table.status() != TableStatus.PLAYING) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前没有进行中的对局");
        }
        if (seat.robot()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "已经在托管中");
        }
        seat.setRobot(true);
        HandRuntime hand = table.hand();
        if (hand != null && hand.state().currentSeat() == seat.no()) {
            hand.resetDeadline(clock.getAsLong() + ROBOT_TURN_DELAY_MS);
        }
        settlement.broadcast(table);
        broadcaster.broadcast(table.id(), TableService.TableEvent.system(seat.nickname() + " 开启了托管"));
    }

    void cancelTrustee(Table table, Seat seat) {
        if (seat.left()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "本局已离开，请重新加入牌桌");
        }
        if (!seat.robot()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前未处于托管状态");
        }
        seat.setRobot(false);
        seat.setOnline(true);
        seat.resetTimeout();
        HandRuntime hand = table.hand();
        if (hand != null && table.status() == TableStatus.PLAYING
                && hand.state().currentSeat() == seat.no()) {
            hand.resetDeadline(deadlineFor(table, hand.state()));
        }
        settlement.broadcast(table);
        broadcaster.broadcast(table.id(), TableService.TableEvent.system(seat.nickname() + " 已结束托管"));
    }

    void chat(Table table, int seatNo, String text) {
        if (text != null && STICKERS.contains(text)) {
            if (!table.seat(seatNo).trySendSticker(clock.getAsLong())) {
                throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "每 3 秒可发送一次表情");
            }
            broadcaster.broadcast(table.id(), TableService.TableEvent.sticker(seatNo, text));
            return;
        }
        if (text == null || !QUICK_CHATS.contains(text)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "快捷语不可用");
        }
        broadcaster.broadcast(table.id(), TableService.TableEvent.chat(seatNo, text));
    }

    void handleTimeout(Table table, HandRuntime hand) {
        HandState state = hand.state();
        if (state.status() != HandStatus.BIDDING && state.status() != HandStatus.PLAYING) {
            return;
        }
        int seatNo = state.currentSeat();
        Seat seat = table.seat(seatNo);
        if (!seat.robot()) {
            seat.increaseTimeout();
            if (seat.timeoutCount() >= TIMEOUTS_BEFORE_TAKEOVER) {
                seat.setRobot(true);
            }
        }
        log.debug("超时处理 table={} seat={} status={}", table.id(), seatNo, state.status());

        if (state.status() == HandStatus.BIDDING) {
            int score = seat.robot() ? botBid(table, state) : 0;
            state.bid(seatNo, score);
            hand.record(TableSnapshot.ActionRecord.bid(seatNo, score));
            persistBid(hand, seatNo, score, sourceFor(seat));
            afterBid(table, hand);
        } else {
            autoPlay(table, hand, seatNo);
        }
        settlement.broadcast(table);
    }

    void startHand(Table table) {
        int nextRound = table.roundNo() + 1;
        List<Long> humans = settlement.humanUserIds(table);
        boolean charged = false;
        try {
            var config = catalogChecker.apply(table.baseScore());
            RoundRules roundRules = roundRulesSupplier.get();
            var rules = roundRules.current(GameCodes.DDZZ, config.maxPayout());
            if (settlement.realMoneyTable(table) && !humans.isEmpty()) {
                coinLedger.chargeEntries(table.id(), nextRound, table.baseScore(), humans);
                charged = true;
            }

            int round = table.nextRound();
            String serverSeed = CommitReveal.newServerSeed();

            List<DealPolicy> activePolicies = rules.values().required("policyEnabled").asBoolean()
                    ? policyProvider.activePolicies()
                    : List.of();
            DealPolicyResolver resolver = new DealPolicyResolver(activePolicies, killSwitch);
            UserPolicyStatsStore statsStore = userPolicyStatsStore.get();
            List<SeatPolicyCandidate> candidates = new ArrayList<>();
            for (Seat seat : table.seats()) {
                if (seat.userId() == null || seat.userId() <= 0) {
                    continue;
                }
                PolicyContext context = contextOf(seat, statsStore, activePolicies);
                resolver.resolve(seat.userId(), context, table.gameMode())
                        .ifPresent(policy -> candidates.add(new SeatPolicyCandidate(seat.no(), policy)));
            }
            SeatPolicyCandidate winner = candidates.stream()
                    .min(Comparator.comparingInt((SeatPolicyCandidate c) -> c.policy().priority())
                            .thenComparingInt(c -> Math.floorMod(round + c.seatNo(), 3)))
                    .orElse(null);
            DealPolicy matched = winner == null ? null : winner.policy();
            int targetSeat = winner == null ? -1 : winner.seatNo();

            DealResult deal = dealPipeline.deal(new DealRequest(
                    table.id(), round, serverSeed, matched, targetSeat, table.gameMode()));
            int firstBidSeat = (round - 1) % 3;
            HandState state = HandState.standard(deal.hands(), deal.bottom(), firstBidSeat, table.baseScore());

            long[] userIds = new long[3];
            for (Seat seat : table.seats()) {
                userIds[seat.no()] = seat.userId() == null ? 0L : seat.userId();
            }
            long handId = repository.saveHand(table.id(), round, table.baseScore(), deal,
                    matched == null ? null : matched.id(), targetSeat, userIds);
            roundRules.bind(GameCodes.DDZZ, handId, rules);
            state.limitPayout(rules.maxPayout());
            HandRuntime runtime = new HandRuntime(handId, state, deal, deadlineFor(table, state));
            table.setHand(runtime);
            table.setStatus(TableStatus.PLAYING);

            for (Seat seat : table.seats()) {
                seat.setReady(seat.robot());
                seat.increaseGames();
                long seatPolicyId = seat.no() == targetSeat && matched != null ? matched.id() : -1L;
                seat.recordPolicy(seatPolicyId);
                if (statsStore != null && seat.userId() != null && seat.userId() > 0) {
                    statsStore.recordGame(seat.userId(), seatPolicyId);
                }
            }

            for (Seat seat : table.seats()) {
                settlement.sendHandIfPresent(table, seat.no());
            }
            log.info("开局 table={} round={} mode={} handId={} policy={} swaps={} humans={}",
                    table.id(), round, table.gameMode(), handId,
                    matched == null ? "none" : matched.id(), deal.swaps().size(), table.humanCount());
        } catch (RuntimeException e) {
            if (charged) {
                try {
                    coinLedger.refundEntries(table.id(), nextRound, table.baseScore(), humans);
                } catch (RuntimeException refundError) {
                    log.warn("开局失败退回底注失败 table={}: {}", table.id(), refundError.getMessage());
                }
            }
            if (table.roundNo() == nextRound) {
                table.setRoundNo(nextRound - 1);
            }
            table.setHand(null);
            table.setStatus(TableStatus.WAITING);
            for (Seat seat : table.seats()) {
                if (seat.userId() != null && seat.userId() > 0) {
                    seat.setReady(false);
                }
            }
            settlement.broadcast(table);
            throw e;
        }
    }

    private int botBid(Table table, HandState state) {
        int seatNo = state.currentSeat();
        Seat seat = table.seat(seatNo);
        BotStyle style = effectiveBotStyle(seat);
        BotStrategy bot = new RuleBotStrategy(effectiveBotLevel(table, seat), System.nanoTime(), style);
        return bot.chooseBid(state.handOf(seatNo), state.highestBid(), state.bidsMade(),
                table.gameMode(), style);
    }

    private void autoPlay(Table table, HandRuntime hand, int seatNo) {
        HandState state = hand.state();
        Seat seat = table.seat(seatNo);
        BotStyle style = effectiveBotStyle(seat);
        BotStrategy bot = new RuleBotStrategy(effectiveBotLevel(table, seat), System.nanoTime(), style);
        int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
        Play choice = bot.choose(new BotContext(seatNo, state.handOf(seatNo), state.lastPlay(),
                state.lastPlaySeat(), state.landlordSeat(), sizes, state.playedRankCounts(),
                table.gameMode(), style));
        if (choice.isPass()) {
            state.pass(seatNo);
            hand.record(TableSnapshot.ActionRecord.pass(seatNo));
            persistPlay(hand, seatNo, Play.pass(), sourceFor(seat));
        } else {
            state.play(seatNo, choice.cards());
            hand.record(TableSnapshot.ActionRecord.play(seatNo,
                    choice.cards().stream().map(Card::code).toList()));
            persistPlay(hand, seatNo, choice, sourceFor(seat));
            settlement.sendHandIfPresent(table, seatNo);
            maybeSendDisguisedBotChat(table, seat, choice);
        }
        afterAction(table, hand);
    }

    private static BotLevel effectiveBotLevel(Table table, Seat seat) {
        if (seat.userId() != null && seat.userId() > 0) {
            return BotLevel.HARD;
        }
        return table.botLevel();
    }

    private static BotStyle effectiveBotStyle(Seat seat) {
        if (seat.userId() != null && seat.userId() > 0) {
            return BotStyle.NORMAL;
        }
        return seat.botStyle();
    }

    private void maybeSendDisguisedBotChat(Table table, Seat seat, Play choice) {
        if (!seat.disguised()) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (choice.bomb() && rng.nextInt(100) < 22) {
            String msg = rng.nextBoolean() ? "💣" : "👏";
            broadcaster.broadcast(table.id(), TableService.TableEvent.chat(seat.no(), msg));
        } else if (rng.nextInt(100) < 4) {
            String[] casual = {"👍", "👏", "你的牌打得也太好了", "和你合作真是太愉快了"};
            broadcaster.broadcast(table.id(), TableService.TableEvent.chat(seat.no(), casual[rng.nextInt(casual.length)]));
        }
    }

    private void afterBid(Table table, HandRuntime hand) {
        HandState state = hand.state();
        if (state.status() == HandStatus.REDEAL) {
            settlement.refundEntry(table);
            table.setStatus(TableStatus.WAITING);
            table.setHand(null);
            table.seats().forEach(seat -> seat.setReady(seat.robot()));
            return;
        }
        if (state.status() == HandStatus.PLAYING) {
            for (Seat seat : table.seats()) {
                settlement.sendHandIfPresent(table, seat.no());
            }
        }
        // 尚未确定地主时也已换座，下一家必须获得自己的叫分时间。
        hand.resetDeadline(deadlineFor(table, state));
    }

    private void afterAction(Table table, HandRuntime hand) {
        if (hand.state().status() == HandStatus.SETTLE) {
            settlement.settle(table, hand);
        } else {
            hand.resetDeadline(deadlineFor(table, hand.state()));
        }
    }

    long deadlineFor(Table table, HandState state) {
        Seat current = table.seat(state.currentSeat());
        long now = clock.getAsLong();
        if (!current.robot()) {
            return now + TableSettlementAndRecovery.TURN_TIMEOUT_MS;
        }
        if (current.disguised()) {
            return now + ThreadLocalRandom.current().nextLong(950L, 2500L);
        }
        return now + ROBOT_TURN_DELAY_MS;
    }

    private HandRuntime requireHand(Table table) {
        HandRuntime hand = table.hand();
        if (hand == null || table.status() != TableStatus.PLAYING) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前没有进行中的对局");
        }
        return hand;
    }

    private void persistBid(HandRuntime hand, int seatNo, int score, String source) {
        try {
            repository.saveBid(hand.handId(), hand.nextPlaySeq(), seatNo, score, source);
        } catch (RuntimeException e) {
            log.warn("叫分记录落库失败 handId={}: {}", hand.handId(), e.getMessage());
        }
    }

    private void persistPlay(HandRuntime hand, int seatNo, Play play, String source) {
        try {
            repository.savePlay(hand.handId(), hand.nextPlaySeq(), seatNo, play, source);
        } catch (RuntimeException e) {
            log.warn("出牌记录落库失败 handId={}: {}", hand.handId(), e.getMessage());
        }
    }

    private String sourceFor(Seat seat) {
        return seat.robot() ? SOURCE_BOT : SOURCE_TIMEOUT;
    }

    private PolicyContext contextOf(Seat seat, UserPolicyStatsStore statsStore,
                                    List<DealPolicy> activePolicies) {
        if (statsStore != null && seat.userId() != null && seat.userId() > 0) {
            return statsStore.contextOf(seat.userId(), activePolicies);
        }
        Map<Long, Integer> recent = new HashMap<>();
        Map<Long, Integer> today = new HashMap<>();
        for (DealPolicy policy : activePolicies) {
            recent.put(policy.id(), seat.recentHits(policy.id(), policy.cooldownWindow()));
            today.put(policy.id(), seat.todayHits(policy.id()));
        }
        return new PolicyContext(seat.totalGames(), recent, today);
    }

    private record SeatPolicyCandidate(int seatNo, DealPolicy policy) {
    }
}
