package com.wz.room.service;

import com.wz.ai.bot.BotLevel;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.common.exception.BizException;
import com.wz.ddzz.hand.GameMode;
import com.wz.deal.DealPipeline;
import com.wz.deal.policy.KillSwitch;
import com.wz.room.cluster.TableLock;
import com.wz.room.config.RoomSettings;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;
import com.wz.room.model.TableStatus;
import com.wz.room.model.TableView;
import com.wz.room.repo.GameRepository;
import com.wz.room.snapshot.TableSnapshot;
import com.wz.room.snapshot.TableSnapshotStore;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.rules.RoundRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 斗地主牌桌门面服务：对外保持全部 REST/WebSocket 与测试契约，
 * 内部职责委托给 {@link TableMatchLifecycle}、{@link TableHandEngine} 与 {@link TableSettlementAndRecovery}。
 */
@Service
public class TableService {

    private static final Logger log = LoggerFactory.getLogger(TableService.class);

    @Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);

    @Autowired
    private GameCatalogRepository catalog;

    @Autowired(required = false)
    private BotPersonaProvider botPersonaProvider;

    @Autowired(required = false)
    private UserPolicyStatsStore userPolicyStatsStore;

    private final TableRegistry registry;
    private final TableLock tableLock;
    private final TableSettlementAndRecovery settlement;
    private final TableHandEngine handEngine;
    private final TableMatchLifecycle lifecycle;
    private final Object matchLock = new Object();

    public TableService(TableRegistry registry, DealPipeline dealPipeline,
                        DealPolicyProvider policyProvider, KillSwitch killSwitch,
                        GameRepository repository, TableBroadcaster broadcaster,
                        CoinLedger coinLedger, TableSnapshotStore snapshotStore,
                        TableLock tableLock, RoomSettings roomSettings) {
        this.registry = registry;
        this.tableLock = tableLock;
        this.settlement = new TableSettlementAndRecovery(
                registry, dealPipeline, repository, broadcaster, coinLedger, snapshotStore,
                this::now, () -> this.catalog, () -> this.roundRules);
        this.handEngine = new TableHandEngine(
                dealPipeline, policyProvider, killSwitch, repository, broadcaster, coinLedger,
                this.settlement, this::now, () -> this.roundRules, this::checkCatalog,
                () -> this.userPolicyStatsStore);
        this.lifecycle = new TableMatchLifecycle(
                registry, broadcaster, coinLedger, snapshotStore, roomSettings,
                this.settlement, this.handEngine, this::now,
                () -> this.catalog, () -> this.botPersonaProvider);
    }

    public void setBotPersonaProvider(BotPersonaProvider botPersonaProvider) {
        this.botPersonaProvider = botPersonaProvider;
    }

    public void setUserPolicyStatsStore(UserPolicyStatsStore userPolicyStatsStore) {
        this.userPolicyStatsStore = userPolicyStatsStore;
    }

    private com.wz.score.game.GameConfig checkCatalog(int baseScore) {
        return lifecycle.checkCatalog(baseScore);
    }

    public Table createTable(int baseScore) {
        return createTable(baseScore, GameMode.CLASSIC);
    }

    public Table createTable(int baseScore, GameMode mode) {
        lifecycle.checkCatalog(baseScore);
        return registry.create(baseScore, false, BotLevel.NORMAL, false, mode);
    }

    public JoinResult quickJoin(long userId, String nickname, int baseScore, String sessionId) {
        return quickJoin(userId, nickname, baseScore, sessionId, GameMode.CLASSIC);
    }

    public JoinResult quickJoin(long userId, String nickname, int baseScore,
                                String sessionId, GameMode mode) {
        synchronized (matchLock) {
            Table table = lifecycle.matchableTable(baseScore, mode);
            return lifecycle.joinInternal(table, userId, nickname, sessionId);
        }
    }

    public long matchTableId(int baseScore) {
        return matchTableId(baseScore, GameMode.CLASSIC);
    }

    public long matchTableId(int baseScore, GameMode mode) {
        synchronized (matchLock) {
            return lifecycle.matchableTable(baseScore, mode).id();
        }
    }

    public long tableIdByCode(String roomCode) {
        return lifecycle.tableIdByCode(roomCode);
    }

    public JoinResult joinByCode(String roomCode, long userId, String nickname, String sessionId) {
        return lifecycle.joinByCode(roomCode, userId, nickname, sessionId);
    }

    public JoinResult startPractice(long userId, String nickname, int baseScore, BotLevel level) {
        return startPractice(userId, nickname, baseScore, level, GameMode.CLASSIC);
    }

    public JoinResult startPractice(long userId, String nickname, int baseScore,
                                    BotLevel level, GameMode mode) {
        return lifecycle.startPractice(userId, nickname, baseScore, level, mode);
    }

    public JoinResult createFriendRoom(long userId, String nickname, int baseScore) {
        return createFriendRoom(userId, nickname, baseScore, GameMode.CLASSIC);
    }

    public JoinResult createFriendRoom(long userId, String nickname, int baseScore, GameMode mode) {
        return lifecycle.createFriendRoom(userId, nickname, baseScore, mode);
    }

    public TableView view(long tableId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            return TableView.of(table, now());
        }
    }

    public JoinResult join(long tableId, long userId, String nickname, String sessionId) {
        Table table = lifecycle.requireTable(tableId);
        return lifecycle.joinInternal(table, userId, nickname, sessionId);
    }

    public record JoinResult(int seat, TableView view) {
    }

    public void addBot(long tableId, String nickname) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            if (!lifecycle.addBotInternal(table, nickname, false)) {
                throw new BizException(ErrorCode.TABLE_FULL, "没有空座位可以补机器人");
            }
            settlement.broadcast(table);
        }
    }

    public TableView reconnect(long tableId, int seatNo, long userId, String sessionId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            lifecycle.requireSeat(table, seatNo, userId);
            return lifecycle.reconnectInternal(table, seatNo, sessionId);
        }
    }

    public void disconnect(String sessionId) {
        lifecycle.disconnect(sessionId);
    }

    public void ready(long tableId, int seatNo, long userId, boolean ready) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            lifecycle.ready(table, seat, userId, ready);
        }
    }

    public void bid(long tableId, int seatNo, long userId, int score) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            handEngine.bid(table, seat, score);
        }
    }

    public void play(long tableId, int seatNo, long userId, List<String> cardCodes) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            handEngine.play(table, seat, cardCodes);
        }
    }

    public void pass(long tableId, int seatNo, long userId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            handEngine.pass(table, seat);
        }
    }

    public List<List<String>> hint(long tableId, int seatNo, long userId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            lifecycle.requireSeat(table, seatNo, userId);
            return handEngine.hint(table, seatNo);
        }
    }

    public void trustee(long tableId, int seatNo, long userId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            handEngine.trustee(table, seat);
        }
    }

    public void chat(long tableId, int seatNo, long userId, String text) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            lifecycle.requireSeat(table, seatNo, userId);
            handEngine.chat(table, seatNo, text);
        }
    }

    public void leave(long tableId, int seatNo, long userId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            lifecycle.leave(table, seat);
        }
    }

    public void cancelTrustee(long tableId, int seatNo, long userId) {
        Table table = lifecycle.requireTable(tableId);
        synchronized (table) {
            Seat seat = lifecycle.requireSeat(table, seatNo, userId);
            handEngine.cancelTrustee(table, seat);
        }
    }

    public void tick(long now) {
        for (Table table : registry.all()) {
            boolean timeoutDue = table.status() == TableStatus.PLAYING
                    && table.hand() != null && now >= table.hand().turnDeadline();
            boolean fillDue = lifecycle.botFillDue(table, now);
            boolean cleanupDue = lifecycle.cleanupDue(table, now);
            if (!timeoutDue && !fillDue && !cleanupDue) {
                continue;
            }
            try {
                tableLock.withLock(table.id(), () -> {
                    synchronized (table) {
                        if (table.status() == TableStatus.PLAYING
                                && table.hand() != null && now >= table.hand().turnDeadline()) {
                            handEngine.handleTimeout(table, table.hand());
                        } else if (table.status() == TableStatus.WAITING && lifecycle.botFillDue(table, now)) {
                            lifecycle.fillWithBots(table);
                        } else if (lifecycle.cleanupDue(table, now)) {
                            settlement.dropTable(table);
                        }
                    }
                    return null;
                });
            } catch (RuntimeException e) {
                log.debug("tick 跳过 table={}: {}", table.id(), e.getMessage());
            }
        }
    }

    @SuppressWarnings("unused")
    private boolean realMoneyTable(Table table) {
        return settlement.realMoneyTable(table);
    }

    protected long now() {
        return System.currentTimeMillis();
    }

    public synchronized void restore(TableSnapshot snapshot) {
        settlement.restore(snapshot);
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

        public static TableEvent sticker(int seat, String id) {
            return new TableEvent("STICKER", Map.of("seat", seat, "id", id));
        }
    }

    public List<Table> tables() {
        return new ArrayList<>(registry.all());
    }
}
