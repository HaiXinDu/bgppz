package com.wz.slot;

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

class SlotServiceTest {

    @Test
    void spinUpdatesBalanceAndSupportsIdempotentClientReqId() {
        InMemorySlotRepo repo = new InMemorySlotRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        GameCatalogRepository catalog = fakeCatalog(true, false, 10, 500, 100_000);
        SlotService service = new SlotService(new SlotEngine(), repo, catalog, ledger, new SnowflakeIdGenerator(1, 1));

        SlotService.SlotSpinResponse first = service.spin(42L, 50, "req-001");
        int balanceAfterFirst = ledger.balanceOf(42L);
        assertEquals(balanceAfterFirst, first.balanceAfter());
        assertEquals(1000 - 50 + first.payoutAmount(), balanceAfterFirst);
        assertEquals(1, repo.records.size());

        // Duplicate clientReqId must return cached spin without charging again
        SlotService.SlotSpinResponse duplicate = service.spin(42L, 50, "req-001");
        assertEquals(first.spinId(), duplicate.spinId());
        assertEquals(balanceAfterFirst, ledger.balanceOf(42L));
        assertEquals(1, repo.records.size());
    }

    @Test
    void longReqIdsUseHashInsteadOfPrefixTruncation() throws Exception {
        var method = SlotService.class.getDeclaredMethod("normalizeReqId", String.class);
        method.setAccessible(true);
        String a = "A".repeat(64) + "-first";
        String b = "A".repeat(64) + "-second";
        String ha = (String) method.invoke(null, a);
        String hb = (String) method.invoke(null, b);
        assertEquals(64, ha.length());
        assertNotEquals(ha, hb);
        assertEquals(ha, (String) method.invoke(null, a));
    }

    @Test
    void rejectsDisabledGameInvalidBetAndInsufficientCoin() {
        InMemorySlotRepo repo = new InMemorySlotRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(20);
        SlotService disabledService = new SlotService(
                new SlotEngine(), repo, fakeCatalog(false, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        BizException disabledEx = assertThrows(BizException.class,
                () -> disabledService.spin(1L, 10, null));
        assertEquals(ErrorCode.GAME_DISABLED, disabledEx.getErrorCode());

        SlotService enabledService = new SlotService(
                new SlotEngine(), repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        BizException nonMultipleEx = assertThrows(BizException.class,
                () -> enabledService.spin(1L, 12, null));
        assertEquals(ErrorCode.BET_OUT_OF_RANGE, nonMultipleEx.getErrorCode());

        BizException insufficientEx = assertThrows(BizException.class,
                () -> enabledService.spin(1L, 50, null));
        assertEquals(ErrorCode.INSUFFICIENT_COIN, insufficientEx.getErrorCode());
        assertTrue(repo.records.isEmpty());
    }

    private static GameCatalogRepository fakeCatalog(boolean enabled, boolean comingSoon,
                                                     int minBet, int maxBet, int maxPayout) {
        return new GameCatalogRepository(null) {
            @Override
            public Optional<GameConfig> findByCode(String gameCode) {
                return Optional.of(new GameConfig("slot", "幸运老虎机", "SLOT", "/games/slot",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 20, null));
            }
        };
    }

    private static class InMemorySlotRepo implements SlotRepository {
        final List<SlotSpinRecord> records = new ArrayList<>();

        @Override
        public void save(SlotSpinRecord record) {
            records.add(record);
        }

        @Override
        public Optional<SlotSpinRecord> findByUserAndReqId(long userId, String clientReqId) {
            return records.stream()
                    .filter(r -> r.userId() == userId && clientReqId.equals(r.clientReqId()))
                    .findFirst();
        }

        @Override
        public List<SlotSpinRecord> recentByUser(long userId, int limit) {
            return records.stream().filter(r -> r.userId() == userId).limit(limit).toList();
        }
    }

    private static class FakeCoinLedger implements CoinLedger {
        private final Map<Long, Integer> balances = new HashMap<>();

        FakeCoinLedger(int initial) {
            balances.put(42L, initial);
            balances.put(1L, initial);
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
