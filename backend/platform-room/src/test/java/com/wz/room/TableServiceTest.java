package com.wz.room;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.bot.BotStyle;
import com.wz.common.exception.BizException;
import com.wz.ai.bot.BotContext;
import com.wz.ai.bot.BotLevel;
import com.wz.ai.bot.RuleBotStrategy;
import com.wz.ai.winrate.WinRateTable;
import com.wz.deal.DealPipeline;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.KillSwitch;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
import com.wz.ddzz.hand.HandState;
import com.wz.ddzz.play.Play;
import com.wz.room.config.RoomSettings;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;
import com.wz.room.model.TableStatus;
import com.wz.room.model.TableView;
import com.wz.room.repo.GameRepository;
import com.wz.room.service.DealPolicyProvider;
import com.wz.room.service.TableBroadcaster;
import com.wz.room.service.TableRegistry;
import com.wz.room.service.TableService;
import com.wz.room.service.UserPolicyStatsStore;
import com.wz.room.snapshot.TableSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TableServiceTest {

    private TableRegistry registry;
    private TestableTableService service;

    @BeforeEach
    void setUp() {
        registry = new TableRegistry();
        service = new TestableTableService(registry, new DealPipeline(WinRateTable.empty()));
    }

    @Test
    void catalogAppliesToMatchingPrivateRoomsAndNewHands() {
        var cfg = new java.util.concurrent.atomic.AtomicReference<>(
                new com.wz.score.game.GameConfig("ddzz", "斗地主", "CARD", "/", "", true, false, 5, 20, 200, 1, null));
        var catalog = new com.wz.score.game.GameCatalogRepository(null) {
            @Override
            public java.util.Optional<com.wz.score.game.GameConfig> findByCode(String code) {
                return java.util.Optional.of(cfg.get());
            }
        };
        org.springframework.test.util.ReflectionTestUtils.setField(service, "catalog", catalog);
        assertThatThrownBy(() -> service.matchTableId(1)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.createFriendRoom(10L, "P", 21)).isInstanceOf(BizException.class);
        var table = service.createTable(5);
        service.join(table.id(), 1L, "P", "s1");
        cfg.set(new com.wz.score.game.GameConfig("ddzz", "斗地主", "CARD", "/", "", false, false, 5, 20, 200, 1, null));
        assertThatThrownBy(() -> service.ready(table.id(), 0, 1L, true)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.join(table.id(), 2L, "Q", "s2")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.matchTableId(5)).isInstanceOf(BizException.class);
    }

    private Table threeBots(long baseUserId) {
        Table table = service.createTable(1);
        for (int index = 0; index < 3; index++) {
            service.join(table.id(), baseUserId + index, "P" + index, "s" + baseUserId + index);
        }
        for (int index = 0; index < 3; index++) {
            service.ready(table.id(), index, uid(table, index), true);
        }
        return table;
    }

    @Test
    void stickersRespectSeatOwnershipAndCooldownWithoutBlockingChat() {
        var table = service.createTable(1);
        service.join(table.id(), 101, "A", "s1");
        service.join(table.id(), 102, "B", "s2");
        assertThatThrownBy(() -> service.chat(table.id(), 1, 101, "naiwa_like"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.chat(table.id(), 0, 101, "naiwa_unknown"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BAD_REQUEST));

        service.chat(table.id(), 0, 101, "naiwa_like");
        service.chat(table.id(), 1, 102, "naiwa_laugh");
        service.chat(table.id(), 0, 101, "倒茶");
        service.chat(table.id(), 0, 101, "👍");
        service.join(table.id(), 101, "A", "reconnected");
        service.advance(2_999);
        assertThatThrownBy(() -> service.chat(table.id(), 0, 101, "naiwa_think"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS));
        service.advance(1);
        service.chat(table.id(), 0, 101, "naiwa_think");
        service.leave(table.id(), 0, 101);
        service.join(table.id(), 103, "C", "s3");
        service.chat(table.id(), 0, 103, "naiwa_idle");
    }

    @Test
    void allFiveStickersBroadcastOnlyToTheCurrentTableAndNeverTouchCoins() {
        var broadcaster = org.mockito.Mockito.mock(TableBroadcaster.class);
        var ledger = org.mockito.Mockito.mock(com.wz.score.CoinLedger.class);
        var live = new TableService(registry, new DealPipeline(WinRateTable.empty()),
                DealPolicyProvider.empty(), KillSwitch.alwaysOn(), GameRepository.noop(),
                broadcaster, ledger, com.wz.room.snapshot.TableSnapshotStore.noop(),
                com.wz.room.cluster.TableLock.none(), new RoomSettings());
        for (var id : List.of("naiwa_like", "naiwa_think", "naiwa_shrug", "naiwa_laugh", "naiwa_idle")) {
            var table = live.createTable(1);
            var joined = live.join(table.id(), 101, "A", "s1");
            org.mockito.Mockito.clearInvocations(broadcaster, ledger);
            live.chat(table.id(), joined.seat(), 101, id);
            org.mockito.Mockito.verify(broadcaster).broadcast(table.id(),
                    new TableService.TableEvent("STICKER", Map.of("seat", joined.seat(), "id", id)));
            org.mockito.Mockito.verifyNoMoreInteractions(broadcaster, ledger);
        }
    }

    private static long uid(Table table, int seat) {
        return table.seat(seat).userId();
    }

    @Test
    @DisplayName("三家准备后开局，手牌 17 张且状态进入叫地主")
    void startsHandAfterAllReady() {
        Table table = threeBots(100);
        TableView view = service.view(table.id());

        assertThat(view.status()).isEqualTo("BIDDING");
        assertThat(view.seats()).allSatisfy(seat -> assertThat(seat.handSize()).isEqualTo(17));
        assertThat(table.hand().state().currentSeat()).isEqualTo(0);
    }

    @Test
    @DisplayName("三名玩家能完整打完一局，结算后积分为零和")
    void playsFullHandToSettlement() {
        Table table = threeBots(200);
        playToSettle(table);

        assertThat(service.view(table.id()).status()).isEqualTo("SETTLE");
        int total = table.seats().stream().mapToInt(Seat::score).sum();
        assertThat(total).isZero();
        assertThat(table.hand().state().settlement()).isNotNull();
    }

    @Test
    @DisplayName("对局中不暴露手牌，结算后公开各家剩余手牌")
    void revealsRemainingCardsOnlyAfterSettlement() {
        Table table = threeBots(2200);
        service.bid(table.id(), 0, uid(table, 0), 3);
        assertThat(service.view(table.id()).seats())
                .allSatisfy(seat -> assertThat(seat.cards()).isEmpty());

        playToSettle(table);

        TableView view = service.view(table.id());
        assertThat(view.status()).isEqualTo("SETTLE");
        assertThat(view.seats()).allSatisfy(seat ->
                assertThat(seat.cards()).hasSize(seat.handSize()));
        assertThat(view.seats().stream().filter(seat -> seat.cards().isEmpty()).count()).isEqualTo(1);
    }

    private void playToSettle(Table table) {
        RuleBotStrategy bot = new RuleBotStrategy(BotLevel.NORMAL, 42L);
        for (int steps = 0; steps < 600; steps++) {
            TableView view = service.view(table.id());
            if ("SETTLE".equals(view.status())) {
                return;
            }
            int seat = view.currentSeat();
            if ("BIDDING".equals(view.status())) {
                service.bid(table.id(), seat, uid(table, seat), 3);
                continue;
            }
            HandState state = table.hand().state();
            int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
            Play choice = bot.choose(new BotContext(seat, state.handOf(seat), state.lastPlay(),
                    state.lastPlaySeat(), state.landlordSeat(), sizes));
            if (choice.isPass()) {
                service.pass(table.id(), seat, uid(table, seat));
            } else {
                service.play(table.id(), seat, uid(table, seat),
                        choice.cards().stream().map(Card::code).toList());
            }
        }
    }

    @Test
    @DisplayName("超过出牌时限会自动出手并推进轮次")
    void timeoutAdvancesTurn() {
        Table table = threeBots(300);
        service.bid(table.id(), 0, uid(table, 0), 3);

        TableView before = service.view(table.id());
        assertThat(before.status()).isEqualTo("PLAYING");

        service.advance(21_000);
        service.tick(service.clock());
        TableView after = service.view(table.id());

        assertThat(after.deadline()).isGreaterThan(before.deadline());
        assertThat(table.seat(before.currentSeat()).timeoutCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("断线后重连回到原座位")
    void reconnectKeepsSeat() {
        Table table = service.createTable(1);
        service.join(table.id(), 400, "A", "sess-a");
        service.disconnect("sess-a");

        TableService.JoinResult again = service.join(table.id(), 400, "A", "sess-b");

        assertThat(again.seat()).isZero();
        assertThat(table.seat(0).online()).isTrue();
        assertThat(table.seat(0).sessionId()).isEqualTo("sess-b");
    }

    @Test
    @DisplayName("未满三人时不会自动开局")
    void doesNotStartWithTwoPlayers() {
        Table table = service.createTable(1);
        service.join(table.id(), 500, "A", "s1");
        service.join(table.id(), 501, "B", "s2");
        service.ready(table.id(), 0, uid(table, 0), true);
        service.ready(table.id(), 1, uid(table, 1), true);

        assertThat(table.hand()).isNull();
        assertThat(service.view(table.id()).status()).isEqualTo("WAITING");
    }

    @Test
    @DisplayName("快照重放能还原到同一局面")
    void snapshotRestoreRebuildsState() {
        Table table = threeBots(900);
        service.bid(table.id(), 0, uid(table, 0), 3);
        String firstCard = table.hand().state().handOf(0).get(0).code();
        service.play(table.id(), 0, uid(table, 0), List.of(firstCard));

        com.wz.room.snapshot.TableSnapshot snapshot = com.wz.room.snapshot.TableSnapshot.of(table);
        TestableTableService fresh = new TestableTableService(new TableRegistry(),
                new DealPipeline(WinRateTable.empty()));
        fresh.restore(snapshot);

        Table restored = fresh.tables().get(0);
        assertThat(restored.id()).isEqualTo(table.id());
        assertThat(restored.status()).isEqualTo(TableStatus.PLAYING);
        assertThat(restored.hand().state().currentSeat()).isEqualTo(table.hand().state().currentSeat());
        for (int seat = 0; seat < 3; seat++) {
            assertThat(restored.hand().state().handSizeOf(seat))
                    .isEqualTo(table.hand().state().handSizeOf(seat));
        }
    }

    @Test
    @DisplayName("快速匹配会把第二名玩家放进同一张等待桌")
    void quickJoinReusesWaitingTable() {
        TableService.JoinResult first = service.quickJoin(1000, "A", 1, "s1");
        TableService.JoinResult second = service.quickJoin(1001, "B", 1, "s2");

        assertThat(second.view().tableId()).isEqualTo(first.view().tableId());
        assertThat(first.view().roomCode()).matches("\\d{6}");
        assertThat(second.seat()).isNotEqualTo(first.seat());
    }

    @Test
    @DisplayName("底分不同的快速匹配不会合并到同一张桌")
    void quickJoinSeparatesBaseScore() {
        TableService.JoinResult first = service.quickJoin(1100, "A", 1, "s1");
        TableService.JoinResult second = service.quickJoin(1101, "B", 2, "s2");

        assertThat(second.view().tableId()).isNotEqualTo(first.view().tableId());
    }

    @Test
    @DisplayName("6 位房号可用于加入同一张桌")
    void joinByRoomCode() {
        TableService.JoinResult first = service.quickJoin(1200, "A", 1, "s1");
        Table table = find(first.view().tableId());

        TableService.JoinResult second = service.joinByCode(table.roomCode(), 1201, "B", "s2");

        assertThat(second.view().tableId()).isEqualTo(table.id());
        assertThat(table.occupiedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("练习场会补两个机器人，真人准备后开局")
    void practiceFillsBots() {
        TableService.JoinResult joined = service.startPractice(1300, "A", 1, BotLevel.EASY);
        Table table = find(joined.view().tableId());

        assertThat(joined.view().botLevel()).isEqualTo("EASY");
        assertThat(table.humanCount()).isEqualTo(1);
        assertThat(table.seats().stream().filter(Seat::robot).count()).isEqualTo(2);

        service.ready(table.id(), joined.seat(), 1300, true);

        assertThat(table.status()).isEqualTo(TableStatus.PLAYING);
        assertThat(table.hand().state().handSizeOf(joined.seat())).isEqualTo(17);
        assertThat(service.view(table.id()).botLevel()).isEqualTo("EASY");
    }

    @Test
    @DisplayName("叫分换座时分别给机器人和真人重新计时，机器人出手不累计真人超时")
    void biddingResetsDeadlineForEachSeat() {
        var joined = service.startPractice(1310, "A", 1, BotLevel.NORMAL);
        long id = joined.view().tableId();
        service.ready(id, joined.seat(), 1310, true);
        service.advance(1_200);
        service.bid(id, joined.seat(), 1310, 1);
        assertThat(service.view(id).deadline()).isEqualTo(service.clock() + 800);
        service.advance(799);
        service.tick(service.clock());
        assertThat(service.view(id).actions()).hasSize(1);
        service.advance(1);
        service.tick(service.clock());
        assertThat(service.view(id).actions()).hasSize(2);
        assertThat(find(id).seat(1).timeoutCount()).isZero();
        assertThat(service.view(id).deadline()).isGreaterThan(service.clock());

        Table humans = threeBots(1320);
        service.advance(19_900);
        service.bid(humans.id(), 0, 1320, 0);
        assertThat(service.view(humans.id()).deadline()).isEqualTo(service.clock() + 20_000);
        service.advance(20_000);
        service.tick(service.clock());
        assertThat(service.view(humans.id()).currentSeat()).isEqualTo(2);
        assertThat(service.view(humans.id()).deadline()).isEqualTo(service.clock() + 20_000);
    }

    @Test
    @DisplayName("记牌仅累计成功打出的牌，重放后保持一致，读取结果不能篡改牌局")
    void publicCountsSurviveReplay() {
        Table table = threeBots(1340);
        service.bid(table.id(), 0, 1340, 3);
        HandState state = table.hand().state();
        Card first = state.handOf(0).getFirst();
        service.play(table.id(), 0, 1340, List.of(first.code()));
        assertThatThrownBy(() -> service.play(table.id(), 1, 1341, List.of(first.code())))
                .isInstanceOf(BizException.class);
        service.pass(table.id(), 1, 1341);
        int[] expected = new int[Card.RANK_BIG_JOKER + 1];
        expected[first.rank()] = 1;
        state.playedRankCounts()[first.rank()] = 99;
        assertThat(state.playedRankCounts()).containsExactly(expected);
        var fresh = new TestableTableService(new TableRegistry(), new DealPipeline(WinRateTable.empty()));
        fresh.restore(TableSnapshot.of(table));
        assertThat(fresh.tables().getFirst().hand().state().playedRankCounts()).containsExactly(expected);
    }

    @Test
    @DisplayName("匹配桌等待超时后自动补满机器人")
    void autoFillsMatchableTable() {
        TableService.JoinResult joined = service.quickJoin(1400, "A", 1, "s1");
        Table table = find(joined.view().tableId());
        table.setWaitingSince(service.clock() - 16_000);

        service.tick(service.clock());

        assertThat(table.occupiedCount()).isEqualTo(3);
        assertThat(table.seats().stream().filter(Seat::robot).count()).isEqualTo(2);
    }

    @Test
    @DisplayName("私有桌和关闭开关时不会自动补机器人")
    void privateTableDoesNotAutoFill() {
        Table privateTable = service.createTable(1);
        service.join(privateTable.id(), 1500, "A", "s1");
        privateTable.setWaitingSince(service.clock() - 16_000);
        service.tick(service.clock());
        assertThat(privateTable.occupiedCount()).isEqualTo(1);

        RoomSettings disabled = new RoomSettings();
        disabled.setBotFillEnabled(false);
        TestableTableService noFill = new TestableTableService(new TableRegistry(),
                new DealPipeline(WinRateTable.empty()), disabled);
        TableService.JoinResult joined = noFill.quickJoin(1501, "B", 1, "s2");
        Table matchable = noFill.tables().get(0);
        matchable.setWaitingSince(noFill.clock() - 16_000);
        noFill.tick(noFill.clock());
        assertThat(joined.view().tableId()).isEqualTo(matchable.id());
        assertThat(matchable.occupiedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("不能操作别人的座位")
    void rejectsActingOnAnotherSeat() {
        Table table = threeBots(1600);

        assertThatThrownBy(() -> service.bid(table.id(), 0, uid(table, 1), 3))
                .isInstanceOf(com.wz.common.exception.BizException.class);
    }

    @Test
    @DisplayName("对局中离开保留手牌并转为机器人，结算后清空座位")
    void leaveDuringPlayKeepsHandAndVacatesAfterSettle() {
        TableService.JoinResult joined = service.startPractice(1700, "A", 1, BotLevel.NORMAL);
        Table table = find(joined.view().tableId());
        service.ready(table.id(), joined.seat(), 1700, true);
        int handSize = table.hand().state().handSizeOf(joined.seat());

        service.leave(table.id(), joined.seat(), 1700);

        assertThat(table.status()).isEqualTo(TableStatus.PLAYING);
        assertThat(table.seat(joined.seat()).robot()).isTrue();
        assertThat(table.seat(joined.seat()).left()).isTrue();
        assertThat(table.hand().state().handSizeOf(joined.seat())).isEqualTo(handSize);

        int steps = 0;
        while (steps++ < 600 && table.status() != TableStatus.SETTLE) {
            service.advance(1_000);
            service.tick(service.clock());
        }

        assertThat(table.status()).isEqualTo(TableStatus.SETTLE);
        assertThat(table.seat(joined.seat()).occupied()).isFalse();
    }

    @Test
    @DisplayName("恢复快照时离座玩家保持离线托管，只有系统机器人自动在线")
    void restoredTrusteeStaysOfflineUntilReconnect() {
        var joined = service.startPractice(1750, "A", 1, BotLevel.NORMAL);
        long tableId = joined.view().tableId();
        int seatNo = joined.seat();
        service.ready(tableId, seatNo, 1750, true);
        service.leave(tableId, seatNo, 1750);
        TableSnapshot snapshot = TableSnapshot.of(find(tableId));
        assertThat(snapshot.seats().get(seatNo).online()).isFalse();

        var fresh = new TestableTableService(new TableRegistry(), new DealPipeline(WinRateTable.empty()));
        fresh.restore(snapshot);

        Table table = fresh.tables().get(0);
        Seat player = table.seat(seatNo);
        assertThat(player.left()).isTrue();
        assertThat(player.robot()).isTrue();
        assertThat(fresh.view(tableId).seats().get(seatNo).online()).isFalse();
        assertThat(table.hasOnlineHuman()).isFalse();
        assertThat(table.seats()).filteredOn(seat -> seat.userId() < 0)
                .hasSize(2).allMatch(Seat::online);

        fresh.reconnect(tableId, seatNo, 1750, "s-new");
        long manualDeadline = fresh.clock() + 20_000;
        assertThat(fresh.view(tableId).deadline()).isEqualTo(manualDeadline);
        fresh.advance(1_000);
        fresh.reconnect(tableId, seatNo, 1750, "s-again");
        assertThat(fresh.view(tableId).deadline()).isEqualTo(manualDeadline);
        assertThat(player.online()).isTrue();
        assertThat(player.robot()).isFalse();
        assertThat(player.left()).isFalse();
    }

    @Test
    @DisplayName("重连会取消离开与托管标记")
    void reconnectCancelsLeave() {
        TableService.JoinResult joined = service.startPractice(1800, "A", 1, BotLevel.NORMAL);
        Table table = find(joined.view().tableId());
        service.ready(table.id(), joined.seat(), 1800, true);
        service.leave(table.id(), joined.seat(), 1800);

        service.join(table.id(), 1800, "A", "s-new");

        Seat seat = table.seat(joined.seat());
        assertThat(seat.left()).isFalse();
        assertThat(seat.robot()).isFalse();
        assertThat(seat.online()).isTrue();
    }

    @Test
    @DisplayName("结束托管后恢复手动出牌并重新计时")
    void cancelTrusteeResumesManualPlay() {
        TableService.JoinResult joined = service.startPractice(2000, "A", 1, BotLevel.NORMAL);
        Table table = find(joined.view().tableId());
        service.ready(table.id(), joined.seat(), 2000, true);
        service.bid(table.id(), 0, 2000, 3);

        Seat seat = table.seat(joined.seat());
        seat.setRobot(true);
        seat.increaseTimeout();
        seat.increaseTimeout();
        service.advance(1_000);

        service.cancelTrustee(table.id(), joined.seat(), 2000);

        assertThat(seat.robot()).isFalse();
        assertThat(seat.timeoutCount()).isZero();
        assertThat(table.hand().turnDeadline()).isGreaterThan(service.clock() + 5_000);
    }

    @Test
    @DisplayName("未托管时不能结束托管")
    void cancelTrusteeRejectsManualSeat() {
        Table table = threeBots(2100);

        assertThatThrownBy(() -> service.cancelTrustee(table.id(), 0, uid(table, 0)))
                .isInstanceOf(com.wz.common.exception.BizException.class);
    }

    @Test
    @DisplayName("真人加入等待桌时可以顶掉机器人")
    void humanReplacesBotInWaitingTable() {
        TableService.JoinResult first = service.quickJoin(1900, "A", 1, "s1");
        Table table = find(first.view().tableId());
        service.addBot(table.id(), "机器人一号");
        service.addBot(table.id(), "机器人二号");
        int botSeat = table.firstBotSeat().orElseThrow().no();

        TableService.JoinResult joined = service.joinByCode(table.roomCode(), 1901, "C", "s3");

        assertThat(joined.seat()).isEqualTo(botSeat);
        assertThat(table.humanCount()).isEqualTo(2);
        assertThat(table.seat(botSeat).userId()).isEqualTo(1901L);
    }

    @Test
    @DisplayName("房号固定 6 位且存活桌内不重复")
    void roomCodesAreSixDigitsAndUnique() {
        for (int index = 0; index < 30; index++) {
            Table table = service.createTable(1);
            assertThat(table.roomCode()).matches("\\d{6}");
        }

        long distinct = service.tables().stream().map(Table::roomCode).distinct().count();
        assertThat(distinct).isEqualTo(service.tables().size());
    }

    @Test
    @DisplayName("二次快照恢复保留先前动作流水")
    void restorePreservesActionsAcrossRestores() {
        Table table = threeBots(2300);
        service.bid(table.id(), 0, uid(table, 0), 3);
        String firstCard = table.hand().state().handOf(0).get(0).code();
        service.play(table.id(), 0, uid(table, 0), List.of(firstCard));

        com.wz.room.snapshot.TableSnapshot snap1 = com.wz.room.snapshot.TableSnapshot.of(table);
        TestableTableService second = new TestableTableService(new TableRegistry(),
                new DealPipeline(WinRateTable.empty()));
        second.restore(snap1);

        Table restored1 = second.tables().get(0);
        assertThat(restored1.hand().actions()).hasSize(2);
        second.pass(restored1.id(), 1, restored1.seat(1).userId());

        com.wz.room.snapshot.TableSnapshot snap2 = com.wz.room.snapshot.TableSnapshot.of(restored1);
        TestableTableService third = new TestableTableService(new TableRegistry(),
                new DealPipeline(WinRateTable.empty()));
        third.restore(snap2);

        assertThat(third.tables().get(0).hand().actions()).hasSize(3);
    }

    @Test
    @DisplayName("练习桌不扣底注且结算不写入蛙币流水与排行榜")
    void practiceSkipsCoinLedgerAndScoreBoard() {
        java.util.concurrent.atomic.AtomicInteger recorded = new java.util.concurrent.atomic.AtomicInteger();
        com.wz.score.CoinLedger spyLedger = new com.wz.score.CoinLedger() {
            @Override
            public int balanceOf(long userId) {
                return Integer.MAX_VALUE;
            }

            @Override
            public void ensureBalance(long userId, int amount) {
            }

            @Override
            public void chargeEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {
                recorded.incrementAndGet();
            }

            @Override
            public void refundEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {
            }

            @Override
            public void settle(long userId, long handId, int delta) {
                recorded.incrementAndGet();
            }

            @Override
            public int recharge(long userId, long orderId, int coin, String remark) {
                return 0;
            }

            @Override
            public int adjust(long userId, int delta, String operator, String remark) {
                return 0;
            }

            @Override
            public int grantInitial(long userId) {
                return 0;
            }

            @Override
            public List<com.wz.score.CoinLedger.Entry> recent(long userId, int limit) {
                return List.of();
            }
        };
        TableService custom = new TableService(new TableRegistry(), new DealPipeline(WinRateTable.empty()),
                DealPolicyProvider.empty(), KillSwitch.alwaysOn(),
                GameRepository.noop(), TableBroadcaster.noop(), spyLedger,
                com.wz.room.snapshot.TableSnapshotStore.noop(),
                com.wz.room.cluster.TableLock.none(), new RoomSettings());
        TableService.JoinResult joined = custom.startPractice(2400, "P", 1, BotLevel.NORMAL);
        Table table = custom.tables().get(0);
        custom.chat(table.id(), joined.seat(), 2400, "倒茶");

        custom.ready(table.id(), joined.seat(), 2400, true);
        custom.bid(table.id(), 0, table.seat(0).userId(), 3);
        int steps = 0;
        while (steps++ < 600 && table.status() != TableStatus.SETTLE) {
            custom.tick(System.currentTimeMillis() + steps * 25_000L);
        }
        assertThat(table.status()).isEqualTo(TableStatus.SETTLE);
        assertThat(recorded.get()).isZero();
    }

    @Test
    @DisplayName("人机局不按真实资金结算，杜绝机器人虚拟输分凭空增发")
    void botFilledTableIsNotRealMoney() throws Exception {
        Table humanTable = new Table(9L, "H1", 5, 3, false, BotLevel.NORMAL);
        humanTable.seat(0).occupy(2401L, "P", "s1");
        humanTable.seat(1).occupy(2402L, "Q", "s2");
        humanTable.seat(2).occupy(2403L, "R", "s3");
        assertThat(invokeRealMoney(humanTable)).isTrue();

        Table botTable = new Table(10L, "H2", 5, 3, false, BotLevel.NORMAL);
        botTable.seat(0).occupy(2401L, "P", "s1");
        botTable.seat(1).occupy(-2L, "机器人", null);
        botTable.seat(2).occupy(-3L, "机器人", null);
        assertThat(invokeRealMoney(botTable)).isFalse();

        Table practice = new Table(11L, "H3", 5, 3, false, BotLevel.NORMAL, true);
        practice.seat(0).occupy(2401L, "P", "s1");
        practice.seat(1).occupy(2402L, "Q", "s2");
        practice.seat(2).occupy(2403L, "R", "s3");
        assertThat(invokeRealMoney(practice)).isFalse();
    }

    private boolean invokeRealMoney(Table table) throws Exception {
        var method = TableService.class.getDeclaredMethod("realMoneyTable", Table.class);
        method.setAccessible(true);
        return (boolean) method.invoke(service, table);
    }

    @Test
    @DisplayName("对局中仅公开 seedCommit，结算后才揭示 serverSeed 且可通过承诺校验")
    void exposesSeedCommitDuringPlayAndRevealsSeedOnlyAtSettle() {
        Table table = threeBots(2500);
        TableView bidding = service.view(table.id());
        assertThat(bidding.roundNo()).isEqualTo(1);
        assertThat(bidding.seedCommit()).hasSize(64);
        assertThat(bidding.serverSeed()).isNull();
        assertThat(bidding.swaps()).isEmpty();

        service.bid(table.id(), 0, uid(table, 0), 3);
        TableView playing = service.view(table.id());
        assertThat(playing.seedCommit()).isEqualTo(bidding.seedCommit());
        assertThat(playing.serverSeed()).isNull();
        assertThat(playing.swaps()).isEmpty();

        playToSettle(table);

        TableView settled = service.view(table.id());
        assertThat(settled.status()).isEqualTo("SETTLE");
        assertThat(settled.seedCommit()).isEqualTo(bidding.seedCommit());
        assertThat(settled.serverSeed()).hasSize(64);
        assertThat(com.wz.deal.CommitReveal.verify(settled.serverSeed(), settled.seedCommit())).isTrue();
    }

    @Test
    @DisplayName("开启 AI 伪装时，匹配桌补位隐藏机器人标识且使用自然昵称，练习桌保持机器人标识")
    void disguisesBotsOnMatchableTableButKeepsPracticeBotLabels() throws Exception {
        RoomSettings settings = new RoomSettings();
        settings.setBotFillEnabled(true);
        settings.setBotFillSeconds(5);
        TestableTableService disguisedService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()), settings);
        disguisedService.setBotPersonaProvider(new com.wz.common.bot.BotPersonaProvider() {
            private final List<String> names = List.of("晚风拂柳", "清茶半盏", "阿杰爱打牌");

            @Override
            public boolean isTableDisguiseEnabled(String gameCode) {
                return "ddzz".equals(gameCode);
            }

            @Override
            public java.util.Optional<Persona> pickForTable(String gameCode, java.util.Collection<String> excluded) {
                return names.stream()
                        .filter(n -> !excluded.contains(n))
                        .findFirst()
                        .map(n -> new Persona(9001L, n, "BOLD"));
            }
        });

        TableService.JoinResult matchJoined = disguisedService.quickJoin(7701L, "真人测试", 1, "sess-1");
        disguisedService.advance(6_000L);
        disguisedService.tick(disguisedService.clock());

        TableView matchView = disguisedService.view(matchJoined.view().tableId());
        assertThat(matchView.seats()).hasSize(3);
        assertThat(matchView.seats()).allSatisfy(seat -> {
            assertThat(seat.occupied()).isTrue();
            assertThat(seat.aiBot()).isFalse();
            assertThat(seat.robot()).isFalse();
            assertThat(seat.nickname()).doesNotStartWith("机器人");
        });
        Table matchTable = disguisedService.tables().stream()
                .filter(t -> t.id() == matchJoined.view().tableId())
                .findFirst().orElseThrow();
        assertThat(matchTable.seat(1).disguised()).isTrue();
        assertThat(matchTable.seat(1).robot()).isTrue();
        assertThat(matchTable.seat(1).botStyle()).isEqualTo(BotStyle.BOLD);
        var fresh = new TestableTableService(new TableRegistry(), new DealPipeline(WinRateTable.empty()));
        fresh.restore(TableSnapshot.of(matchTable));
        assertThat(fresh.tables().getFirst().seat(1).botStyle()).isEqualTo(BotStyle.BOLD);
        var replacement = disguisedService.join(matchTable.id(), 7703L, "新玩家", "s3");
        assertThat(matchTable.seat(replacement.seat()).botStyle()).isEqualTo(BotStyle.NORMAL);

        // 练习桌必须保留机器人标识与名称，兼容既有行为与 E2E
        TableService.JoinResult practiceJoined = disguisedService.startPractice(7702L, "练习玩家", 1, BotLevel.NORMAL);
        TableView practiceView = practiceJoined.view();
        long botCount = practiceView.seats().stream()
                .filter(s -> s.aiBot() && s.nickname().startsWith("机器人"))
                .count();
        assertThat(botCount).isEqualTo(2);
    }

    @Test
    @DisplayName("快速匹配按玩法模式隔离，同底分不同模式不合桌，同模式合并入同一张桌")
    void quickJoinIsolatesGameMode() {
        TableService.JoinResult classic1 = service.quickJoin(8101L, "C1", 1, "sc1", GameMode.CLASSIC);
        TableService.JoinResult noShuffle1 = service.quickJoin(8102L, "N1", 1, "sn1", GameMode.NO_SHUFFLE);
        TableService.JoinResult noShuffle2 = service.quickJoin(8103L, "N2", 1, "sn2", GameMode.NO_SHUFFLE);
        TableService.JoinResult classic2 = service.quickJoin(8104L, "C2", 1, "sc2", GameMode.CLASSIC);

        assertThat(classic1.view().gameMode()).isEqualTo("CLASSIC");
        assertThat(noShuffle1.view().gameMode()).isEqualTo("NO_SHUFFLE");
        assertThat(noShuffle1.view().tableId()).isNotEqualTo(classic1.view().tableId());
        assertThat(noShuffle2.view().tableId()).isEqualTo(noShuffle1.view().tableId());
        assertThat(classic2.view().tableId()).isEqualTo(classic1.view().tableId());
    }

    @Test
    @DisplayName("练习场与好友房支持不洗牌模式并可完整打到结算")
    void practiceAndFriendRoomSupportNoShuffle() {
        TableService.JoinResult practice = service.startPractice(8201L, "练", 1, BotLevel.NORMAL, GameMode.NO_SHUFFLE);
        assertThat(practice.view().gameMode()).isEqualTo("NO_SHUFFLE");
        Table practiceTable = find(practice.view().tableId());
        assertThat(practiceTable.gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        service.ready(practiceTable.id(), practice.seat(), 8201L, true);
        playToSettle(practiceTable);
        assertThat(service.view(practiceTable.id()).status()).isEqualTo("SETTLE");
        assertThat(service.view(practiceTable.id()).gameMode()).isEqualTo("NO_SHUFFLE");

        TableService.JoinResult friend = service.createFriendRoom(8202L, "友1", 2, GameMode.NO_SHUFFLE);
        assertThat(friend.view().gameMode()).isEqualTo("NO_SHUFFLE");
        Table friendTable = find(friend.view().tableId());
        assertThat(friendTable.gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        service.joinByCode(friend.view().roomCode(), 8203L, "友2", "sf2");
        service.joinByCode(friend.view().roomCode(), 8204L, "友3", "sf3");
        for (int seat = 0; seat < 3; seat++) {
            service.ready(friendTable.id(), seat, uid(friendTable, seat), true);
        }
        assertThat(friendTable.hand().deal().gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        playToSettle(friendTable);
        assertThat(service.view(friendTable.id()).status()).isEqualTo("SETTLE");
    }

    @Test
    @DisplayName("TableSnapshot JSON 往返与缺省 gameMode 兼容恢复")
    void snapshotJsonRoundTripAndLegacyFallback() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Table table = service.createTable(1, GameMode.NO_SHUFFLE);
        for (int i = 0; i < 3; i++) {
            service.join(table.id(), 8300L + i, "U" + i, "s" + i);
        }
        for (int i = 0; i < 3; i++) {
            service.ready(table.id(), i, uid(table, i), true);
        }
        service.bid(table.id(), 0, uid(table, 0), 3);
        String firstCard = table.hand().state().handOf(0).get(0).code();
        service.play(table.id(), 0, uid(table, 0), List.of(firstCard));

        TableSnapshot snapshot = TableSnapshot.of(table);
        String json = mapper.writeValueAsString(snapshot);
        assertThat(json).contains("\"gameMode\":\"NO_SHUFFLE\"");

        TableSnapshot decoded = mapper.readValue(json, TableSnapshot.class);
        assertThat(decoded.gameMode()).isEqualTo(GameMode.NO_SHUFFLE);

        TestableTableService freshNoShuffle = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()));
        freshNoShuffle.restore(decoded);
        Table restored = freshNoShuffle.tables().get(0);
        assertThat(restored.gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        assertThat(restored.hand().deal().gameMode()).isEqualTo(GameMode.NO_SHUFFLE);
        for (int seat = 0; seat < 3; seat++) {
            assertThat(restored.hand().state().handOf(seat))
                    .isEqualTo(table.hand().state().handOf(seat));
        }

        // Legacy JSON missing gameMode defaults to CLASSIC
        com.fasterxml.jackson.databind.node.ObjectNode legacyTree =
                (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(json);
        legacyTree.remove("gameMode");
        TableSnapshot legacyDecoded = mapper.treeToValue(legacyTree, TableSnapshot.class);
        assertThat(legacyDecoded.gameMode()).isEqualTo(GameMode.CLASSIC);

        Table classicTable = threeBots(8400);
        service.bid(classicTable.id(), 0, uid(classicTable, 0), 3);
        TableSnapshot classicSnap = TableSnapshot.of(classicTable);
        com.fasterxml.jackson.databind.node.ObjectNode classicLegacyTree =
                (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(classicSnap);
        classicLegacyTree.remove("gameMode");
        TableSnapshot restoredLegacySnap = mapper.treeToValue(classicLegacyTree, TableSnapshot.class);
        assertThat(restoredLegacySnap.gameMode()).isEqualTo(GameMode.CLASSIC);

        TestableTableService freshClassic = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()));
        freshClassic.restore(restoredLegacySnap);
        Table restoredClassic = freshClassic.tables().get(0);
        assertThat(restoredClassic.gameMode()).isEqualTo(GameMode.CLASSIC);
        for (int seat = 0; seat < 3; seat++) {
            assertThat(restoredClassic.hand().state().handOf(seat))
                    .isEqualTo(classicTable.hand().state().handOf(seat));
        }
    }

    @Test
    @DisplayName("GameMode.parse 解析合法与非法模式值")
    void gameModeParseValidAndInvalid() {
        assertThat(GameMode.parse(null)).isEqualTo(GameMode.CLASSIC);
        assertThat(GameMode.parse("")).isEqualTo(GameMode.CLASSIC);
        assertThat(GameMode.parse("   ")).isEqualTo(GameMode.CLASSIC);
        assertThat(GameMode.parse("classic")).isEqualTo(GameMode.CLASSIC);
        assertThat(GameMode.parse("NO_SHUFFLE")).isEqualTo(GameMode.NO_SHUFFLE);
        assertThat(GameMode.parse(" noShuffle ")).isEqualTo(GameMode.NO_SHUFFLE);
        assertThat(GameMode.parseOrDefault("UNKNOWN")).isEqualTo(GameMode.CLASSIC);
        assertThat(GameMode.parseOrDefault("no_shuffle")).isEqualTo(GameMode.NO_SHUFFLE);

        assertThatThrownBy(() -> GameMode.parse("TURBO"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    @DisplayName("同优先级多真人同桌按轮次轮转目标座位，消除 0 号位独占偏置")
    void multiHumanPolicySelectionRotatesTargetSeatAcrossRounds() {
        DealPolicy allPolicy = new DealPolicy(101L, "全服轮转", "ddzz", DealPolicy.MODE_ALL,
                "ALL", null, 0.55, 0.70, 1.0, 4, 20, 20, 100, 10, true);
        PolicyRecordingRepository repo = new PolicyRecordingRepository();
        TestableTableService policyService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()),
                () -> List.of(allPolicy), repo);

        Table table = policyService.createTable(1, GameMode.CLASSIC);
        for (int i = 0; i < 3; i++) {
            policyService.join(table.id(), 9100L + i, "H" + i, "sh" + i);
        }

        java.util.List<Integer> hitSeats = new java.util.ArrayList<>();
        for (int r = 1; r <= 3; r++) {
            for (int i = 0; i < 3; i++) {
                policyService.ready(table.id(), i, 9100L + i, true);
            }
            hitSeats.add(repo.savedHands.get(repo.savedHands.size() - 1).targetSeat());
            playToSettle(policyService, table);
        }

        // round 1 -> seat 2 ((1+2)%3==0), round 2 -> seat 1 ((2+1)%3==0), round 3 -> seat 0 ((3+0)%3==0)
        assertThat(hitSeats).containsExactly(2, 1, 0);
        assertThat(repo.savedHands).allSatisfy(h -> assertThat(h.policyId()).isEqualTo(101L));
    }

    @Test
    @DisplayName("非 0 号位命中更高优先级策略时覆盖 0 号位")
    void higherPrioritySeatOverridesSeatZero() {
        DealPolicy seatZeroLowPriority = new DealPolicy(201L, "低优", "ddzz", DealPolicy.MODE_ALL,
                "USER", "9200", 0.55, 0.70, 1.0, 4, 20, 5, 100, 50, true);
        DealPolicy seatTwoHighPriority = new DealPolicy(202L, "高优", "ddzz", DealPolicy.MODE_ALL,
                "USER", "9202", 0.55, 0.70, 1.0, 4, 20, 5, 100, 5, true);
        PolicyRecordingRepository repo = new PolicyRecordingRepository();
        TestableTableService policyService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()),
                () -> List.of(seatZeroLowPriority, seatTwoHighPriority), repo);

        Table table = policyService.createTable(1, GameMode.CLASSIC);
        for (int i = 0; i < 3; i++) {
            policyService.join(table.id(), 9200L + i, "P" + i, "sp" + i);
        }
        for (int i = 0; i < 3; i++) {
            policyService.ready(table.id(), i, 9200L + i, true);
        }

        SavedHand saved = repo.savedHands.get(0);
        assertThat(saved.policyId()).isEqualTo(202L);
        assertThat(saved.targetSeat()).isEqualTo(2);
    }

    @Test
    @DisplayName("开局策略按 CLASSIC/NO_SHUFFLE/ALL 模式精确过滤")
    void startHandFiltersPoliciesByTableGameMode() {
        DealPolicy classicOnly = new DealPolicy(301L, "经典专用", "ddzz", DealPolicy.MODE_CLASSIC,
                "USER", "9301", 0.55, 0.70, 1.0, 4, 20, 5, 100, 10, true);
        DealPolicy noShuffleOnly = new DealPolicy(302L, "不洗牌专用", "ddzz", DealPolicy.MODE_NO_SHUFFLE,
                "USER", "9301", 0.55, 0.70, 1.0, 4, 20, 5, 100, 10, true);
        DealPolicy fallbackAll = new DealPolicy(303L, "通用兜底", "ddzz", DealPolicy.MODE_ALL,
                "USER", "9302", 0.55, 0.70, 1.0, 4, 20, 5, 100, 50, true);
        PolicyRecordingRepository repo = new PolicyRecordingRepository();
        TestableTableService policyService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()),
                () -> List.of(classicOnly, noShuffleOnly, fallbackAll), repo);

        Table classicTable = policyService.createTable(1, GameMode.CLASSIC);
        policyService.join(classicTable.id(), 9301L, "U1", "sc1");
        policyService.join(classicTable.id(), 9302L, "U2", "sc2");
        policyService.join(classicTable.id(), 9303L, "U3", "sc3");
        for (int i = 0; i < 3; i++) {
            policyService.ready(classicTable.id(), i, 9301L + i, true);
        }

        Table noShuffleTable = policyService.createTable(1, GameMode.NO_SHUFFLE);
        policyService.join(noShuffleTable.id(), 9301L, "U1", "sn1");
        policyService.join(noShuffleTable.id(), 9302L, "U2", "sn2");
        policyService.join(noShuffleTable.id(), 9303L, "U3", "sn3");
        for (int i = 0; i < 3; i++) {
            policyService.ready(noShuffleTable.id(), i, 9301L + i, true);
        }

        Table allOnlyTable = policyService.createTable(1, GameMode.NO_SHUFFLE);
        policyService.join(allOnlyTable.id(), 9302L, "U2", "sa2");
        policyService.join(allOnlyTable.id(), 9304L, "U4", "sa4");
        policyService.join(allOnlyTable.id(), 9305L, "U5", "sa5");
        for (int i = 0; i < 3; i++) {
            policyService.ready(allOnlyTable.id(), i, allOnlyTable.seat(i).userId(), true);
        }

        assertThat(repo.savedHands).hasSize(3);
        assertThat(repo.savedHands.get(0).policyId()).isEqualTo(301L);
        assertThat(repo.savedHands.get(1).policyId()).isEqualTo(302L);
        assertThat(repo.savedHands.get(2).policyId()).isEqualTo(303L);
    }

    @Test
    @DisplayName("注入 UserPolicyStatsStore 后跨桌累计局数与冷却/日配额持久生效")
    void userPolicyStatsStorePersistsCooldownAcrossTables() {
        DealPolicy newbieOnce = new DealPolicy(401L, "新手1次", "ddzz", DealPolicy.MODE_ALL,
                "NEWBIE", "5", 0.55, 0.70, 1.0, 4, 10, 1, 10, 10, true);
        PolicyRecordingRepository repo = new PolicyRecordingRepository();
        TestableTableService policyService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()),
                () -> List.of(newbieOnce), repo);
        policyService.setUserPolicyStatsStore(UserPolicyStatsStore.inMemory());

        // 第一张桌（练习桌）：9401 首次开局命中 401
        TableService.JoinResult first = policyService.startPractice(9401L, "N1", 1, BotLevel.NORMAL);
        Table table1 = policyService.tables().stream()
                .filter(t -> t.id() == first.view().tableId()).findFirst().orElseThrow();
        policyService.ready(table1.id(), first.seat(), 9401L, true);
        assertThat(repo.savedHands.get(0).policyId()).isEqualTo(401L);
        assertThat(repo.savedHands.get(0).targetSeat()).isEqualTo(first.seat());

        // 换到全新第二张桌：Seat 状态全新，但 UserPolicyStatsStore 记住冷却窗口已满，不得再命中
        TableService.JoinResult second = policyService.startPractice(9401L, "N1", 1, BotLevel.NORMAL);
        Table table2 = policyService.tables().stream()
                .filter(t -> t.id() == second.view().tableId()).findFirst().orElseThrow();
        policyService.ready(table2.id(), second.seat(), 9401L, true);
        assertThat(repo.savedHands.get(1).policyId()).isNull();
        assertThat(repo.savedHands.get(1).targetSeat()).isEqualTo(-1);
    }

    @Test
    @DisplayName("匹配桌默认启用 HARD 难度并透传伪装 AI 风格，快照 JSON 往返与旧快照缺省字段兼容")
    void disguisedBotStylePropagatesAndSurvivesSnapshot() throws Exception {
        RoomSettings settings = new RoomSettings();
        settings.setBotFillEnabled(true);
        settings.setBotFillSeconds(5);
        TestableTableService disguisedService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()), settings);
        disguisedService.setBotPersonaProvider(new com.wz.common.bot.BotPersonaProvider() {
            private final List<Persona> personas = List.of(
                    new Persona(9501L, "牌局常客", "BOLD"),
                    new Persona(9502L, "清茶半盏", "CONSERVATIVE")
            );

            @Override
            public boolean isTableDisguiseEnabled(String gameCode) {
                return "ddzz".equals(gameCode);
            }

            @Override
            public java.util.Optional<Persona> pickForTable(String gameCode, java.util.Collection<String> excluded) {
                return personas.stream().filter(p -> !excluded.contains(p.nickname())).findFirst();
            }
        });

        TableService.JoinResult joined = disguisedService.quickJoin(9601L, "真人测试", 1, "sess-style");
        disguisedService.advance(6_000L);
        disguisedService.tick(disguisedService.clock());

        Table table = disguisedService.tables().stream()
                .filter(t -> t.id() == joined.view().tableId()).findFirst().orElseThrow();
        assertThat(table.botLevel()).isEqualTo(BotLevel.HARD);
        assertThat(table.seat(1).botStyle()).isEqualTo(BotStyle.BOLD);
        assertThat(table.seat(2).botStyle()).isEqualTo(BotStyle.CONSERVATIVE);

        ObjectMapper mapper = new ObjectMapper();
        TableSnapshot snap = TableSnapshot.of(table);
        String json = mapper.writeValueAsString(snap);
        assertThat(json).contains("\"botStyle\":\"BOLD\"").contains("\"botStyle\":\"CONSERVATIVE\"");

        TestableTableService restoredService = new TestableTableService(
                new TableRegistry(), new DealPipeline(WinRateTable.empty()));
        restoredService.restore(mapper.readValue(json, TableSnapshot.class));
        Table restored = restoredService.tables().get(0);
        assertThat(restored.botLevel()).isEqualTo(BotLevel.HARD);
        assertThat(restored.seat(1).botStyle()).isEqualTo(BotStyle.BOLD);
        assertThat(restored.seat(2).botStyle()).isEqualTo(BotStyle.CONSERVATIVE);

        // 兼容旧版快照（SeatSnapshot 中不含 botStyle 字段）默认回退到 NORMAL
        com.fasterxml.jackson.databind.node.ObjectNode legacyTree =
                (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(json);
        for (var seatNode : legacyTree.get("seats")) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) seatNode).remove("botStyle");
        }
        TableSnapshot legacySnap = mapper.treeToValue(legacyTree, TableSnapshot.class);
        assertThat(legacySnap.seats()).allSatisfy(s -> assertThat(s.botStyle()).isEqualTo(BotStyle.NORMAL));
    }

    private void playToSettle(TableService targetService, Table table) {
        RuleBotStrategy bot = new RuleBotStrategy(BotLevel.NORMAL, 42L);
        for (int steps = 0; steps < 600; steps++) {
            TableView view = targetService.view(table.id());
            if ("SETTLE".equals(view.status())) {
                return;
            }
            int seat = view.currentSeat();
            if ("BIDDING".equals(view.status())) {
                targetService.bid(table.id(), seat, uid(table, seat), 3);
                continue;
            }
            HandState state = table.hand().state();
            int[] sizes = {state.handSizeOf(0), state.handSizeOf(1), state.handSizeOf(2)};
            Play choice = bot.choose(new BotContext(seat, state.handOf(seat), state.lastPlay(),
                    state.lastPlaySeat(), state.landlordSeat(), sizes));
            if (choice.isPass()) {
                targetService.pass(table.id(), seat, uid(table, seat));
            } else {
                targetService.play(table.id(), seat, uid(table, seat),
                        choice.cards().stream().map(Card::code).toList());
            }
        }
    }

    private record SavedHand(Long policyId, int targetSeat) {
    }

    private static final class PolicyRecordingRepository implements GameRepository {
        private final java.util.List<SavedHand> savedHands = new java.util.ArrayList<>();

        @Override
        public long saveHand(long tableId, int roundNo, int baseScore, com.wz.deal.DealResult deal,
                             Long policyId, long[] userIds) {
            return saveHand(tableId, roundNo, baseScore, deal, policyId, -1, userIds);
        }

        @Override
        public long saveHand(long tableId, int roundNo, int baseScore, com.wz.deal.DealResult deal,
                             Long policyId, int targetSeat, long[] userIds) {
            savedHands.add(new SavedHand(policyId, targetSeat));
            return savedHands.size();
        }

        @Override
        public void saveBid(long handId, int seq, int seat, int score, String source) {
        }

        @Override
        public void savePlay(long handId, int seq, int seat, Play play, String source) {
        }

        @Override
        public void settleHand(long handId, int landlordSeat, int winnerSeat, int multiplier, int[] deltas) {
        }
    }

    private Table find(long tableId) {
        return service.tables().stream()
                .filter(table -> table.id() == tableId)
                .findFirst()
                .orElseThrow();
    }

    private static final class TestableTableService extends TableService {

        private long clock = 1_000_000L;

        private TestableTableService(TableRegistry registry, DealPipeline pipeline) {
            this(registry, pipeline, new RoomSettings());
        }

        private TestableTableService(TableRegistry registry, DealPipeline pipeline, RoomSettings settings) {
            this(registry, pipeline, DealPolicyProvider.empty(), GameRepository.noop(), settings);
        }

        private TestableTableService(TableRegistry registry, DealPipeline pipeline,
                                     DealPolicyProvider policyProvider, GameRepository repository) {
            this(registry, pipeline, policyProvider, repository, new RoomSettings());
        }

        private TestableTableService(TableRegistry registry, DealPipeline pipeline,
                                     DealPolicyProvider policyProvider, GameRepository repository,
                                     RoomSettings settings) {
            super(registry, pipeline, policyProvider, KillSwitch.alwaysOn(),
                    repository, TableBroadcaster.noop(),
                    com.wz.score.CoinLedger.noop(),
                    com.wz.room.snapshot.TableSnapshotStore.noop(),
                    com.wz.room.cluster.TableLock.none(), settings);
        }

        @Override
        protected long now() {
            return clock;
        }

        long clock() {
            return clock;
        }

        void advance(long millis) {
            clock += millis;
        }
    }
}
