package com.wz.room.service;

import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.hand.Settlement;
import com.wz.deal.DealPipeline;
import com.wz.deal.DealResult;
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
import com.wz.score.game.rules.RoundRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 斗地主牌桌结算、快照广播与重启恢复协作者。
 */
final class TableSettlementAndRecovery {

    private static final Logger log = LoggerFactory.getLogger(TableSettlementAndRecovery.class);
    static final long TURN_TIMEOUT_MS = 20_000;

    private final TableRegistry registry;
    private final DealPipeline dealPipeline;
    private final GameRepository repository;
    private final TableBroadcaster broadcaster;
    private final CoinLedger coinLedger;
    private final TableSnapshotStore snapshotStore;
    private final LongSupplier clock;
    private final Supplier<GameCatalogRepository> catalogSupplier;
    private final Supplier<RoundRules> roundRulesSupplier;

    TableSettlementAndRecovery(TableRegistry registry,
                               DealPipeline dealPipeline,
                               GameRepository repository,
                               TableBroadcaster broadcaster,
                               CoinLedger coinLedger,
                               TableSnapshotStore snapshotStore,
                               LongSupplier clock,
                               Supplier<GameCatalogRepository> catalogSupplier,
                               Supplier<RoundRules> roundRulesSupplier) {
        this.registry = registry;
        this.dealPipeline = dealPipeline;
        this.repository = repository;
        this.broadcaster = broadcaster;
        this.coinLedger = coinLedger;
        this.snapshotStore = snapshotStore;
        this.clock = clock;
        this.catalogSupplier = catalogSupplier;
        this.roundRulesSupplier = roundRulesSupplier;
    }

    List<Long> humanUserIds(Table table) {
        return table.seats().stream()
                .map(Seat::userId)
                .filter(id -> id != null && id > 0)
                .toList();
    }

    /**
     * 只有全真人、非练习桌才走真实蛙币收支。机器人没有钱包，若让真人在人机局按包含
     * 机器人虚拟输分的金额入账，等于平台凭空增发；因此人机局仅记虚拟积分和战绩。
     */
    boolean realMoneyTable(Table table) {
        return !table.practice() && table.occupiedCount() == table.humanCount();
    }

    void refundEntry(Table table) {
        if (!realMoneyTable(table)) {
            return;
        }
        List<Long> humans = humanUserIds(table);
        if (!humans.isEmpty()) {
            coinLedger.refundEntries(table.id(), table.roundNo(), table.baseScore(), humans);
        }
    }

    void settle(Table table, HandRuntime hand) {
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

    void sendHandIfPresent(Table table, int seatNo) {
        if (table.hand() == null || table.status() != TableStatus.PLAYING) {
            return;
        }
        Seat seat = table.seat(seatNo);
        if (seat.userId() == null || seat.userId() <= 0) {
            return;
        }
        List<String> cards = table.hand().state().handOf(seatNo).stream().map(Card::code).toList();
        broadcaster.sendToUser(table.id(), seat.userId(),
                new TableService.TableEvent("HAND", Map.of("seat", seatNo, "cards", cards)));
    }

    void broadcast(Table table) {
        snapshotStore.save(TableSnapshot.of(table));
        broadcaster.broadcast(table.id(), TableService.TableEvent.table(TableView.of(table, clock.getAsLong())));
    }

    void dropTable(Table table) {
        registry.remove(table.id());
        snapshotStore.delete(table.id());
        log.info("回收空牌桌 table={}", table.id());
    }

    /**
     * 重启恢复：按快照里的种子重放发牌，再按动作流水重放决策，还原到崩溃前的状态。
     */
    void restore(TableSnapshot snapshot) {
        Table table = new Table(snapshot.tableId(), snapshot.roomCode(), snapshot.baseScore(), 3,
                snapshot.matchable(), snapshot.botLevel(), snapshot.practice(), snapshot.gameMode());
        table.setRoundNo(snapshot.roundNo());
        table.setWaitingSince(snapshot.waitingSince() > 0 ? snapshot.waitingSince() : clock.getAsLong());

        for (TableSnapshot.SeatSnapshot seatSnapshot : snapshot.seats()) {
            if (seatSnapshot.userId() == null) {
                continue;
            }
            Seat seat = table.seat(seatSnapshot.no());
            seat.occupy(seatSnapshot.userId(), seatSnapshot.nickname(), seatSnapshot.sessionId());
            seat.setReady(seatSnapshot.ready());
            seat.setLeft(seatSnapshot.left());
            seat.setDisguised(seatSnapshot.disguised());
            seat.setBotStyle(seatSnapshot.botStyle());
            // 托管不代表在线；重启后真人要等重新连接，系统机器人才直接在线。
            boolean systemBot = seatSnapshot.robot() && seatSnapshot.userId() < 0;
            seat.restore(seatSnapshot.score(), seatSnapshot.timeoutCount(),
                    seatSnapshot.totalGames(), seatSnapshot.robot(), systemBot);
            seat.restorePolicyState(seatSnapshot.recentPolicyIds(), seatSnapshot.todayPolicyHits(),
                    seatSnapshot.policyHitDate());
        }

        if (snapshot.serverSeed() != null && snapshot.handId() != null) {
            DealResult deal = dealPipeline.replay(table.id(), snapshot.roundNo(),
                    snapshot.serverSeed(), snapshot.swaps(), snapshot.gameMode());
            HandState state = HandState.standard(deal.hands(), deal.bottom(),
                    Math.floorMod(snapshot.roundNo() - 1, 3), table.baseScore());
            GameCatalogRepository catalog = catalogSupplier.get();
            int restoredMaxPayout = catalog == null
                    ? 100_000
                    : catalog.findByCode(GameCodes.DDZZ).map(GameConfig::maxPayout).orElse(100_000);
            state.limitPayout(roundRulesSupplier.get()
                    .forRound(GameCodes.DDZZ, snapshot.handId(), restoredMaxPayout).maxPayout());
            HandRuntime runtime = new HandRuntime(snapshot.handId(), state, deal,
                    snapshot.deadline() > 0 ? snapshot.deadline() : clock.getAsLong() + TURN_TIMEOUT_MS);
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
}
