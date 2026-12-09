package com.wz.lottery;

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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class LotteryServiceTest {

    @Test
    void buyTicketDrawNowSettlesTicketsAndPreventsDoubleCredit() {
        InMemoryLotteryRepo repo = new InMemoryLotteryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        LotteryEngine engine = new LotteryEngine();
        LotteryService service = new LotteryService(
                engine, repo, fakeCatalog(true, false, 10, 500, 500_000),
                ledger, new SnowflakeIdGenerator(1, 1));

        LotteryService.LotteryConfigView cfg = service.config();
        assertNotNull(cfg.currentIssue());
        assertNull(cfg.currentIssue().serverSeed());

        String issueNo = cfg.currentIssue().issueNo();
        String seed = repo.findByIssueNo(issueNo).orElseThrow().serverSeed();
        LotteryEngine.DrawResult expectedDraw = engine.drawWithSeed(seed, issueNo);

        // Winning ticket (6+1)
        LotteryService.TicketView winTicket = service.buyTicket(
                100L, expectedDraw.redBalls(), expectedDraw.blueBall(), 1, "req-win-1");
        assertEquals(990, winTicket.balanceAfter());
        assertEquals("PENDING", winTicket.status());

        // Idempotent replay
        LotteryService.TicketView replay = service.buyTicket(
                100L, expectedDraw.redBalls(), expectedDraw.blueBall(), 1, "req-win-1");
        assertEquals(winTicket.ticketId(), replay.ticketId());
        assertEquals(990, ledger.balanceOf(100L));

        // Losing ticket (pick balls not in drawReds and wrong blue)
        List<Integer> loseReds = new ArrayList<>();
        for (int n = 1; n <= 33 && loseReds.size() < 6; n++) {
            if (!expectedDraw.redBalls().contains(n)) {
                loseReds.add(n);
            }
        }
        int loseBlue = expectedDraw.blueBall() == 1 ? 2 : 1;
        service.buyTicket(101L, loseReds, loseBlue, 2, "req-lose-1");
        assertEquals(980, ledger.balanceOf(101L));

        // Draw now
        LotteryService.IssueView settled = service.drawNow(issueNo);
        assertEquals("SETTLED", settled.status());
        assertEquals(seed, settled.serverSeed());
        assertEquals(2, settled.ticketCount());
        assertEquals(30, settled.totalBet());
        assertEquals(100_000, settled.totalPayout());
        assertEquals(1, settled.winnerCount());

        assertEquals(990 + 100_000, ledger.balanceOf(100L));
        assertEquals(980, ledger.balanceOf(101L));

        // Drawing same issue again fails with ILLEGAL_STATE and does not double credit
        assertThrows(BizException.class, () -> service.drawNow(issueNo));
        assertEquals(990 + 100_000, ledger.balanceOf(100L));

        // Next issue opened automatically
        assertNotEquals(issueNo, service.config().currentIssue().issueNo());
    }

    @Test
    void rejectsClosedIssueOutOfRangeAndDisabledGame() {
        InMemoryLotteryRepo repo = new InMemoryLotteryRepo();
        FakeCoinLedger ledger = new FakeCoinLedger(1000);
        LotteryEngine engine = new LotteryEngine();

        LotteryService disabled = new LotteryService(
                engine, repo, fakeCatalog(false, false, 10, 500, 500_000),
                ledger, new SnowflakeIdGenerator(1, 1));
        assertEquals(ErrorCode.GAME_DISABLED,
                assertThrows(BizException.class,
                        () -> disabled.buyTicket(100L, List.of(1, 2, 3, 4, 5, 6), 1, 1, null))
                        .getErrorCode());

        LotteryService enabled = new LotteryService(
                engine, repo, fakeCatalog(true, false, 10, 500, 500_000),
                ledger, new SnowflakeIdGenerator(1, 1));
        assertEquals(ErrorCode.BET_OUT_OF_RANGE,
                assertThrows(BizException.class,
                        () -> enabled.buyTicket(100L, List.of(1, 2, 3, 4, 5, 6), 1, 51, null))
                        .getErrorCode());

        // Insert an already-closed issue
        LocalDateTime now = LocalDateTime.now();
        repo.insertIssue(new LotteryIssue(
                999L, "20261208-999", "OPEN",
                now.minusMinutes(5), now.minusSeconds(5), now.plusSeconds(10), null,
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "commit", List.of(), null, 0, 0, 0, 0, now, now));
        assertEquals(ErrorCode.ILLEGAL_STATE,
                assertThrows(BizException.class,
                        () -> enabled.buyTicket(100L, List.of(1, 2, 3, 4, 5, 6), 1, 1, null))
                        .getErrorCode());
    }

    private static GameCatalogRepository fakeCatalog(boolean enabled, boolean comingSoon,
                                                     int minBet, int maxBet, int maxPayout) {
        return new GameCatalogRepository(null) {
            @Override
            public Optional<GameConfig> findByCode(String gameCode) {
                return Optional.of(new GameConfig("lottery", "幸运双色球", "LOTTERY", "/games/lottery",
                        "desc", enabled, comingSoon, minBet, maxBet, maxPayout, 30, null));
            }
        };
    }

    private static class InMemoryLotteryRepo implements LotteryRepository {
        final List<LotteryIssue> issues = new ArrayList<>();
        final List<LotteryTicket> tickets = new ArrayList<>();

        @Override
        public Optional<LotteryIssue> findCurrentOpen() {
            return issues.stream().filter(i -> "OPEN".equals(i.status())).reduce((a, b) -> b);
        }

        @Override
        public Optional<LotteryIssue> findByIssueNo(String issueNo) {
            return issues.stream().filter(i -> issueNo.equals(i.issueNo())).findFirst();
        }

        @Override
        public Optional<String> findLatestIssueNoByPrefix(String prefix) {
            return issues.stream().map(LotteryIssue::issueNo).filter(n -> n.startsWith(prefix)).max(String::compareTo);
        }

        @Override
        public List<LotteryIssue> findDueForDraw(LocalDateTime now) {
            return issues.stream().filter(i -> "OPEN".equals(i.status()) && !i.drawAt().isAfter(now)).toList();
        }

        @Override
        public List<LotteryIssue> findStaleDrawing(LocalDateTime updatedBefore) {
            return issues.stream().filter(i -> "DRAWING".equals(i.status()) && !i.updatedAt().isAfter(updatedBefore)).toList();
        }

        @Override
        public List<LotteryIssue> recentSettled(int limit) {
            return issues.stream().filter(i -> "SETTLED".equals(i.status())).limit(limit).toList();
        }

        @Override
        public List<LotteryIssue> recentAll(int limit) {
            return issues.stream().limit(limit).toList();
        }

        @Override
        public void insertIssue(LotteryIssue issue) {
            issues.add(issue);
        }

        @Override
        public boolean tryClaimDrawing(long issueId, LocalDateTime now) {
            for (int i = 0; i < issues.size(); i++) {
                LotteryIssue cur = issues.get(i);
                if (cur.id() == issueId && "OPEN".equals(cur.status())) {
                    issues.set(i, new LotteryIssue(
                            cur.id(), cur.issueNo(), "DRAWING", cur.openAt(), cur.closeAt(), cur.drawAt(),
                            cur.settledAt(), cur.serverSeed(), cur.seedCommit(), cur.redBalls(), cur.blueBall(),
                            cur.ticketCount(), cur.totalBet(), cur.totalPayout(), cur.winnerCount(),
                            cur.createdAt(), now));
                    return true;
                }
            }
            return false;
        }

        @Override
        public void incrementIssueTotals(long issueId, int betAmount, LocalDateTime now) {
            for (int i = 0; i < issues.size(); i++) {
                LotteryIssue cur = issues.get(i);
                if (cur.id() == issueId) {
                    issues.set(i, new LotteryIssue(
                            cur.id(), cur.issueNo(), cur.status(), cur.openAt(), cur.closeAt(), cur.drawAt(),
                            cur.settledAt(), cur.serverSeed(), cur.seedCommit(), cur.redBalls(), cur.blueBall(),
                            cur.ticketCount() + 1, cur.totalBet() + betAmount, cur.totalPayout(), cur.winnerCount(),
                            cur.createdAt(), now));
                }
            }
        }

        @Override
        public void markIssueSettled(long issueId, String redBalls, int blueBall, int ticketCount,
                                     int totalBet, int totalPayout, int winnerCount, LocalDateTime settledAt) {
            LotteryEngine engine = new LotteryEngine();
            for (int i = 0; i < issues.size(); i++) {
                LotteryIssue cur = issues.get(i);
                if (cur.id() == issueId) {
                    issues.set(i, new LotteryIssue(
                            cur.id(), cur.issueNo(), "SETTLED", cur.openAt(), cur.closeAt(), cur.drawAt(),
                            settledAt, cur.serverSeed(), cur.seedCommit(), engine.parseReds(redBalls), blueBall,
                            ticketCount, totalBet, totalPayout, winnerCount, cur.createdAt(), settledAt));
                }
            }
        }

        @Override
        public void insertTicket(LotteryTicket ticket) {
            tickets.add(ticket);
        }

        @Override
        public Optional<LotteryTicket> findTicketByUserAndReqId(long userId, String clientReqId) {
            return tickets.stream()
                    .filter(t -> t.userId() == userId && clientReqId.equals(t.clientReqId()))
                    .findFirst();
        }

        @Override
        public List<LotteryTicket> findAllTicketsByIssue(long issueId) {
            return tickets.stream().filter(t -> t.issueId() == issueId).toList();
        }

        @Override
        public List<LotteryTicket> findPendingTicketsByIssue(long issueId) {
            return tickets.stream().filter(t -> t.issueId() == issueId && "PENDING".equals(t.status())).toList();
        }

        @Override
        public boolean settleTicket(long ticketId, String status, int prizeLevel, int redHits,
                                    boolean blueHit, int payoutAmount, LocalDateTime settledAt) {
            for (int i = 0; i < tickets.size(); i++) {
                LotteryTicket cur = tickets.get(i);
                if (cur.id() == ticketId && "PENDING".equals(cur.status())) {
                    tickets.set(i, new LotteryTicket(
                            cur.id(), cur.issueId(), cur.issueNo(), cur.userId(), cur.clientReqId(),
                            cur.redBalls(), cur.blueBall(), cur.multiple(), cur.betAmount(),
                            status, prizeLevel, redHits, blueHit, payoutAmount, cur.createdAt(), settledAt));
                    return true;
                }
            }
            return false;
        }

        @Override
        public List<LotteryTicket> recentTicketsByUser(long userId, int limit) {
            return tickets.stream().filter(t -> t.userId() == userId).limit(limit).toList();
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
