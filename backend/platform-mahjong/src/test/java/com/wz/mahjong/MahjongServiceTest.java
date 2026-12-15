package com.wz.mahjong;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MahjongServiceTest {
    @Test
    void restartRestoresPrivateHandsAndRoomIndexAndDissolutionRemovesIt() {
        var db = new org.h2.jdbcx.JdbcDataSource();
        db.setURL("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(db);
        jdbc.execute("CREATE TABLE mahjong_table_snapshot(table_id BIGINT PRIMARY KEY, state_json TEXT, updated_at TIMESTAMP)");
        var store = new MahjongSnapshots(jdbc, new org.springframework.jdbc.datasource.DataSourceTransactionManager(db), 100);
        var users = new FakeCoinLedger(1000);
        users.balances.put(101L, 1000);
        var ids = new SnowflakeIdGenerator(1, 1);
        java.util.function.Supplier<MahjongService> restart = () -> {
            var service = new MahjongService(new InMemoryMahjongRepo(), fakeCatalog(true, false, 1, 100, 100_000),
                    users, ids, new MahjongBroadcaster());
            org.springframework.test.util.ReflectionTestUtils.setField(service, "snapshots", store);
            service.recover();
            return service;
        };
        var first = restart.get();
        var room = first.createFriendRoom(100L, "Tester", 5);
        var next = restart.get();
        assertEquals(room.tableId(), next.joinByCode(101L, "Guest", room.roomCode()).tableId());
        long id = Long.parseLong(room.tableId());
        var started = next.fillBotsAndStart(id, 100L);
        var after = restart.get();
        var restored = after.findActiveTableForUser(100L);
        assertEquals(started.seats().get(0).hand(), restored.seats().get(0).hand());
        assertTrue(restored.seats().get(1).hand().isEmpty());
        assertEquals(started.phase(), restored.phase());
        after.dissolveTable(id);
        assertNull(restart.get().findActiveTableForUser(100L));
    }

    @Test
    void snapshotContinuesTheOriginalWallAndHands() throws Exception {
        MahjongTable table = new MahjongTable(555, "123456", 2, true, false);
        table.seat(0).sit(123, "test", false, true);
        table.setStatus("PLAYING");
        var state = MahjongGameState.deal(666, table.nextRound(), 2, 300, 0, "ab".repeat(32), 1000);
        state.setEasyBots(true);
        table.setGame(state);
        state.discard(0, state.firstAutoDiscardTile(0), 1200);
        var restored = MahjongSnapshots.decode(MahjongSnapshots.encode(table));
        assertEquals(123L, restored.seat(0).userId());
        assertEquals(4, restored.seats().size());
        assertTrue(restored.game().easyBots());
        assertEquals(MahjongSnapshots.encode(table), MahjongSnapshots.encode(restored));
        assertEquals(state.turnDeadlineMs(), restored.game().turnDeadlineMs());
    }


    @Test
    void practiceTableHidesOpponentHandsUntilSettledAndSkipsCoins() {
        InMemoryMahjongRepo repo = new InMemoryMahjongRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        MahjongService service = new MahjongService(
                repo, fakeCatalog(true, false, 1, 100, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), new MahjongBroadcaster());

        MahjongService.MahjongTableView view = service.startPractice(100L, "Tester", 5);
        assertTrue(view.practice());
        assertEquals("PLAYING", view.status());
        assertNull(view.serverSeed());
        assertEquals(0, view.mySeat());
        assertFalse(view.seats().get(0).hand().isEmpty());
        assertTrue(view.seats().get(1).hand().isEmpty());
        assertEquals(1000, ledger.balanceOf(100L));

        // Play out via discard + tick
        long tableId = Long.parseLong(view.tableId());
        int guard = 0;
        while (!"SETTLED".equals(view.status()) && guard++ < 600) {
            if ("PLAYING".equals(view.phase()) && view.currentSeat() == view.mySeat()) {
                if (view.canZimo()) {
                    view = service.zimo(tableId, 100L);
                } else {
                    String tile = view.seats().get(view.mySeat()).hand().get(0);
                    view = service.discard(tableId, 100L, tile);
                }
            } else if ("CLAIMING".equals(view.phase()) && !view.pendingActions().isEmpty()) {
                String action = view.pendingActions().contains("HU") ? "HU" : "PASS";
                view = service.claim(tableId, 100L, action);
            } else {
                // Fast-forward bot delay in test by calling tick after small sleep or force
                try {
                    Thread.sleep(720);
                } catch (InterruptedException ignored) {
                }
                service.tick();
                view = service.tableView(tableId, 100L);
            }
        }
        assertEquals("SETTLED", view.status());
        assertNotNull(view.serverSeed());
        assertEquals(1000, ledger.balanceOf(100L));
        assertEquals(1, repo.matches.size());
    }

    @Test
    void disguisedBotsAppearAsHumansOnMatchableTable() {
        InMemoryMahjongRepo repo = new InMemoryMahjongRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        MahjongService service = new MahjongService(
                repo, fakeCatalog(true, false, 1, 100, 50_000), ledger,
                new SnowflakeIdGenerator(1, 1), new MahjongBroadcaster());
        service.setBotPersonaProvider(new com.wz.common.bot.BotPersonaProvider() {
            private final List<String> names = List.of("晚风拂柳", "清茶半盏", "阿杰爱打牌", "橘子汽水");

            @Override
            public boolean isTableDisguiseEnabled(String gameCode) {
                return "mahjong".equals(gameCode);
            }

            @Override
            public Optional<Persona> pickForTable(String gameCode, java.util.Collection<String> excluded) {
                return names.stream()
                        .filter(n -> !excluded.contains(n))
                        .findFirst()
                        .map(n -> new Persona(8801L, n, "NORMAL"));
            }
        });

        MahjongService.MahjongTableView joined = service.quickJoin(100L, "真人麻友", 10);
        MahjongService.MahjongTableView started = service.fillBotsAndStart(Long.parseLong(joined.tableId()), 100L);

        assertEquals("PLAYING", started.status());
        assertEquals(4, started.seats().size());
        for (MahjongService.SeatView seat : started.seats()) {
            assertTrue(seat.occupied());
            assertFalse(seat.robot(), "伪装 AI 在公开视图中不应显示为机器人: " + seat.nickname());
        }
        assertEquals(4, started.seats().stream().map(MahjongService.SeatView::nickname).distinct().count());
    }

    private static GameCatalogRepository fakeCatalog(boolean enabled, boolean comingSoon,
                                                     int minBet, int maxBet, int maxPayout) {
        return new GameCatalogRepository(null) {
            @Override
            public Optional<GameConfig> findByCode(String gameCode) {
                return Optional.of(new GameConfig("mahjong", "欢乐麻将", "MAHJONG", "/games/mahjong",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 50, null));
            }
        };
    }

    private static class InMemoryMahjongRepo implements MahjongRepository {
        final List<MahjongMatchRecord> matches = new ArrayList<>();
        final List<MahjongPlayerRecord> playerRecords = new ArrayList<>();

        @Override
        public void saveMatch(MahjongMatchRecord match, List<MahjongPlayerRecord> records) {
            matches.add(match);
            playerRecords.addAll(records);
        }

        @Override
        public List<MahjongPlayerRecord> recentByUser(long userId, int limit) {
            return playerRecords.stream().filter(r -> r.userId() == userId).limit(limit).toList();
        }

        @Override
        public List<MahjongMatchRecord> recentMatches(int limit) {
            return matches.stream().limit(limit).toList();
        }
    }

    private static class FakeCoinLedger implements CoinLedger {
        private final Map<Long, Integer> balances = new HashMap<>();

        FakeCoinLedger(int initial) {
            balances.put(100L, initial);
        }

        @Override
        public int balanceOf(long userId) {
            return balances.getOrDefault(userId, 0);
        }

        @Override
        public int debit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
            int cur = balanceOf(userId);
            if (cur < amount) {
                throw new BizException(ErrorCode.INSUFFICIENT_COIN);
            }
            int next = cur - amount;
            balances.put(userId, next);
            return next;
        }

        @Override
        public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
            int next = balanceOf(userId) + amount;
            balances.put(userId, next);
            return next;
        }

        @Override public void ensureBalance(long userId, int amount) {}
        @Override public void chargeEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {}
        @Override public void refundEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {}
        @Override public void settle(long userId, long handId, int delta) {}
        @Override public int recharge(long userId, long orderId, int coin, String remark) { return 0; }
        @Override public int adjust(long userId, int delta, String operator, String remark) { return 0; }
        @Override public int grantInitial(long userId) { return 0; }
        @Override public List<Entry> recent(long userId, int limit) { return List.of(); }
    }
}
