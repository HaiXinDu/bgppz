package com.wz.roulette;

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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RouletteServiceTest {

    @Test
    void betLifecycleHidesSeedUntilSettledAndCreditsWinnersOnce() {
        InMemoryRouletteRepo repo = new InMemoryRouletteRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(2000);
        RouletteEngine engine = new RouletteEngine();
        RouletteService service = new RouletteService(
                engine, repo, fakeCatalog(true, false, 10, 1000, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), new RouletteBroadcaster());

        RouletteService.RouletteStateView state = service.currentState();
        assertNotNull(state.round());
        assertEquals("BETTING", state.round().status());
        assertNull(state.round().serverSeed());
        assertNull(state.round().winningNumber());

        String roundNo = state.round().roundNo();
        String seed = repo.findByRoundNo(roundNo).orElseThrow().serverSeed();
        int winNum = engine.drawNumber(seed, roundNo);

        // Place winning straight bet
        var res1 = service.placeBet(100L, "STRAIGHT", winNum, 50, "bet-req-1");
        assertEquals(1950, res1.balanceAfter());
        assertEquals(50, res1.areaTotals().get("STRAIGHT:" + winNum));

        // Duplicate clientReqId does not double charge
        var dup = service.placeBet(100L, "STRAIGHT", winNum, 50, "bet-req-1");
        assertEquals(res1.bet().betId(), dup.bet().betId());
        assertEquals(1950, ledger.balanceOf(100L));

        // Place losing bet for another user (pick different straight number)
        int loseNum = (winNum + 1) % 37;
        service.placeBet(101L, "STRAIGHT", loseNum, 100, "bet-req-2");
        assertEquals(1900, ledger.balanceOf(101L));

        // Settle now
        RouletteService.RoundView settled = service.settleCurrentNow();
        assertEquals("SETTLED", settled.status());
        assertEquals(seed, settled.serverSeed());
        assertEquals(winNum, settled.winningNumber());
        assertEquals(1, settled.winnerCount());
        assertEquals(50 * 36, settled.totalPayout());

        assertEquals(1950 + 50 * 36, ledger.balanceOf(100L));
        assertEquals(1900, ledger.balanceOf(101L));

        // Cannot settle twice
        assertEquals(ErrorCode.ILLEGAL_STATE,
                assertThrows(BizException.class, service::settleCurrentNow).getErrorCode());
    }

    @Test
    void enforcesPerRoundMaxBetAndBatchSupport() {
        InMemoryRouletteRepo repo = new InMemoryRouletteRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(5000);
        RouletteService service = new RouletteService(
                new RouletteEngine(), repo, fakeCatalog(true, false, 10, 500, 100_000),
                ledger, new SnowflakeIdGenerator(1, 1), new RouletteBroadcaster());

        service.currentState();
        var batch = service.placeBetBatch(100L, List.of(
                new RouletteService.BetCommand("RED", null, 200, "b1"),
                new RouletteService.BetCommand("ODD", null, 200, "b2")
        ));
        assertEquals(2, batch.bets().size());
        assertEquals(4600, batch.balanceAfter());

        // Exceeds per-round 500 cap (already 400 + 200 = 600)
        assertEquals(ErrorCode.BET_OUT_OF_RANGE,
                assertThrows(BizException.class,
                        () -> service.placeBet(100L, "BLACK", null, 200, "b3")).getErrorCode());
    }

    private static GameCatalogRepository fakeCatalog(boolean enabled, boolean comingSoon,
                                                     int minBet, int maxBet, int maxPayout) {
        return new GameCatalogRepository(null) {
            @Override
            public Optional<GameConfig> findByCode(String gameCode) {
                return Optional.of(new GameConfig("roulette", "幸运轮盘", "ROULETTE", "/games/roulette",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 40, null));
            }
        };
    }

    private static class InMemoryRouletteRepo implements RouletteRepository {
        final List<RouletteRound> rounds = new ArrayList<>();
        final List<RouletteBet> bets = new ArrayList<>();

        @Override
        public Optional<RouletteRound> findLatestRound() {
            return rounds.isEmpty() ? Optional.empty() : Optional.of(rounds.get(rounds.size() - 1));
        }

        @Override
        public Optional<RouletteRound> findByRoundNo(String roundNo) {
            return rounds.stream().filter(r -> roundNo.equals(r.roundNo())).findFirst();
        }

        @Override
        public Optional<String> findLatestRoundNoByPrefix(String prefix) {
            return rounds.stream().map(RouletteRound::roundNo).filter(n -> n.startsWith(prefix)).max(String::compareTo);
        }

        @Override
        public List<RouletteRound> recentSettled(int limit) {
            return rounds.stream().filter(r -> "SETTLED".equals(r.status())).limit(limit).toList();
        }

        @Override
        public List<RouletteRound> recentAll(int limit) {
            return rounds.stream().limit(limit).toList();
        }

        @Override
        public void insertRound(RouletteRound round) {
            rounds.add(round);
        }

        @Override
        public boolean tryTransitionToSpinning(long roundId, int winningNumber, String winningColor, LocalDateTime now) {
            for (int i = 0; i < rounds.size(); i++) {
                RouletteRound cur = rounds.get(i);
                if (cur.id() == roundId && "BETTING".equals(cur.status())) {
                    rounds.set(i, new RouletteRound(
                            cur.id(), cur.roundNo(), "SPINNING", cur.betOpenAt(), cur.betCloseAt(),
                            cur.settleAt(), cur.nextRoundAt(), cur.settledAt(), cur.serverSeed(), cur.seedCommit(),
                            winningNumber, winningColor, cur.betCount(), cur.totalBet(), cur.totalPayout(),
                            cur.winnerCount(), cur.createdAt(), now));
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean tryMarkSettled(long roundId, int betCount, int totalBet, int totalPayout,
                                      int winnerCount, LocalDateTime settledAt) {
            for (int i = 0; i < rounds.size(); i++) {
                RouletteRound cur = rounds.get(i);
                if (cur.id() == roundId && "SPINNING".equals(cur.status())) {
                    rounds.set(i, new RouletteRound(
                            cur.id(), cur.roundNo(), "SETTLED", cur.betOpenAt(), cur.betCloseAt(),
                            cur.settleAt(), cur.nextRoundAt(), settledAt, cur.serverSeed(), cur.seedCommit(),
                            cur.winningNumber(), cur.winningColor(), betCount, totalBet, totalPayout,
                            winnerCount, cur.createdAt(), settledAt));
                    return true;
                }
            }
            return false;
        }

        @Override
        public void incrementRoundBet(long roundId, int betAmount, LocalDateTime now) {
            for (int i = 0; i < rounds.size(); i++) {
                RouletteRound cur = rounds.get(i);
                if (cur.id() == roundId) {
                    rounds.set(i, new RouletteRound(
                            cur.id(), cur.roundNo(), cur.status(), cur.betOpenAt(), cur.betCloseAt(),
                            cur.settleAt(), cur.nextRoundAt(), cur.settledAt(), cur.serverSeed(), cur.seedCommit(),
                            cur.winningNumber(), cur.winningColor(), cur.betCount() + 1, cur.totalBet() + betAmount,
                            cur.totalPayout(), cur.winnerCount(), cur.createdAt(), now));
                }
            }
        }

        @Override
        public void insertBet(RouletteBet bet) {
            bets.add(bet);
        }

        @Override
        public Optional<RouletteBet> findBetByUserAndReqId(long userId, String clientReqId) {
            return bets.stream()
                    .filter(b -> b.userId() == userId && clientReqId.equals(b.clientReqId()))
                    .findFirst();
        }

        @Override
        public int sumUserBetInRound(long roundId, long userId) {
            return bets.stream()
                    .filter(b -> b.roundId() == roundId && b.userId() == userId)
                    .mapToInt(RouletteBet::betAmount)
                    .sum();
        }

        @Override
        public Map<String, Integer> sumPoolByBetKey(long roundId) {
            Map<String, Integer> pool = new LinkedHashMap<>();
            for (RouletteBet bet : bets) {
                if (bet.roundId() == roundId) {
                    pool.merge(bet.betKey(), bet.betAmount(), Integer::sum);
                }
            }
            return pool;
        }

        @Override
        public List<RouletteBet> findPendingBetsByRound(long roundId) {
            return bets.stream().filter(b -> b.roundId() == roundId && "PENDING".equals(b.status())).toList();
        }

        @Override
        public List<RouletteBet> findAllBetsByRound(long roundId) {
            return bets.stream().filter(b -> b.roundId() == roundId).toList();
        }

        @Override
        public boolean settleBet(long betId, String status, int payoutAmount, LocalDateTime settledAt) {
            for (int i = 0; i < bets.size(); i++) {
                RouletteBet cur = bets.get(i);
                if (cur.id() == betId && "PENDING".equals(cur.status())) {
                    bets.set(i, new RouletteBet(
                            cur.id(), cur.roundId(), cur.roundNo(), cur.userId(), cur.clientReqId(),
                            cur.betType(), cur.betNumber(), cur.betKey(), cur.betAmount(), cur.multiplier(),
                            status, payoutAmount, cur.createdAt(), settledAt));
                    return true;
                }
            }
            return false;
        }

        @Override
        public List<RouletteBet> recentBetsByUser(long userId, int limit) {
            return bets.stream().filter(b -> b.userId() == userId).limit(limit).toList();
        }
    }

    private static class FakeCoinLedger implements CoinLedger {
        private final Map<Long, Integer> balances = new HashMap<>();

        FakeCoinLedger(int initial) {
            balances.put(100L, initial);
            balances.put(101L, initial);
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
