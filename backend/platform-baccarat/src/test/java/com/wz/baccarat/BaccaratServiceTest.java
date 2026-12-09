package com.wz.baccarat;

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

class BaccaratServiceTest {

    @Test
    void dealsMultiSpotBetsUpdatesBalanceAndSupportsIdempotentReplay() {
        // Player: S9+HK (9), Banker: D4+C4 (8, Banker Pair) -> PLAYER wins (Banker loses, Banker Pair wins)
        BaccaratEngine fixedEngine = new BaccaratEngine() {
            @Override
            public List<String> drawSixCards(String serverSeedHex) {
                return List.of("S9", "D4", "HK", "C4", "S2", "H2");
            }
        };
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(2000);
        BaccaratService service = new BaccaratService(
                fixedEngine, repo, fakeCatalog(true, false, 10, 1000, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        List<BaccaratService.BetInput> bets = List.of(
                new BaccaratService.BetInput("PLAYER", 100),
                new BaccaratService.BetInput("BANKER_PAIR", 50));

        BaccaratService.RoundView res = service.deal(42L, bets, "req-bacc-1");
        assertEquals(150, res.totalBet());
        // PLAYER 100->200, BANKER_PAIR 50->600 => totalPayout = 800, net = +650
        assertEquals(800, res.totalPayout());
        assertEquals(650, res.netAmount());
        assertEquals(2650, res.balanceAfter());
        assertEquals("PLAYER", res.winner());
        assertTrue(res.bankerPair());
        assertEquals(1, repo.records.size());

        // Idempotent replay does not double-charge
        BaccaratService.RoundView replay = service.deal(42L, bets, "req-bacc-1");
        assertEquals(res.roundId(), replay.roundId());
        assertEquals(2650, ledger.balanceOf(42L));
        assertEquals(1, repo.records.size());
    }

    @Test
    void rejectsDisabledInvalidBetAndInsufficientCoin() {
        InMemoryRepo repo = new InMemoryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(50);

        BaccaratService disabled = new BaccaratService(
                new BaccaratEngine(), repo, fakeCatalog(false, false, 10, 1000, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));
        assertEquals(ErrorCode.GAME_DISABLED,
                assertThrows(BizException.class,
                        () -> disabled.deal(42L, List.of(new BaccaratService.BetInput("BANKER", 10)), null))
                        .getErrorCode());

        BaccaratService service = new BaccaratService(
                new BaccaratEngine(), repo, fakeCatalog(true, false, 10, 1000, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        assertEquals(ErrorCode.BAD_REQUEST,
                assertThrows(BizException.class, () -> service.deal(42L, List.of(), null)).getErrorCode());

        assertEquals(ErrorCode.BAD_REQUEST,
                assertThrows(BizException.class,
                        () -> service.deal(42L, List.of(new BaccaratService.BetInput("DRAGON", 10)), null))
                        .getErrorCode());

        assertEquals(ErrorCode.BET_OUT_OF_RANGE,
                assertThrows(BizException.class,
                        () -> service.deal(42L, List.of(new BaccaratService.BetInput("BANKER", 15)), null))
                        .getErrorCode());

        assertEquals(ErrorCode.INSUFFICIENT_COIN,
                assertThrows(BizException.class,
                        () -> service.deal(42L, List.of(new BaccaratService.BetInput("BANKER", 100)), null))
                        .getErrorCode());
    }

    private static GameCatalogRepository fakeCatalog(boolean enabled, boolean comingSoon,
                                                     int minBet, int maxBet, int maxPayout) {
        return new GameCatalogRepository(null) {
            @Override
            public Optional<GameConfig> findByCode(String gameCode) {
                return Optional.of(new GameConfig("baccarat", "经典百家乐", "BACCARAT", "/games/baccarat",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 70, null));
            }
        };
    }

    private static class InMemoryRepo implements BaccaratRepository {
        final List<BaccaratRoundRecord> records = new ArrayList<>();

        @Override
        public void insert(BaccaratRoundRecord record) {
            records.add(record);
        }

        @Override
        public Optional<BaccaratRoundRecord> findByUserAndReqId(long userId, String clientReqId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && clientReqId.equals(r.clientReqId()))
                    .findFirst();
        }

        @Override
        public List<BaccaratRoundRecord> recentByUser(long userId, int limit) {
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
        public int betAndSettle(long userId, int betAmount, int payoutAmount, String gameCode,
                                String bizId, Long refId, String remark) {
            int cur = balanceOf(userId);
            if (cur < betAmount) {
                throw new BizException(ErrorCode.INSUFFICIENT_COIN);
            }
            int next = cur - betAmount + payoutAmount;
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
