package com.wz.blackjack;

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

class BlackjackServiceTest {

    @Test
    void masksDealerHoleCardWhilePlayingAndRevealsOnStand() {
        // Deck order: P1=S9, D1=H7, P2=C8 (player=17), D2=DK (dealer=17 after stand), next=D5
        List<String> fixedDeck = fixedDeckWithPrefix(List.of("S9", "H7", "C8", "DK", "D5"));
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        BlackjackService service = new BlackjackService(
                fixedEngine(fixedDeck), repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        BlackjackService.HandView startView = service.start(42L, 100, "req-bj-1");
        assertEquals("PLAYING", startView.status());
        assertEquals(List.of("S9", "C8"), startView.playerCards());
        assertEquals(17, startView.playerTotal());
        assertEquals(List.of("H7", "BACK"), startView.dealerCards());
        assertEquals(7, startView.dealerTotal());
        assertNull(startView.serverSeed());
        assertEquals(900, startView.balanceAfter());
        assertTrue(startView.canHit());
        assertTrue(startView.canDouble());

        // Duplicate clientReqId returns cached hand without extra debit
        BlackjackService.HandView replay = service.start(42L, 100, "req-bj-1");
        assertEquals(startView.handId(), replay.handId());
        assertEquals(900, ledger.balanceOf(42L));

        // Cannot start another active hand while one is PLAYING
        BizException activeEx = assertThrows(BizException.class,
                () -> service.start(42L, 50, "req-bj-2"));
        assertEquals(ErrorCode.ILLEGAL_STATE, activeEx.getErrorCode());

        // Stand resolves Push (17 vs 17), reveals DK & serverSeed, refunds 100
        BlackjackService.HandView settled = service.stand(42L, Long.parseLong(startView.handId()));
        assertEquals("SETTLED", settled.status());
        assertEquals("PUSH", settled.outcome());
        assertEquals(100, settled.payoutAmount());
        assertEquals(0, settled.netAmount());
        assertEquals(List.of("H7", "DK"), settled.dealerCards());
        assertEquals(17, settled.dealerTotal());
        assertNotNull(settled.serverSeed());
        assertEquals(1000, ledger.balanceOf(42L));
    }

    @Test
    void doubleDownDebitsSecondStakeDrawsOneCardAndSettles() {
        // P1=S6, D1=H10, P2=C5 (11), D2=D6 (16), next P3=D10 (player=21), next D3=S2 (dealer=18)
        List<String> fixedDeck = fixedDeckWithPrefix(List.of("S6", "H10", "C5", "D6", "D10", "S2"));
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        BlackjackService service = new BlackjackService(
                fixedEngine(fixedDeck), repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        BlackjackService.HandView start = service.start(42L, 100, null);
        BlackjackService.HandView doubled = service.doubleDown(42L, Long.parseLong(start.handId()));

        assertEquals("SETTLED", doubled.status());
        assertTrue(doubled.doubled());
        assertEquals(200, doubled.betAmount());
        assertEquals("WIN", doubled.outcome());
        assertEquals(400, doubled.payoutAmount());
        assertEquals(200, doubled.netAmount());
        assertEquals(1200, ledger.balanceOf(42L));
        assertTrue(ledger.bizIds.contains("bj:bet:" + start.handId()));
        assertTrue(ledger.bizIds.contains("bj:dbl:" + start.handId()));
        assertTrue(ledger.bizIds.contains("bj:win:" + start.handId()));
    }

    @Test
    void hitBustsOrAutoSettlesOn21AndRejectsInvalidStart() {
        // P1=S10, D1=H9, P2=C6 (16), D2=D8 (17), next P3=S8 (24 bust)
        List<String> bustDeck = fixedDeckWithPrefix(List.of("S10", "H9", "C6", "D8", "S8"));
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(500);
        BlackjackService service = new BlackjackService(
                fixedEngine(bustDeck), repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        BlackjackService.HandView start = service.start(42L, 100, null);
        BlackjackService.HandView busted = service.hit(42L, Long.parseLong(start.handId()));
        assertEquals("SETTLED", busted.status());
        assertEquals("BUST", busted.outcome());
        assertEquals(0, busted.payoutAmount());
        assertEquals(400, ledger.balanceOf(42L));

        // Disabled & out-of-range checks
        BlackjackService disabled = new BlackjackService(
                new BlackjackEngine(), repo, fakeCatalog(false, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));
        assertEquals(ErrorCode.GAME_DISABLED,
                assertThrows(BizException.class, () -> disabled.start(42L, 10, null)).getErrorCode());

        assertEquals(ErrorCode.BET_OUT_OF_RANGE,
                assertThrows(BizException.class, () -> service.start(42L, 15, null)).getErrorCode());
        assertEquals(ErrorCode.INSUFFICIENT_COIN,
                assertThrows(BizException.class, () -> service.start(42L, 500, null)).getErrorCode());
    }

    private static BlackjackEngine fixedEngine(List<String> deck) {
        return new BlackjackEngine() {
            @Override
            public List<String> shuffleDeck(String serverSeedHex) {
                return deck;
            }
        };
    }

    private static List<String> fixedDeckWithPrefix(List<String> prefix) {
        List<String> base = new BlackjackEngine().shuffleDeck("0".repeat(64));
        List<String> out = new ArrayList<>(prefix);
        for (String card : base) {
            if (!out.contains(card)) {
                out.add(card);
            }
        }
        return List.copyOf(out);
    }

    private static GameCatalogRepository fakeCatalog(boolean enabled, boolean comingSoon,
                                                     int minBet, int maxBet, int maxPayout) {
        return new GameCatalogRepository(null) {
            @Override
            public Optional<GameConfig> findByCode(String gameCode) {
                return Optional.of(new GameConfig("blackjack", "经典 21 点", "BLACKJACK", "/games/blackjack",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 60, null));
            }
        };
    }

    private static class InMemoryRepo implements BlackjackRepository {
        final List<BlackjackHandRecord> records = new ArrayList<>();

        @Override
        public void insert(BlackjackHandRecord record) {
            records.add(record);
        }

        @Override
        public void update(BlackjackHandRecord record) {
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).id() == record.id()) {
                    records.set(i, record);
                    return;
                }
            }
        }

        @Override
        public Optional<BlackjackHandRecord> findById(long id) {
            return records.stream().filter(r -> r.id() == id).findFirst();
        }

        @Override
        public Optional<BlackjackHandRecord> findActiveByUser(long userId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && "PLAYING".equals(r.status()))
                    .findFirst();
        }

        @Override
        public Optional<BlackjackHandRecord> findByUserAndReqId(long userId, String clientReqId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && clientReqId.equals(r.clientReqId()))
                    .findFirst();
        }

        @Override
        public List<BlackjackHandRecord> recentByUser(long userId, int limit) {
            return records.stream().filter(r -> r.userId() == userId).limit(limit).toList();
        }
    }

    private static class FakeCoinLedger implements CoinLedger {
        private final Map<Long, Integer> balances = new HashMap<>();
        final List<String> bizIds = new ArrayList<>();

        FakeCoinLedger(int initial) {
            balances.put(42L, initial);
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
            bizIds.add(bizId);
            return next;
        }

        @Override
        public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
            int next = balanceOf(userId) + amount;
            balances.put(userId, next);
            bizIds.add(bizId);
            return next;
        }

        @Override
        public void ensureBalance(long userId, int amount) {
        }

        @Override
        public void chargeEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {
        }

        @Override
        public void refundEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {
        }

        @Override
        public void settle(long userId, long handId, int delta) {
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
        public List<Entry> recent(long userId, int limit) {
            return List.of();
        }
    }
}
