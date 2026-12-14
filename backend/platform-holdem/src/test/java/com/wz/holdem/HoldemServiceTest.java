package com.wz.holdem;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wz.score.game.rules.RoundRules;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class HoldemServiceTest {
    @Test
    void appliesConfiguredRules() {
        var rules = RoundRules.builtIn(5).current("holdem", 1000);
        ((ObjectNode) rules.values()).put("rakeBps", 125);
        assertEquals(790, HoldemService.applyRake(800, rules));
    }


    @Test
    void hidesDealerCardsAcrossStreetsAndSettlesShowdown() {
        // Player: SA + HK (Flush/Straight? Board H2,H5,H9,D10,C3 -> Player wins with A-high vs Dealer 7-high!)
        // Deck indices: 0=P1(SA), 1=D1(D4), 2=P2(HK), 3=D2(C6), 4..6=Flop(S2,H8,D9), 7=Turn(CJ), 8=River(D3)
        List<String> fixedDeck = fixedDeckWithPrefix(List.of(
                "SA", "D4", "HK", "C6", "S2", "H8", "D9", "CJ", "D3"));
        HoldemEngine engine = new HoldemEngine() {
            @Override
            public List<String> shuffleDeck(String serverSeedHex) {
                return fixedDeck;
            }
        };
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        HoldemService service = new HoldemService(
                engine, repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), 0, 0, 100);

        HoldemService.HandView start = service.start(42L, 50, "req-hd-1");
        assertEquals("PREFLOP", start.street());
        assertEquals("PLAYING", start.status());
        assertEquals(List.of("BACK", "BACK"), start.dealerCards());
        assertNull(start.serverSeed());
        assertEquals(100, start.potAmount());
        assertEquals(950, ledger.balanceOf(42L));

        // Idempotent start replay
        HoldemService.HandView replay = service.start(42L, 50, "req-hd-1");
        assertEquals(start.handId(), replay.handId());
        assertEquals(950, ledger.balanceOf(42L));

        // Active hand guard
        assertEquals(ErrorCode.ILLEGAL_STATE,
                assertThrows(BizException.class, () -> service.start(42L, 50, "req-hd-2")).getErrorCode());

        long handId = Long.parseLong(start.handId());
        HoldemService.HandView flop = service.check(42L, handId);
        assertEquals("FLOP", flop.street());
        assertEquals(3, flop.communityCards().size());
        assertEquals(List.of("BACK", "BACK"), flop.dealerCards());

        HoldemService.HandView turn = service.check(42L, handId);
        assertEquals("TURN", turn.street());
        assertEquals(4, turn.communityCards().size());

        HoldemService.HandView river = service.check(42L, handId);
        assertEquals("RIVER", river.street());
        assertEquals(5, river.communityCards().size());

        HoldemService.HandView showdown = service.check(42L, handId);
        assertEquals("SHOWDOWN", showdown.street());
        assertEquals("SETTLED", showdown.status());
        assertEquals("WIN", showdown.outcome());
        assertEquals(List.of("D4", "C6"), showdown.dealerCards());
        assertNotNull(showdown.serverSeed());
        assertEquals(100, showdown.payoutAmount());
        assertEquals(1050, ledger.balanceOf(42L));
    }

    @Test
    void handlesBetCallFoldDealerFoldAndValidation() {
        List<String> fixedDeck = fixedDeckWithPrefix(List.of(
                "SA", "S7", "HA", "D2", "S10", "H10", "D5", "C4", "C8"));

        // 1. Dealer calls bet (+1x on PREFLOP -> FLOP) then folds on FLOP (+2x)
        HoldemEngine callThenFoldEngine = new HoldemEngine() {
            @Override
            public List<String> shuffleDeck(String serverSeedHex) {
                return fixedDeck;
            }

            @Override
            public boolean shouldDealerCall(String serverSeedHex, String street, List<String> deck,
                                            List<String> dealerCards, List<String> communityCards,
                                            int potBefore, int betAmount) {
                return "PREFLOP".equals(street);
            }
        };
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        HoldemService service = new HoldemService(
                callThenFoldEngine, repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), 0, 0, 100);

        HoldemService.HandView start = service.start(42L, 50, null);
        long handId = Long.parseLong(start.handId());

        HoldemService.HandView afterBet1 = service.bet(42L, handId, 1);
        assertEquals("FLOP", afterBet1.street());
        assertEquals(100, afterBet1.playerInvested());
        assertEquals(200, afterBet1.potAmount());
        assertEquals(900, ledger.balanceOf(42L));

        HoldemService.HandView dealerFold = service.bet(42L, handId, 2);
        assertEquals("SETTLED", dealerFold.status());
        assertEquals("DEALER_FOLD", dealerFold.outcome());
        assertEquals(200, dealerFold.playerInvested());
        assertEquals(300, dealerFold.payoutAmount());
        assertEquals(100, dealerFold.netAmount());
        assertEquals(1100, ledger.balanceOf(42L));

        // 2. Player fold loses ante only
        HoldemService.HandView hand2 = service.start(42L, 50, null);
        HoldemService.HandView folded = service.fold(42L, Long.parseLong(hand2.handId()));
        assertEquals("SETTLED", folded.status());
        assertEquals("FOLD", folded.outcome());
        assertEquals(0, folded.payoutAmount());
        assertEquals(1050, ledger.balanceOf(42L));
        assertNotNull(folded.serverSeed());

        // 3. Disabled, out-of-range & insufficient checks
        HoldemService disabled = new HoldemService(
                new HoldemEngine(), repo, fakeCatalog(false, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), 0, 0, 100);
        assertEquals(ErrorCode.GAME_DISABLED,
                assertThrows(BizException.class, () -> disabled.start(42L, 50, null)).getErrorCode());

        assertEquals(ErrorCode.BET_OUT_OF_RANGE,
                assertThrows(BizException.class, () -> service.start(42L, 15, null)).getErrorCode());

        FakeCoinLedger poorLedger = new FakeCoinLedger(20);
        HoldemService poorService = new HoldemService(
                new HoldemEngine(), new InMemoryRepo(), fakeCatalog(true, false, 10, 500, 100_000),
                poorLedger, new SnowflakeIdGenerator(1, 1), 0, 0, 100);
        assertEquals(ErrorCode.INSUFFICIENT_COIN,
                assertThrows(BizException.class, () -> poorService.start(42L, 50, null)).getErrorCode());
    }

    @Test
    void appliesRakeToContestedPot() {
        List<String> fixedDeck = fixedDeckWithPrefix(List.of(
                "SA", "S7", "HA", "D2", "S10", "H10", "D5", "C4", "C8"));
        HoldemEngine engine = new HoldemEngine() {
            @Override
            public List<String> shuffleDeck(String serverSeedHex) {
                return fixedDeck;
            }

            @Override
            public boolean shouldDealerCall(String serverSeedHex, String street, List<String> deck,
                                            List<String> dealerCards, List<String> communityCards,
                                            int potBefore, int betAmount) {
                return "PREFLOP".equals(street);
            }
        };
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        HoldemService service = new HoldemService(
                engine, new InMemoryRepo(), fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), 5, 0, 100);

        long handId = Long.parseLong(service.start(42L, 50, null).handId());
        service.bet(42L, handId, 1);
        HoldemService.HandView folded = service.bet(42L, handId, 2);

        // 底池 300，庄家弃牌时只对争夺底池 200 抽 5% = 10
        assertEquals(290, folded.payoutAmount());
        assertEquals(90, folded.netAmount());
        assertEquals(1090, ledger.balanceOf(42L));
    }

    @Test
    void appliesRakeToShowdownPot() {
        List<String> fixedDeck = fixedDeckWithPrefix(List.of(
                "SA", "D4", "HK", "C6", "S2", "H8", "D9", "CJ", "D3"));
        HoldemEngine engine = new HoldemEngine() {
            @Override
            public List<String> shuffleDeck(String serverSeedHex) {
                return fixedDeck;
            }
        };
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        HoldemService service = new HoldemService(
                engine, new InMemoryRepo(), fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), 5, 0, 100);

        long handId = Long.parseLong(service.start(42L, 50, null).handId());
        service.check(42L, handId);
        service.check(42L, handId);
        service.check(42L, handId);
        HoldemService.HandView showdown = service.check(42L, handId);

        assertEquals("WIN", showdown.outcome());
        assertEquals(95, showdown.payoutAmount());
        assertEquals(1045, ledger.balanceOf(42L));
    }

    @Test
    void blocksHandsStartedTooFrequently() {
        HoldemService service = new HoldemService(
                new HoldemEngine(), new InMemoryRepo(), fakeCatalog(true, false, 10, 500, 100_000),
                new FakeCoinLedger(1000), new SnowflakeIdGenerator(1, 1), 0, 5000, 100);

        long handId = Long.parseLong(service.start(42L, 50, null).handId());
        service.fold(42L, handId);

        assertEquals(ErrorCode.TOO_MANY_REQUESTS,
                assertThrows(BizException.class, () -> service.start(42L, 50, null)).getErrorCode());
    }

    @Test
    void blocksHandsOverPerMinuteCap() {
        HoldemService service = new HoldemService(
                new HoldemEngine(), new InMemoryRepo(), fakeCatalog(true, false, 10, 500, 100_000),
                new FakeCoinLedger(1000), new SnowflakeIdGenerator(1, 1), 0, 0, 1);

        long handId = Long.parseLong(service.start(42L, 50, null).handId());
        service.fold(42L, handId);

        assertEquals(ErrorCode.TOO_MANY_REQUESTS,
                assertThrows(BizException.class, () -> service.start(42L, 50, null)).getErrorCode());
    }

    @Test
    void dealerCallsByPotOddsInsteadOfFixedThresholds() {
        HoldemEngine engine = new HoldemEngine();
        String seed = "0".repeat(64);
        List<String> deck = engine.shuffleDeck(seed);

        double strong = engine.estimateEquity(seed, "FLOP", deck,
                List.of("SA", "HA"), List.of("CA", "D7", "S2"));
        double weak = engine.estimateEquity(seed, "FLOP", deck,
                List.of("S3", "D4"), List.of("CA", "DK", "SQ"));

        assertTrue(strong > 0.85, "三条 A 的胜率应远高于 85%：" + strong);
        assertTrue(weak < 0.3, "3-4 高牌在 A/K/Q 面胜率应低于 30%：" + weak);
        assertTrue(engine.shouldDealerCall(seed, "FLOP", deck,
                List.of("SA", "HA"), List.of("CA", "D7", "S2"), 100, 100));
        assertFalse(engine.shouldDealerCall(seed, "FLOP", deck,
                List.of("S3", "D4"), List.of("CA", "DK", "SQ"), 100, 1000));
    }

    private static List<String> fixedDeckWithPrefix(List<String> prefix) {
        List<String> base = new HoldemEngine().shuffleDeck("0".repeat(64));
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
                return Optional.of(new GameConfig("holdem", "德州扑克", "HOLDEM", "/games/holdem",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 80, null));
            }
        };
    }

    private static class InMemoryRepo implements HoldemRepository {
        final List<HoldemHandRecord> records = new ArrayList<>();

        @Override
        public void insert(HoldemHandRecord record) {
            records.add(record);
        }

        @Override
        public void update(HoldemHandRecord record) {
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).id() == record.id()) {
                    records.set(i, record);
                    return;
                }
            }
        }

        @Override
        public Optional<HoldemHandRecord> findById(long id) {
            return records.stream().filter(r -> r.id() == id).findFirst();
        }

        @Override
        public Optional<HoldemHandRecord> findActiveByUser(long userId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && "PLAYING".equals(r.status()))
                    .findFirst();
        }

        @Override
        public Optional<HoldemHandRecord> findByUserAndReqId(long userId, String clientReqId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && clientReqId.equals(r.clientReqId()))
                    .findFirst();
        }

        @Override
        public Optional<HoldemHandRecord> findLatestSettled(long userId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && "SETTLED".equals(r.status()))
                    .filter(r -> r.settledAt() != null)
                    .max(Comparator.comparing(HoldemHandRecord::settledAt));
        }

        @Override
        public int countCreatedSince(long userId, LocalDateTime since) {
            return (int) records.stream()
                    .filter(r -> r.userId() == userId)
                    .filter(r -> r.createdAt() != null && !r.createdAt().isBefore(since))
                    .count();
        }

        @Override
        public List<HoldemHandRecord> recentByUser(long userId, int limit) {
            return records.stream().filter(r -> r.userId() == userId).limit(limit).toList();
        }
    }

    private static class FakeCoinLedger implements CoinLedger {
        private final Map<Long, Integer> balances = new HashMap<>();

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
            return next;
        }

        @Override
        public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
            int next = balanceOf(userId) + amount;
            balances.put(userId, next);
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
