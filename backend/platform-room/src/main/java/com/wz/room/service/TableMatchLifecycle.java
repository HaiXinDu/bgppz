package com.wz.room.service;

import com.wz.ai.bot.BotLevel;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.bot.BotStyle;
import com.wz.common.exception.BizException;
import com.wz.ddzz.hand.GameMode;
import com.wz.room.config.RoomSettings;
import com.wz.room.model.HandRuntime;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;
import com.wz.room.model.TableStatus;
import com.wz.room.model.TableView;
import com.wz.room.snapshot.TableSnapshot;
import com.wz.room.snapshot.TableSnapshotStore;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 斗地主牌桌生命周期与匹配管理协作者：建桌、匹配、入座、断线重连、离开、补机器人与闲置回收。
 */
final class TableMatchLifecycle {

    static final int SEAT_COUNT = 3;
    private static final long IDLE_TABLE_TIMEOUT_MS = 30 * 60_000L;

    private final TableRegistry registry;
    private final TableBroadcaster broadcaster;
    private final CoinLedger coinLedger;
    private final TableSnapshotStore snapshotStore;
    private final RoomSettings roomSettings;
    private final TableSettlementAndRecovery settlement;
    private final TableHandEngine handEngine;
    private final LongSupplier clock;
    private final Supplier<GameCatalogRepository> catalogSupplier;
    private final Supplier<BotPersonaProvider> personaProviderSupplier;
    private final Map<String, Long> sessionTableIndex = new ConcurrentHashMap<>();

    TableMatchLifecycle(TableRegistry registry,
                        TableBroadcaster broadcaster,
                        CoinLedger coinLedger,
                        TableSnapshotStore snapshotStore,
                        RoomSettings roomSettings,
                        TableSettlementAndRecovery settlement,
                        TableHandEngine handEngine,
                        LongSupplier clock,
                        Supplier<GameCatalogRepository> catalogSupplier,
                        Supplier<BotPersonaProvider> personaProviderSupplier) {
        this.registry = registry;
        this.broadcaster = broadcaster;
        this.coinLedger = coinLedger;
        this.snapshotStore = snapshotStore;
        this.roomSettings = roomSettings;
        this.settlement = settlement;
        this.handEngine = handEngine;
        this.clock = clock;
        this.catalogSupplier = catalogSupplier;
        this.personaProviderSupplier = personaProviderSupplier;
    }

    GameConfig checkCatalog(int baseScore) {
        GameCatalogRepository catalog = catalogSupplier.get();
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

    Table requireTable(long tableId) {
        Optional<Table> local = registry.find(tableId);
        if (local.isPresent()) {
            return local.get();
        }
        Optional<TableSnapshot> snapshot = snapshotStore.find(tableId);
        if (snapshot.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "牌桌不存在: " + tableId);
        }
        settlement.restore(snapshot.get());
        return registry.require(tableId);
    }

    Table matchableTable(int baseScore) {
        return matchableTable(baseScore, GameMode.CLASSIC);
    }

    Table matchableTable(int baseScore, GameMode mode) {
        checkCatalog(baseScore);
        GameMode targetMode = mode == null ? GameMode.CLASSIC : mode;
        return registry.all().stream()
                .filter(Table::matchable)
                .filter(table -> table.status() == TableStatus.WAITING)
                .filter(table -> table.baseScore() == baseScore)
                .filter(table -> table.gameMode() == targetMode)
                .filter(table -> table.humanCount() < SEAT_COUNT)
                .filter(Table::hasOnlineHuman)
                .filter(table -> table.firstFreeSeat().isPresent() || table.firstBotSeat().isPresent())
                .max(Comparator.comparingInt(Table::occupiedCount))
                .orElseGet(() -> registry.create(baseScore, true, BotLevel.NORMAL, false, targetMode));
    }

    long tableIdByCode(String roomCode) {
        return registry.findByRoomCode(roomCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "房号不存在: " + roomCode))
                .id();
    }

    TableService.JoinResult joinByCode(String roomCode, long userId, String nickname, String sessionId) {
        Table table = registry.findByRoomCode(roomCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "房号不存在: " + roomCode));
        return joinInternal(table, userId, nickname, sessionId);
    }

    TableService.JoinResult startPractice(long userId, String nickname, int baseScore, BotLevel level) {
        return startPractice(userId, nickname, baseScore, level, GameMode.CLASSIC);
    }

    TableService.JoinResult startPractice(long userId, String nickname, int baseScore,
                                          BotLevel level, GameMode mode) {
        checkCatalog(baseScore);
        Table table = registry.create(baseScore, false, level, true, mode);
        TableService.JoinResult joined = joinInternal(table, userId, nickname, null);
        synchronized (table) {
            addBotInternal(table, "机器人·东", false);
            addBotInternal(table, "机器人·西", false);
            settlement.broadcast(table);
            return new TableService.JoinResult(joined.seat(), TableView.of(table, clock.getAsLong()));
        }
    }

    TableService.JoinResult createFriendRoom(long userId, String nickname, int baseScore) {
        return createFriendRoom(userId, nickname, baseScore, GameMode.CLASSIC);
    }

    TableService.JoinResult createFriendRoom(long userId, String nickname, int baseScore, GameMode mode) {
        checkCatalog(baseScore);
        Table table = registry.create(baseScore, false, BotLevel.NORMAL, false, mode);
        return joinInternal(table, userId, nickname, null);
    }

    TableService.JoinResult joinInternal(Table table, long userId, String nickname, String sessionId) {
        synchronized (table) {
            for (Seat seat : table.seats()) {
                if (seat.occupied() && seat.userId() != null && seat.userId().longValue() == userId) {
                    return new TableService.JoinResult(seat.no(), reconnectInternal(table, seat.no(), sessionId));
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
            if (sessionId != null && !sessionId.isBlank()) {
                sessionTableIndex.put(sessionId, table.id());
            }
            if (table.status() == TableStatus.WAITING && table.humanCount() == 1) {
                table.setWaitingSince(clock.getAsLong());
            }
            settlement.sendHandIfPresent(table, target.no());
            settlement.broadcast(table);
            return new TableService.JoinResult(target.no(), TableView.of(table, clock.getAsLong()));
        }
    }

    TableView reconnectInternal(Table table, int seatNo, String sessionId) {
        Seat seat = table.seat(seatNo);
        if (!seat.occupied()) {
            throw new BizException(ErrorCode.NOT_FOUND, "座位为空");
        }
        String oldSession = seat.sessionId();
        if (oldSession != null && !oldSession.equals(sessionId)) {
            sessionTableIndex.remove(oldSession, table.id());
        }
        seat.setSessionId(sessionId);
        if (sessionId != null && !sessionId.isBlank()) {
            sessionTableIndex.put(sessionId, table.id());
        }
        boolean takingBackTurn = seat.robot() && table.status() == TableStatus.PLAYING
                && table.hand() != null && table.hand().state().currentSeat() == seatNo;
        seat.setOnline(true);
        seat.setRobot(false);
        seat.setLeft(false);
        seat.resetTimeout();
        if (takingBackTurn) {
            table.hand().resetDeadline(handEngine.deadlineFor(table, table.hand().state()));
        }
        settlement.sendHandIfPresent(table, seatNo);
        settlement.broadcast(table);
        return TableView.of(table, clock.getAsLong());
    }

    void disconnect(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        Long indexedTableId = sessionTableIndex.remove(sessionId);
        if (indexedTableId != null) {
            Optional<Table> found = registry.find(indexedTableId);
            if (found.isPresent()) {
                Table table = found.get();
                synchronized (table) {
                    for (Seat seat : table.seats()) {
                        if (sessionId.equals(seat.sessionId())) {
                            seat.setOnline(false);
                            settlement.broadcast(table);
                            return;
                        }
                    }
                }
            }
        }
        for (Table table : registry.all()) {
            synchronized (table) {
                for (Seat seat : table.seats()) {
                    if (sessionId.equals(seat.sessionId())) {
                        seat.setOnline(false);
                        settlement.broadcast(table);
                        return;
                    }
                }
            }
        }
    }

    void ready(Table table, Seat seat, long userId, boolean ready) {
        if (table.status() == TableStatus.PLAYING) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "对局进行中不能准备");
        }
        if (ready) {
            checkCatalog(table.baseScore());
        }
        if (ready && !table.practice()) {
            coinLedger.ensureBalance(userId, table.baseScore());
        }
        seat.setReady(ready);
        if (table.allReady()) {
            handEngine.startHand(table);
        }
        settlement.broadcast(table);
    }

    void leave(Table table, Seat seat) {
        if (table.status() == TableStatus.PLAYING) {
            seat.setOnline(false);
            seat.setRobot(true);
            seat.setLeft(true);
            seat.setSessionId(null);
            HandRuntime hand = table.hand();
            if (hand != null && hand.state().currentSeat() == seat.no()) {
                hand.resetDeadline(clock.getAsLong());
            }
            settlement.broadcast(table);
            broadcaster.broadcast(table.id(),
                    TableService.TableEvent.system(seat.nickname() + " 已离开，本局由机器人托管"));
            return;
        }

        seat.vacate();
        if (table.humanCount() == 0) {
            settlement.dropTable(table);
            return;
        }
        settlement.broadcast(table);
    }

    boolean addBotInternal(Table table, String nickname, boolean disguised) {
        return addBotInternal(table, nickname, disguised, BotStyle.NORMAL);
    }

    private boolean addBotInternal(Table table, String nickname, boolean disguised, BotStyle style) {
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
        free.setBotStyle(style);
        free.setReady(true);
        free.setOnline(true);
        if (table.allReady()) {
            handEngine.startHand(table);
        }
        return true;
    }

    boolean botFillDue(Table table, long now) {
        if (!roomSettings.isBotFillEnabled() || roomSettings.getBotFillSeconds() <= 0) {
            return false;
        }
        return table.matchable()
                && table.status() == TableStatus.WAITING
                && table.hasOnlineHuman()
                && table.occupiedCount() < SEAT_COUNT
                && now - table.waitingSince() >= roomSettings.getBotFillSeconds() * 1000L;
    }

    boolean cleanupDue(Table table, long now) {
        if (table.status() == TableStatus.SETTLE) {
            return table.humanCount() == 0;
        }
        if (table.status() == TableStatus.WAITING) {
            return !table.hasOnlineHuman() && now - table.waitingSince() >= IDLE_TABLE_TIMEOUT_MS;
        }
        return false;
    }

    void fillWithBots(Table table) {
        BotPersonaProvider provider = personaProviderSupplier.get();
        boolean disguise = !table.practice()
                && provider != null
                && provider.isTableDisguiseEnabled(GameCodes.DDZZ);
        int added = 0;
        List<String> joinedNames = new ArrayList<>();
        while (table.occupiedCount() < SEAT_COUNT) {
            String nickname;
            boolean seatDisguised = false;
            BotStyle style = BotStyle.NORMAL;
            if (disguise) {
                List<String> used = table.seats().stream()
                        .filter(Seat::occupied)
                        .map(Seat::nickname)
                        .filter(n -> n != null && !n.isBlank())
                        .toList();
                var persona = provider.pickForTable(GameCodes.DDZZ, used);
                if (persona.isPresent()) {
                    nickname = persona.get().nickname();
                    seatDisguised = true;
                    style = BotStyle.parse(persona.get().style());
                } else {
                    nickname = "机器人" + (table.occupiedCount() + 1);
                }
            } else {
                nickname = "机器人" + (table.occupiedCount() + 1);
            }
            if (!addBotInternal(table, nickname, seatDisguised, style)) {
                break;
            }
            added++;
            if (seatDisguised) {
                joinedNames.add(nickname);
            }
        }
        if (added > 0) {
            settlement.broadcast(table);
            if (!joinedNames.isEmpty() && joinedNames.size() == added) {
                for (String name : joinedNames) {
                    broadcaster.broadcast(table.id(), TableService.TableEvent.system(name + " 加入了牌桌"));
                }
            } else {
                broadcaster.broadcast(table.id(), TableService.TableEvent.system("已补充 " + added + " 个机器人"));
            }
        }
    }

    Seat requireSeat(Table table, int seatNo, long userId) {
        if (seatNo < 0 || seatNo >= table.seats().size()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "座位号不合法");
        }
        Seat seat = table.seat(seatNo);
        if (!seat.occupied() || seat.userId() == null || seat.userId().longValue() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "不能操作其他玩家的座位");
        }
        return seat;
    }
}
