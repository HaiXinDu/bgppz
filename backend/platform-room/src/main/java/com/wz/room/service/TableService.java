package com.wz.room.service;

import com.wz.score.game.rules.RoundRules;
import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.BotStrategy;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.play.PlayGenerator;
import com.wz.ai.split.HandSplitter;
import com.wz.ai.split.SplitResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.exception.BizException;
import com.wz.deal.CommitReveal;
import com.wz.deal.DealPipeline;
import com.wz.deal.DealRequest;
import com.wz.deal.DealResult;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.DealPolicyResolver;
import com.wz.deal.policy.KillSwitch;
import com.wz.deal.policy.PolicyContext;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.HandStatus;
import com.wz.ddzz.hand.Settlement;
import com.wz.ddzz.play.Play;
import com.wz.ddzz.play.PlayParser;
import com.wz.room.config.RoomSettings;
import com.wz.room.model.HandRuntime;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;
import com.wz.room.model.TableStatus;
import com.wz.room.model.TableView;
import com.wz.room.repo.GameRepository;
import com.wz.room.snapshot.TableSnapshot;
import com.wz.room.snapshot.TableSnapshotStore;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 牌桌编排：匹配、入座、准备、发牌、叫地主、出牌、超时托管、结算、断线重连。
 * 规则判定全部交给 HandState，本类只做流程与广播。
 */
@Service
public class TableService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    private static final Logger log = LoggerFactory.getLogger(TableService.class);
    private static final int SEAT_COUNT = 3;
    private static final long TURN_TIMEOUT_MS = 20_000;
    private static final long ROBOT_TURN_DELAY_MS = 800;
    private static final int TIMEOUTS_BEFORE_TAKEOVER = 2;
    private static final long IDLE_TABLE_TIMEOUT_MS = 30 * 60_000L;

    private static final String SOURCE_HUMAN = "HUMAN";
    private static final String SOURCE_BOT = "BOT";
    private static final String SOURCE_TIMEOUT = "TIMEOUT";
    private static final int HINT_LIMIT = 8;
    /** 快捷语白名单：只允许预设短语与表情，不开放自由输入。 */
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

    private final TableRegistry registry;
    private final DealPipeline dealPipeline;
    private final DealPolicyProvider policyProvider;
    private final KillSwitch killSwitch;
    private final GameRepository repository;
    private final TableBroadcaster broadcaster;
    private final CoinLedger coinLedger;
    private final TableSnapshotStore snapshotStore;
    private final com.wz.room.cluster.TableLock tableLock;
    private final RoomSettings roomSettings;

    public TableService(TableRegistry registry, DealPipeline dealPipeline,
                        DealPolicyProvider policyProvider, KillSwitch killSwitch,
                        GameRepository repository, TableBroadcaster broadcaster,
                        CoinLedger coinLedger, TableSnapshotStore snapshotStore,
                        com.wz.room.cluster.TableLock tableLock, RoomSettings roomSettings) {
        this.registry = registry;
        this.dealPipeline = dealPipeline;
        this.policyProvider = policyProvider;
        this.killSwitch = killSwitch;
        this.repository = repository;
        this.broadcaster = broadcaster;
        this.coinLedger = coinLedger;
        this.snapshotStore = snapshotStore;
        this.tableLock = tableLock;
        this.roomSettings = roomSettings;
    }

    /**
     * 取牌桌：本地没有就从快照懒加载，使任意实例都能服务任意牌桌。
     * 调用方需持有该桌的分布式锁，避免并发加载与修改。
     */
    private Table requireTable(long tableId) {
        Optional<Table> local = registry.find(tableId);
        if (local.isPresent()) {
            return local.get();
        }
        Optional<TableSnapshot> snapshot = snapshotStore.find(tableId);
        if (snapshot.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "牌桌不存在: " + tableId);
        }
        restore(snapshot.get());
        return registry.require(tableId);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private GameCatalogRepository catalog;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private BotPersonaProvider botPersonaProvider;

    public void setBotPersonaProvider(BotPersonaProvider botPersonaProvider) {
        this.botPersonaProvider = botPersonaProvider;
    }

    private GameConfig checkCatalog(int baseScore) {
        GameConfig cfg = catalog == null
                ? new GameConfig(GameCodes.DDZZ, "斗地主", "CARD", "/", "", true, false, 1, 100, 100000, 0, null)
                : catalog.findByCode(GameCodes.DDZZ).orElseThrow(() ->
                        new BizException(ErrorCode.GAME_DISABLED, "斗地主尚未开放"));
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "斗地主暂未开放或正在维护");
        }
        if (baseScore < cfg.minBet() || baseScore > cfg.maxBet()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "底分范围为 " + cfg.minBet() + "–" + cfg.maxBet());
        }
        return cfg;
    }

    public Table createTable(int baseScore) {
        checkCatalog(baseScore);
        return registry.create(baseScore);
    }

    /**
     * 快速匹配：优先找有真人空位、底分相同的等待桌；没有就新建一张可匹配桌。
     */
    public synchronized JoinResult quickJoin(long userId, String nickname, int baseScore, String sessionId) {
        Table table = matchableTable(baseScore);
        return joinInternal(table, userId, nickname, sessionId);
    }

    public synchronized long matchTableId(int baseScore) {
        return matchableTable(baseScore).id();
    }

    public synchronized long tableIdByCode(String roomCode) {
        return registry.findByRoomCode(roomCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "房号不存在: " + roomCode))
                .id();
    }

    public synchronized JoinResult joinByCode(String roomCode, long userId, String nickname, String sessionId) {
        Table table = registry.findByRoomCode(roomCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "房号不存在: " + roomCode));
        return joinInternal(table, userId, nickname, sessionId);
    }

    /**
     * 人机练习：不进入匹配池，真人入座后补两个机器人，等真人准备后开局。
     */
    public synchronized JoinResult startPractice(long userId, String nickname, int baseScore, BotLevel level) {
        checkCatalog(baseScore);
        Table table = registry.create(baseScore, false, level, true);
        JoinResult joined = joinInternal(table, userId, nickname, null);
        synchronized (table) {
            addBotInternal(table, "机器人·东");
            addBotInternal(table, "机器人·西");
            broadcast(table);
            return new JoinResult(joined.seat(), TableView.of(table, now()));
        }
    }

    /**
     * 好友房：建一张不参与匹配的牌桌并立即入座，其余两个座位留给房号邀请的玩家。
     */
    public synchronized JoinResult createFriendRoom(long userId, String nickname, int baseScore) {
        checkCatalog(baseScore);
        Table table = registry.create(baseScore, false, BotLevel.NORMAL, false);
        return joinInternal(table, userId, nickname, null);
    }

    private Table matchableTable(int baseScore) {
        checkCatalog(baseScore);
        return registry.all().stream()
                .filter(Table::matchable)
                .filter(table -> table.status() == TableStatus.WAITING)
                .filter(table -> table.baseScore() == baseScore)
                .filter(table -> table.humanCount() < SEAT_COUNT)
                .filter(Table::hasOnlineHuman)
                .filter(table -> table.firstFreeSeat().isPresent() || table.firstBotSeat().isPresent())
                .max(Comparator.comparingInt(Table::occupiedCount))
                .orElseGet(() -> registry.create(baseScore, true, BotLevel.NORMAL));
    }

    public TableView view(long tableId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            return TableView.of(table, now());
        }
    }

    public synchronized JoinResult join(long tableId, long userId, String nickname, String sessionId) {
        Table table = requireTable(tableId);
        return joinInternal(table, userId, nickname, sessionId);
    }

    private JoinResult joinInternal(Table table, long userId, String nickname, String sessionId) {
        synchronized (table) {
            for (Seat seat : table.seats()) {
                if (seat.occupied() && seat.userId() != null && seat.userId().longValue() == userId) {
                    return new JoinResult(seat.no(), reconnectInternal(table, seat.no(), sessionId));
                }
            }
            if (table.status() == TableStatus.PLAYING) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "对局已开始，无法加入");
            }
            checkCatalog(table.baseScore());
            if (!table.practice()) {
                coinLedger.ensureBalance(userId, table.baseScore());
            }

            Seat target = table.firstFreeSeat().orElse(null);
            if (target == null && table.status() != TableStatus.PLAYING) {
                Seat bot = table.firstBotSeat().orElse(null);
                if (bot != null) {
                    bot.vacate();
                    target = bot;
                }
            }
            if (target == null) {
                throw new BizException(ErrorCode.TABLE_FULL);
            }

            target.occupy(userId, nickname == null ? "玩家" + userId : nickname, sessionId);
            if (table.status() == TableStatus.WAITING && table.humanCount() == 1) {
                table.setWaitingSince(now());
            }
            sendHandIfPresent(table, target.no());
            broadcast(table);
            return new JoinResult(target.no(), TableView.of(table, now()));
        }
    }

    public record JoinResult(int seat, TableView view) {
    }

    public synchronized void addBot(long tableId, String nickname) {
        Table table = requireTable(tableId);
        synchronized (table) {
            if (!addBotInternal(table, nickname)) {
                throw new BizException(ErrorCode.TABLE_FULL, "没有空座位可以补机器人");
            }
            broadcast(table);
        }
    }

    private boolean addBotInternal(Table table, String nickname) {
        return addBotInternal(table, nickname, false);
    }

    private boolean addBotInternal(Table table, String nickname, boolean disguised) {
        if (table.status() != TableStatus.WAITING) {
            return false;
        }
        Seat free = table.firstFreeSeat().orElse(null);
        if (free == null) {
            return false;
        }
        free.occupy(-(free.no() + 1L), nickname == null ? "机器人" + (free.no() + 1) : nickname, null);
        free.setRobot(true);
        free.setDisguised(disguised);
        free.setReady(true);
        free.setOnline(true);
        if (table.allReady()) {
            startHand(table);
        }
        return true;
    }

    public synchronized TableView reconnect(long tableId, int seatNo, long userId, String sessionId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            requireSeat(table, seatNo, userId);
            return reconnectInternal(table, seatNo, sessionId);
        }
    }

    private TableView reconnectInternal(Table table, int seatNo, String sessionId) {
        Seat seat = table.seat(seatNo);
        if (!seat.occupied()) {
            throw new BizException(ErrorCode.NOT_FOUND, "座位为空");
        }
        seat.setSessionId(sessionId);
        seat.setOnline(true);
        seat.setRobot(false);
        seat.setLeft(false);
        seat.resetTimeout();
        sendHandIfPresent(table, seatNo);
        broadcast(table);
        return TableView.of(table, now());
    }

    public synchronized void disconnect(String sessionId) {
        for (Table table : registry.all()) {
            synchronized (table) {
                for (Seat seat : table.seats()) {
                    if (sessionId != null && sessionId.equals(seat.sessionId())) {
                        seat.setOnline(false);
                        broadcast(table);
                        return;
                    }
                }
            }
        }
    }

    public synchronized void ready(long tableId, int seatNo, long userId, boolean ready) {
        Table table = requireTable(tableId);
        synchronized (table) {
            if (table.status() == TableStatus.PLAYING) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "对局进行中不能准备");
            }
            Seat seat = requireSeat(table, seatNo, userId);
            if (ready) checkCatalog(table.baseScore());
            if (ready && !table.practice()) {
                coinLedger.ensureBalance(userId, table.baseScore());
            }
            seat.setReady(ready);
            if (table.allReady()) {
                startHand(table);
            }
            broadcast(table);
        }
    }

    public synchronized void bid(long tableId, int seatNo, long userId, int score) {
        Table table = requireTable(tableId);
        synchronized (table) {
            HandRuntime hand = requireHand(table);
            Seat seat = requireSeat(table, seatNo, userId);
            seat.resetTimeout();
            hand.state().bid(seatNo, score);
            hand.record(TableSnapshot.ActionRecord.bid(seatNo, score));
            persistBid(hand, seatNo, score, SOURCE_HUMAN);
            afterBid(table, hand);
            broadcast(table);
        }
    }

    public synchronized void play(long tableId, int seatNo, long userId, List<String> cardCodes) {
        Table table = requireTable(tableId);
        synchronized (table) {
            HandRuntime hand = requireHand(table);
            Seat seat = requireSeat(table, seatNo, userId);
            List<Card> cards = cardCodes.stream().map(Card::parse).toList();
            seat.resetTimeout();
            hand.state().play(seatNo, cards);
            hand.record(TableSnapshot.ActionRecord.play(seatNo, cardCodes));
            Play play = PlayParser.parse(cards);
            persistPlay(hand, seatNo, play, SOURCE_HUMAN);
            afterAction(table, hand);
            sendHandIfPresent(table, seatNo);
            broadcast(table);
        }
    }

    public synchronized void pass(long tableId, int seatNo, long userId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            HandRuntime hand = requireHand(table);
            Seat seat = requireSeat(table, seatNo, userId);
            seat.resetTimeout();
            hand.state().pass(seatNo);
            hand.record(TableSnapshot.ActionRecord.pass(seatNo));
            persistPlay(hand, seatNo, Play.pass(), SOURCE_HUMAN);
            afterAction(table, hand);
            broadcast(table);
        }
    }

    /**
     * 提示：先手按拆牌结果推荐，跟牌时给出所有能压过上家的候选，最多 8 手供客户端轮换。
     * 不修改牌局状态，只做只读计算。
     */
    public synchronized List<List<String>> hint(long tableId, int seatNo, long userId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            HandRuntime hand = requireHand(table);
            requireSeat(table, seatNo, userId);
            HandState state = hand.state();
            if (state.currentSeat() != seatNo) {
                throw new BizException(ErrorCode.NOT_YOUR_TURN, "还没轮到你出牌");
            }
            List<Play> candidates = new ArrayList<>();
            if (state.lastPlay() == null) {
                SplitResult split = HandSplitter.split(state.handOf(seatNo));
                candidates.addAll(split.plays());
                candidates.sort(Comparator
                        .comparingInt((Play play) -> play.bomb() ? 1 : 0)
                        .thenComparingInt(play -> -play.length())
                        .thenComparingInt(Play::mainRank));
            } else {
                candidates.addAll(PlayGenerator.beating(state.handOf(seatNo), state.lastPlay()));
            }
            return candidates.stream().limit(HINT_LIMIT)
                    .map(play -> play.cards().stream().map(Card::code).toList())
                    .toList();
        }
    }

    /**
     * 开启托管：与连续超时接管一致，把座位交给机器人策略，当前回合立即重新计时。
     */
    public synchronized void trustee(long tableId, int seatNo, long userId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            requireSeat(table, seatNo, userId);
            if (table.status() != TableStatus.PLAYING) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "当前没有进行中的对局");
            }
            Seat seat = table.seat(seatNo);
            if (seat.robot()) {
                throw new BizException(ErrorCode.ILLEGAL_STATE, "已经在托管中");
            }
            seat.setRobot(true);
            HandRuntime hand = table.hand();
            if (hand != null && hand.state().currentSeat() == seatNo) {
                hand.resetDeadline(now() + ROBOT_TURN_DELAY_MS);
            }
            broadcast(table);
            broadcaster.broadcast(table.id(), TableEvent.system(seat.nickname() + " 开启了托管"));
        }
    }

    /**
     * 快捷语：只允许白名单短语，避免自由输入带来的内容风险。
     */
    public synchronized void chat(long tableId, int seatNo, long userId, String text) {
        if (text == null || !QUICK_CHATS.contains(text)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "快捷语不可用");
        }
        Table table = requireTable(tableId);
        synchronized (table) {
            requireSeat(table, seatNo, userId);
            broadcaster.broadcast(table.id(), TableEvent.chat(seatNo, text));
        }
    }

    /**
     * 离开：对局中保留座位与手牌，转为机器人托管，结算后清空座位；
     * 等待/结算阶段直接释放座位，桌上没有真人时回收牌桌。
     */
    public synchronized void leave(long tableId, int seatNo, long userId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            Seat seat = requireSeat(table, seatNo, userId);
            if (table.status() == TableStatus.PLAYING) {
                seat.setOnline(false);
                seat.setRobot(true);
                seat.setLeft(true);
                seat.setSessionId(null);
                HandRuntime hand = table.hand();
                if (hand != null && hand.state().currentSeat() == seatNo) {
                    hand.resetDeadline(now());
                }
                broadcast(table);
                broadcaster.broadcast(table.id(),
                        TableEvent.system(seat.nickname() + " 已离开，本局由机器人托管"));
                return;
            }

            seat.vacate();
            if (table.humanCount() == 0) {
                dropTable(table);
                return;
            }
            broadcast(table);
        }
    }

    /**
     * 结束托管：连续超时被接管的真人可随时收回操作权；
     * 若当前正好轮到自己，按真人时限重新计时，避免刚取消就被判超时。
     */
    public synchronized void cancelTrustee(long tableId, int seatNo, long userId) {
        Table table = requireTable(tableId);
        synchronized (table) {
            Seat seat = requireSeat(table, seatNo, userId);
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
                    && hand.state().currentSeat() == seatNo) {
                hand.resetDeadline(deadlineFor(table, hand.state()));
            }
            broadcast(table);
            broadcaster.broadcast(table.id(), TableEvent.system(seat.nickname() + " 已结束托管"));
        }
    }

    /**
     * 超时驱动：由定时任务每秒调用。连续超时两次自动托管；
     * 匹配桌等待超时后自动补机器人。
     */
    public void tick(long now) {
        for (Table table : registry.all()) {
            boolean timeoutDue = table.status() == TableStatus.PLAYING
                    && table.hand() != null && now >= table.hand().turnDeadline();
            boolean fillDue = botFillDue(table, now);
            boolean cleanupDue = cleanupDue(table, now);
            if (!timeoutDue && !fillDue && !cleanupDue) {
                continue;
            }
            try {
                tableLock.withLock(table.id(), () -> {
                    synchronized (table) {
                        if (table.status() == TableStatus.PLAYING
                                && table.hand() != null && now >= table.hand().turnDeadline()) {
                            handleTimeout(table, table.hand());
                        } else if (table.status() == TableStatus.WAITING && botFillDue(table, now)) {
                            fillWithBots(table);
                        } else if (cleanupDue(table, now)) {
                            dropTable(table);
                        }
                    }
                    return null;
                });
            } catch (RuntimeException e) {
                log.debug("tick 跳过 table={}: {}", table.id(), e.getMessage());
            }
        }
    }

    private boolean botFillDue(Table table, long now) {
        if (!roomSettings.isBotFillEnabled() || roomSettings.getBotFillSeconds() <= 0) {
            return false;
        }
        return table.matchable()
                && table.status() == TableStatus.WAITING
                && table.hasOnlineHuman()
                && table.occupiedCount() < SEAT_COUNT
                && now - table.waitingSince() >= roomSettings.getBotFillSeconds() * 1000L;
    }

    private boolean cleanupDue(Table table, long now) {
        if (table.status() == TableStatus.SETTLE) {
            return table.humanCount() == 0;
        }
        if (table.status() == TableStatus.WAITING) {
            return !table.hasOnlineHuman() && now - table.waitingSince() >= IDLE_TABLE_TIMEOUT_MS;
        }
        return false;
    }

    private void fillWithBots(Table table) {
        boolean disguise = !table.practice()
                && botPersonaProvider != null
                && botPersonaProvider.isTableDisguiseEnabled(GameCodes.DDZZ);
        int added = 0;
        List<String> joinedNames = new ArrayList<>();
        while (table.occupiedCount() < SEAT_COUNT) {
            String nickname;
            boolean seatDisguised = false;
            if (disguise) {
                List<String> used = table.seats().stream()
                        .filter(Seat::occupied)
                        .map(Seat::nickname)
                        .filter(n -> n != null && !n.isBlank())
                        .toList();
                var persona = botPersonaProvider.pickForTable(GameCodes.DDZZ, used);
                if (persona.isPresent()) {
                    nickname = persona.get().nickname();
                    seatDisguised = true;
                } else {
                    nickname = "机器人" + (table.occupiedCount() + 1);
                }
            } else {
                nickname = "机器人" + (table.occupiedCount() + 1);
            }
            if (!addBotInternal(table, nickname, seatDisguised)) {
                break;
            }
            added++;
            if (seatDisguised) {
                joinedNames.add(nickname);
            }
        }
        if (added > 0) {
            broadcast(table);
            if (!joinedNames.isEmpty() && joinedNames.size() == added) {
                for (String name : joinedNames) {
                    broadcaster.broadcast(table.id(), TableEvent.system(name + " 加入了牌桌"));
                }
            } else {
                broadcaster.broadcast(table.id(), TableEvent.system("已补充 " + added + " 个机器人"));
            }
        }
    }

    private void handleTimeout(Table table, HandRuntime hand) {
        HandState state = hand.state();
        if (state.status() != HandStatus.BIDDING && state.status() != HandStatus.PLAYING) {
            return;
        }
        int seatNo = state.currentSeat();
        Seat seat = table.seat(seatNo);
        seat.increaseTimeout();
        if (seat.timeoutCount() >= TIMEOUTS_BEFORE_TAKEOVER) {
            seat.setRobot(true);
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
        broadcast(table);
    }

    /**
     * 机器人叫分：按当前难度和手牌牌力决策，并保证末家兜底不会三家全 pass。
     */
    private int botBid(Table table, HandState state) {
        int seat = state.currentSeat();
        BotStrategy bot = new RuleBotStrategy(table.botLevel(), System.nanoTime());
        return bot.chooseBid(state.handOf(seat), state.highestBid(), state.bidsMade());
    }

    private void autoPlay(Table table, HandRuntime hand, int seatNo) {
        HandState state = hand.state();
        Seat seat = table.seat(seatNo);
        BotStrategy bot = new RuleBotStrategy(table.botLevel(), System.nanoTime());
        int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
        Play choice = bot.choose(new BotContext(seatNo, state.handOf(seatNo), state.lastPlay(),
                state.lastPlaySeat(), state.landlordSeat(), sizes, playedRankCounts(hand)));
        if (choice.isPass()) {
            state.pass(seatNo);
            hand.record(TableSnapshot.ActionRecord.pass(seatNo));
            persistPlay(hand, seatNo, Play.pass(), sourceFor(seat));
        } else {
            state.play(seatNo, choice.cards());
            hand.record(TableSnapshot.ActionRecord.play(seatNo,
                    choice.cards().stream().map(Card::code).toList()));
            persistPlay(hand, seatNo, choice, sourceFor(seat));
            sendHandIfPresent(table, seatNo);
            maybeSendDisguisedBotChat(table, seat, choice);
        }
        afterAction(table, hand);
    }

    private void maybeSendDisguisedBotChat(Table table, Seat seat, Play choice) {
        if (!seat.disguised()) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (choice.bomb() && rng.nextInt(100) < 22) {
            String msg = rng.nextBoolean() ? "💣" : "👏";
            broadcaster.broadcast(table.id(), TableEvent.chat(seat.no(), msg));
        } else if (rng.nextInt(100) < 4) {
            String[] casual = {"👍", "👏", "你的牌打得也太好了", "和你合作真是太愉快了"};
            broadcaster.broadcast(table.id(), TableEvent.chat(seat.no(), casual[rng.nextInt(casual.length)]));
        }
    }

    /**
     * 统计本局已经打出的各点数张数，供困难机器人记牌。
     */
    private int[] playedRankCounts(HandRuntime hand) {
        int[] counts = new int[Card.RANK_BIG_JOKER + 1];
        for (TableSnapshot.ActionRecord action : hand.actions()) {
            if (!"PLAY".equals(action.type())) {
                continue;
            }
            for (String code : action.cards()) {
                counts[Card.parse(code).rank()]++;
            }
        }
        return counts;
    }

    private void afterBid(Table table, HandRuntime hand) {
        HandState state = hand.state();
        if (state.status() == HandStatus.REDEAL) {
            refundEntry(table);
            table.setStatus(TableStatus.WAITING);
            table.setHand(null);
            table.seats().forEach(seat -> seat.setReady(seat.robot()));
            return;
        }
        if (state.status() == HandStatus.PLAYING) {
            for (Seat seat : table.seats()) {
                sendHandIfPresent(table, seat.no());
            }
            hand.resetDeadline(deadlineFor(table, state));
        }
    }

    private void afterAction(Table table, HandRuntime hand) {
        if (hand.state().status() == HandStatus.SETTLE) {
            settle(table, hand);
        } else {
            hand.resetDeadline(deadlineFor(table, hand.state()));
        }
    }

    private long deadlineFor(Table table, HandState state) {
        Seat current = table.seat(state.currentSeat());
        if (!current.robot()) {
            return now() + TURN_TIMEOUT_MS;
        }
        if (current.disguised()) {
            return now() + ThreadLocalRandom.current().nextLong(950L, 2500L);
        }
        return now() + ROBOT_TURN_DELAY_MS;
    }

    private void startHand(Table table) {
        int nextRound = table.roundNo() + 1;
        List<Long> humans = humanUserIds(table);
        boolean charged = false;
        try {
            var config = checkCatalog(table.baseScore());
            var rules = roundRules.current(GameCodes.DDZZ, config.maxPayout());
            if (realMoneyTable(table) && !humans.isEmpty()) {
                coinLedger.chargeEntries(table.id(), nextRound, table.baseScore(), humans);
                charged = true;
            }

            int round = table.nextRound();
            String serverSeed = CommitReveal.newServerSeed();

            DealPolicyResolver resolver = new DealPolicyResolver(
                    rules.values().required("policyEnabled").asBoolean() ? policyProvider.activePolicies() : List.of(),
                    killSwitch);
            DealPolicy matched = null;
            int targetSeat = -1;
            for (Seat seat : table.seats()) {
                if (seat.userId() == null || seat.userId() < 0) {
                    continue;
                }
                Optional<DealPolicy> policy = resolver.resolve(seat.userId(), contextOf(seat));
                if (policy.isPresent()) {
                    matched = policy.get();
                    targetSeat = seat.no();
                    break;
                }
            }

            DealResult deal = dealPipeline.deal(new DealRequest(table.id(), round, serverSeed, matched, targetSeat));
            int firstBidSeat = (round - 1) % 3;
            HandState state = HandState.standard(deal.hands(), deal.bottom(), firstBidSeat, table.baseScore());

            long[] userIds = new long[3];
            for (Seat seat : table.seats()) {
                userIds[seat.no()] = seat.userId() == null ? 0L : seat.userId();
            }
            long handId = repository.saveHand(table.id(), round, table.baseScore(), deal,
                    matched == null ? null : matched.id(), userIds);
            roundRules.bind(GameCodes.DDZZ, handId, rules);
            state.limitPayout(rules.maxPayout());
            HandRuntime runtime = new HandRuntime(handId, state, deal, deadlineFor(table, state));
            table.setHand(runtime);
            table.setStatus(TableStatus.PLAYING);

            for (Seat seat : table.seats()) {
                seat.setReady(seat.robot());
                seat.increaseGames();
                seat.recordPolicy(seat.no() == targetSeat && matched != null ? matched.id() : -1L);
            }

            for (Seat seat : table.seats()) {
                sendHandIfPresent(table, seat.no());
            }
            log.info("开局 table={} round={} handId={} policy={} swaps={} humans={}",
                    table.id(), round, handId,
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
            broadcast(table);
            throw e;
        }
    }

    private List<Long> humanUserIds(Table table) {
        return table.seats().stream()
                .map(Seat::userId)
                .filter(id -> id != null && id > 0)
                .toList();
    }

    /**
     * 只有全真人、非练习桌才走真实蛙币收支。机器人没有钱包，若让真人在人机局按包含
     * 机器人虚拟输分的金额入账，等于平台凭空增发；因此人机局仅记虚拟积分和战绩。
     */
    private boolean realMoneyTable(Table table) {
        return !table.practice() && table.occupiedCount() == table.humanCount();
    }

    private void refundEntry(Table table) {
        if (!realMoneyTable(table)) {
            return;
        }
        List<Long> humans = humanUserIds(table);
        if (!humans.isEmpty()) {
            coinLedger.refundEntries(table.id(), table.roundNo(), table.baseScore(), humans);
        }
    }

    private void settle(Table table, HandRuntime hand) {
        Settlement settlement = hand.state().settlement();
        int[] deltas = new int[3];
        for (Seat seat : table.seats()) {
            int delta = settlement.deltaOf(seat.no());
            deltas[seat.no()] = delta;
            seat.addScore(delta);
            if (seat.userId() != null && seat.userId() > 0) {
                seat.setRobot(false);
                if (realMoneyTable(table)) {
                    coinLedger.settle(seat.userId(), hand.handId(), delta);
                }
            } else {
                seat.setRobot(true);
                seat.setReady(true);
            }
        }
        repository.settleHand(hand.handId(), settlement.landlordSeat(),
                hand.state().winnerSeat(), settlement.multiplier(), deltas);
        table.setStatus(TableStatus.SETTLE);
        table.seats().stream().filter(Seat::left).forEach(Seat::vacate);
        log.info("结算 table={} handId={} landlord={} win={} multiplier={}",
                table.id(), hand.handId(), settlement.landlordSeat(),
                settlement.landlordWin(), settlement.multiplier());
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

    private PolicyContext contextOf(Seat seat) {
        Map<Long, Integer> recent = new HashMap<>();
        Map<Long, Integer> today = new HashMap<>();
        for (DealPolicy policy : policyProvider.activePolicies()) {
            recent.put(policy.id(), seat.recentHits(policy.id(), policy.cooldownWindow()));
            today.put(policy.id(), seat.todayHits(policy.id()));
        }
        return new PolicyContext(seat.totalGames(), recent, today);
    }

    private void sendHandIfPresent(Table table, int seatNo) {
        if (table.hand() == null || table.status() != TableStatus.PLAYING) {
            return;
        }
        Seat seat = table.seat(seatNo);
        if (seat.userId() == null || seat.userId() <= 0) {
            return;
        }
        List<String> cards = table.hand().state().handOf(seatNo).stream().map(Card::code).toList();
        broadcaster.sendToUser(table.id(), seat.userId(),
                new TableEvent("HAND", Map.of("seat", seatNo, "cards", cards)));
    }

    private Seat requireSeat(Table table, int seatNo, long userId) {
        if (seatNo < 0 || seatNo >= table.seats().size()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "座位号不合法");
        }
        Seat seat = table.seat(seatNo);
        if (!seat.occupied() || seat.userId() == null || seat.userId().longValue() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "不能操作其他玩家的座位");
        }
        return seat;
    }

    private HandRuntime requireHand(Table table) {
        HandRuntime hand = table.hand();
        if (hand == null || table.status() != TableStatus.PLAYING) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "当前没有进行中的对局");
        }
        return hand;
    }

    private void dropTable(Table table) {
        registry.remove(table.id());
        snapshotStore.delete(table.id());
        log.info("回收空牌桌 table={}", table.id());
    }

    private void broadcast(Table table) {
        snapshotStore.save(TableSnapshot.of(table));
        broadcaster.broadcast(table.id(), TableEvent.table(TableView.of(table, now())));
    }

    protected long now() {
        return System.currentTimeMillis();
    }

    /**
     * 重启恢复：按快照里的种子重放发牌，再按动作流水重放决策，还原到崩溃前的状态。
     */
    public synchronized void restore(TableSnapshot snapshot) {
        Table table = new Table(snapshot.tableId(), snapshot.roomCode(), snapshot.baseScore(), 3,
                snapshot.matchable(), snapshot.botLevel(), snapshot.practice());
        table.setRoundNo(snapshot.roundNo());
        table.setWaitingSince(snapshot.waitingSince() > 0 ? snapshot.waitingSince() : now());

        for (TableSnapshot.SeatSnapshot seatSnapshot : snapshot.seats()) {
            if (seatSnapshot.userId() == null) {
                continue;
            }
            Seat seat = table.seat(seatSnapshot.no());
            seat.occupy(seatSnapshot.userId(), seatSnapshot.nickname(), seatSnapshot.sessionId());
            seat.setReady(seatSnapshot.ready());
            seat.setLeft(seatSnapshot.left());
            seat.setDisguised(seatSnapshot.disguised());
            // 重启后没有存活的 WebSocket 会话，人类座位一律先标记离线；机器人保持在线。
            seat.restore(seatSnapshot.score(), seatSnapshot.timeoutCount(),
                    seatSnapshot.totalGames(), seatSnapshot.robot(), seatSnapshot.robot());
            seat.restorePolicyState(seatSnapshot.recentPolicyIds(), seatSnapshot.todayPolicyHits(),
                    seatSnapshot.policyHitDate());
        }

        if (snapshot.serverSeed() != null && snapshot.handId() != null) {
            DealResult deal = dealPipeline.replay(table.id(), snapshot.roundNo(),
                    snapshot.serverSeed(), snapshot.swaps());
            HandState state = HandState.standard(deal.hands(), deal.bottom(),
                    Math.floorMod(snapshot.roundNo() - 1, 3), table.baseScore());
            int restoredMaxPayout = catalog == null
                    ? 100_000
                    : catalog.findByCode(GameCodes.DDZZ).map(GameConfig::maxPayout).orElse(100_000);
            state.limitPayout(roundRules.forRound(GameCodes.DDZZ, snapshot.handId(), restoredMaxPayout).maxPayout());
            HandRuntime runtime = new HandRuntime(snapshot.handId(), state, deal,
                    snapshot.deadline() > 0 ? snapshot.deadline() : now() + TURN_TIMEOUT_MS);
            for (TableSnapshot.ActionRecord action : snapshot.actions()) {
                switch (action.type()) {
                    case "BID" -> state.bid(action.seat(), action.score());
                    case "PLAY" -> state.play(action.seat(),
                            action.cards().stream().map(Card::parse).toList());
                    case "PASS" -> state.pass(action.seat());
                    default -> {
                    }
                }
                runtime.record(action);
            }
            table.setHand(runtime);
            runtime.restoreSeq(snapshot.actions().size());
            table.setStatus(switch (state.status()) {
                case SETTLE -> TableStatus.SETTLE;
                case REDEAL -> TableStatus.WAITING;
                default -> TableStatus.PLAYING;
            });
        } else {
            table.setStatus(TableStatus.WAITING);
        }

        registry.register(table);
        log.info("恢复牌桌 table={} status={} round={} actions={}", table.id(), table.status(),
                table.roundNo(), snapshot.actions().size());
    }

    public record TableEvent(String type, Object payload) {

        public static TableEvent table(TableView view) {
            return new TableEvent("TABLE", view);
        }

        public static TableEvent error(String message) {
            return new TableEvent("ERROR", Map.of("message", message));
        }

        public static TableEvent system(String message) {
            return new TableEvent("SYSTEM", Map.of("message", message));
        }

        public static TableEvent chat(int seat, String text) {
            return new TableEvent("CHAT", Map.of("seat", seat, "text", text));
        }
    }

    public List<Table> tables() {
        return new ArrayList<>(registry.all());
    }
}
