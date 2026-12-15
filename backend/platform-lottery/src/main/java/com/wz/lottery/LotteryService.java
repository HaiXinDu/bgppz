package com.wz.lottery;

import com.wz.score.game.rules.RoundRules;
import com.wz.common.api.ErrorCode;
import com.wz.common.crypto.ProvableRandom;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Service
public class LotteryService {
    @org.springframework.beans.factory.annotation.Autowired
    private RoundRules roundRules = RoundRules.builtIn(5);


    public static final String GAME_CODE = GameCodes.LOTTERY;
    private static final Logger log = LoggerFactory.getLogger(LotteryService.class);
    private static final DateTimeFormatter ISSUE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final LotteryEngine engine;
    private final LotteryRepository repository;
    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;
    private final SnowflakeIdGenerator idGenerator;
    private final int issueSeconds;
    private final int closeBeforeSeconds;

    @Autowired
    public LotteryService(LotteryEngine engine,
                          LotteryRepository repository,
                          GameCatalogRepository gameCatalogRepository,
                          CoinLedger coinLedger,
                          SnowflakeIdGenerator idGenerator,
                          @Value("${platform.lottery.issue-seconds:300}") int issueSeconds,
                          @Value("${platform.lottery.close-before-seconds:15}") int closeBeforeSeconds) {
        this.engine = engine;
        this.repository = repository;
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
        this.idGenerator = idGenerator;
        this.issueSeconds = Math.max(20, issueSeconds);
        this.closeBeforeSeconds = Math.max(0, Math.min(closeBeforeSeconds, this.issueSeconds - 5));
    }

    public LotteryService(LotteryEngine engine,
                          LotteryRepository repository,
                          GameCatalogRepository gameCatalogRepository,
                          CoinLedger coinLedger,
                          SnowflakeIdGenerator idGenerator) {
        this(engine, repository, gameCatalogRepository, coinLedger, idGenerator, 300, 15);
    }

    @Transactional
    public LotteryConfigView config() {
        GameConfig cfg = currentConfig();
        boolean active = cfg.enabled() && !cfg.comingSoon();
        LotteryIssue issue = active ? ensureOpenIssue() : null;
        IssueView current = active ? IssueView.from(issue) : null;
        var rules = active ? roundRules.forRound(GAME_CODE, issue.id(), cfg.maxPayout())
                : roundRules.current(GAME_CODE, cfg.maxPayout());
        List<PrizeTierView> tiers = Arrays.stream(LotteryPrizeTier.values())
                .map(t -> new PrizeTierView(t.level(), t.label(), t.rule(), rules.multiplier("prizeMultipliers", t)))
                .toList();
        return new LotteryConfigView(
                cfg.gameCode(),
                cfg.name(),
                active,
                LotteryEngine.UNIT_PRICE,
                cfg.minBet(),
                cfg.maxBet(),
                rules.maxPayout(),
                issueSeconds,
                closeBeforeSeconds,
                System.currentTimeMillis(),
                tiers,
                current);
    }

    @Transactional
    public synchronized LotteryIssue ensureOpenIssue() {
        Optional<LotteryIssue> existing = repository.findCurrentOpen();
        if (existing.isPresent()) {
            return existing.get();
        }
        LocalDateTime now = LocalDateTime.now();
        String issueNo = nextIssueNo(now.toLocalDate());
        String serverSeed = ProvableRandom.newServerSeed();
        String seedCommit = ProvableRandom.commit(serverSeed);
        LocalDateTime drawAt = now.plusSeconds(issueSeconds);
        LocalDateTime closeAt = drawAt.minusSeconds(closeBeforeSeconds);

        LotteryIssue issue = new LotteryIssue(
                idGenerator.nextId(),
                issueNo,
                "OPEN",
                now,
                closeAt,
                drawAt,
                null,
                serverSeed,
                seedCommit,
                List.of(),
                null,
                0,
                0,
                0,
                0,
                now,
                now);
        try {
            repository.insertIssue(issue);
        } catch (DataIntegrityViolationException ex) {
            return repository.findCurrentOpen().orElseThrow(() -> ex);
        }
        roundRules.start(GAME_CODE, issue.id(), currentConfig().maxPayout());
        return issue;
    }

    @Transactional
    public TicketView buyTicket(long userId, List<Integer> redBalls, Integer blueBall,
                                int multiple, String clientReqId) {
        String reqId = normalizeReqId(clientReqId);
        if (reqId != null) {
            Optional<LotteryTicket> existing = repository.findTicketByUserAndReqId(userId, reqId);
            if (existing.isPresent()) {
                return TicketView.from(existing.get(), coinLedger.balanceOf(userId));
            }
        }

        GameConfig cfg = currentConfig();
        if (!cfg.enabled() || cfg.comingSoon()) {
            throw new BizException(ErrorCode.GAME_DISABLED, "幸运双色球暂未开放或正在维护");
        }

        List<Integer> reds = engine.validateAndNormalizeReds(redBalls);
        int blue = engine.validateBlue(blueBall);
        if (multiple < 1) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE, "投注倍数至少为 1");
        }
        int betAmount;
        try {
            betAmount = Math.multiplyExact(LotteryEngine.UNIT_PRICE, multiple);
        } catch (ArithmeticException ex) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE, "投注金额超出允许范围");
        }
        if (betAmount < cfg.minBet() || betAmount > cfg.maxBet()) {
            throw new BizException(ErrorCode.BET_OUT_OF_RANGE,
                    "单期投注额需在 " + cfg.minBet() + " ~ " + cfg.maxBet() + " 蛙币之间");
        }

        LotteryIssue current = ensureOpenIssue();
        LocalDateTime now = LocalDateTime.now();
        if (!now.isBefore(current.closeAt())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "本期已封盘等待开奖，请稍候投注下一期");
        }

        long ticketId = idGenerator.nextId();
        String remark = "双色球 " + current.issueNo() + " 期 " + multiple + "倍";
        int balanceAfter = coinLedger.debit(
                userId, betAmount, GAME_CODE, "lottery:bet:" + ticketId, "GAME_BET", remark);

        LotteryTicket ticket = new LotteryTicket(
                ticketId,
                current.id(),
                current.issueNo(),
                userId,
                reqId,
                reds,
                blue,
                multiple,
                betAmount,
                "PENDING",
                0,
                0,
                false,
                0,
                now,
                null);
        repository.insertTicket(ticket);
        repository.incrementIssueTotals(current.id(), betAmount, now);
        return TicketView.from(ticket, balanceAfter);
    }

    @Transactional
    public void tick() {
        LocalDateTime now = LocalDateTime.now();
        for (LotteryIssue due : repository.findDueForDraw(now)) {
            drawAndSettleIssue(due, false);
        }
        for (LotteryIssue stale : repository.findStaleDrawing(now.minusSeconds(30))) {
            drawAndSettleIssue(stale, true);
        }
        GameConfig cfg = currentConfig();
        if (cfg.enabled() && !cfg.comingSoon()) {
            ensureOpenIssue();
        }
    }

    @Transactional
    public IssueView drawNow(String issueNo) {
        LotteryIssue issue = repository.findByIssueNo(issueNo)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "期号不存在"));
        if (!"OPEN".equals(issue.status())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "该期号当前不可开奖（状态：" + issue.status() + "）");
        }
        drawAndSettleIssue(issue, false);
        GameConfig cfg = currentConfig();
        if (cfg.enabled() && !cfg.comingSoon()) {
            ensureOpenIssue();
        }
        return repository.findByIssueNo(issueNo).map(IssueView::from).orElseThrow();
    }

    void drawAndSettleIssue(LotteryIssue issue, boolean resuming) {
        LocalDateTime now = LocalDateTime.now();
        if (!resuming && !repository.tryClaimDrawing(issue.id(), now)) {
            return;
        }
        LotteryEngine.DrawResult draw = engine.drawWithSeed(issue.serverSeed(), issue.issueNo());
        var rules = roundRules.forRound(GAME_CODE, issue.id(), currentConfig().maxPayout());

        List<LotteryTicket> pending = repository.findPendingTicketsByIssue(issue.id());
        for (LotteryTicket ticket : pending) {
            LotteryEngine.Evaluation eval = engine.evaluate(
                    ticket.redBalls(), ticket.blueBall(),
                    draw.redBalls(), draw.blueBall(),
                    ticket.betAmount(), rules);
            String nextStatus = eval.payoutAmount() > 0 ? "WON" : "LOST";
            boolean updated = repository.settleTicket(
                    ticket.id(), nextStatus, eval.prizeLevel(),
                    eval.redHits(), eval.blueHit(), eval.payoutAmount(), now);
            if (updated && eval.payoutAmount() > 0) {
                coinLedger.credit(
                        ticket.userId(),
                        eval.payoutAmount(),
                        GAME_CODE,
                        "lottery:win:" + ticket.id(),
                        "GAME_WIN",
                        "双色球 " + issue.issueNo() + " 期 " + eval.prizeName());
            }
        }

        List<LotteryTicket> allTickets = repository.findAllTicketsByIssue(issue.id());
        int ticketCount = allTickets.size();
        int totalBet = 0;
        int totalPayout = 0;
        int winnerCount = 0;
        for (LotteryTicket ticket : allTickets) {
            totalBet += ticket.betAmount();
            totalPayout += ticket.payoutAmount();
            if ("WON".equals(ticket.status())) {
                winnerCount++;
            }
        }
        repository.markIssueSettled(
                issue.id(), engine.formatReds(draw.redBalls()), draw.blueBall(),
                ticketCount, totalBet, totalPayout, winnerCount, now);
        log.info("双色球开奖完成 issue={} reds={} blue={} tickets={} winners={} payout={}",
                issue.issueNo(), draw.redBalls(), draw.blueBall(), ticketCount, winnerCount, totalPayout);
    }

    public List<IssueView> recentSettled(int limit) {
        return repository.recentSettled(limit).stream()
                .map(IssueView::from)
                .toList();
    }

    public List<IssueView> recentAllForAdmin(int limit) {
        return repository.recentAll(limit).stream()
                .map(IssueView::from)
                .toList();
    }

    public List<TicketView> myTickets(long userId, int limit) {
        return repository.recentTicketsByUser(userId, limit).stream()
                .map(ticket -> TicketView.from(ticket, null))
                .toList();
    }

    private String nextIssueNo(LocalDate today) {
        String prefix = today.format(ISSUE_DATE) + "-";
        int nextSeq = repository.findLatestIssueNoByPrefix(prefix)
                .map(latest -> {
                    int dash = latest.lastIndexOf('-');
                    if (dash < 0 || dash + 1 >= latest.length()) {
                        return 1;
                    }
                    try {
                        return Integer.parseInt(latest.substring(dash + 1)) + 1;
                    } catch (NumberFormatException e) {
                        return 1;
                    }
                })
                .orElse(1);
        return prefix + String.format("%03d", nextSeq);
    }

    private GameConfig currentConfig() {
        return gameCatalogRepository.requireConfig(GAME_CODE);
    }

    private static String normalizeReqId(String clientReqId) {
        if (clientReqId == null) {
            return null;
        }
        String trimmed = clientReqId.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= 64) {
            return trimmed;
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(trimmed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static Long epochMs(LocalDateTime dt) {
        return dt == null ? null : dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public record PrizeTierView(int level, String label, String rule, int multiplier) {
    }

    public record IssueView(
            String issueId,
            String issueNo,
            String status,
            Long openAtMs,
            Long closeAtMs,
            Long drawAtMs,
            Long settledAtMs,
            String openAt,
            String closeAt,
            String drawAt,
            String settledAt,
            String seedCommit,
            String serverSeed,
            List<Integer> redBalls,
            Integer blueBall,
            int ticketCount,
            int totalBet,
            int totalPayout,
            int winnerCount
    ) {
        public static IssueView from(LotteryIssue issue) {
            boolean settled = "SETTLED".equals(issue.status());
            return new IssueView(
                    String.valueOf(issue.id()),
                    issue.issueNo(),
                    issue.status(),
                    epochMs(issue.openAt()),
                    epochMs(issue.closeAt()),
                    epochMs(issue.drawAt()),
                    epochMs(issue.settledAt()),
                    issue.openAt() == null ? null : issue.openAt().toString(),
                    issue.closeAt() == null ? null : issue.closeAt().toString(),
                    issue.drawAt() == null ? null : issue.drawAt().toString(),
                    issue.settledAt() == null ? null : issue.settledAt().toString(),
                    issue.seedCommit(),
                    settled ? issue.serverSeed() : null,
                    issue.redBalls(),
                    issue.blueBall(),
                    issue.ticketCount(),
                    issue.totalBet(),
                    issue.totalPayout(),
                    issue.winnerCount());
        }
    }

    public record LotteryConfigView(
            String gameCode,
            String name,
            boolean enabled,
            int unitPrice,
            int minBet,
            int maxBet,
            int maxPayout,
            int issueSeconds,
            int closeBeforeSeconds,
            long serverTimeMs,
            List<PrizeTierView> prizeTiers,
            IssueView currentIssue
    ) {
    }

    public record TicketView(
            String ticketId,
            String issueId,
            String issueNo,
            List<Integer> redBalls,
            int blueBall,
            int multiple,
            int betAmount,
            String status,
            int prizeLevel,
            String prizeName,
            int redHits,
            boolean blueHit,
            int payoutAmount,
            Integer balanceAfter,
            String createdAt,
            String settledAt
    ) {
        public static TicketView from(LotteryTicket ticket, Integer balanceAfter) {
            return new TicketView(
                    String.valueOf(ticket.id()),
                    String.valueOf(ticket.issueId()),
                    ticket.issueNo(),
                    ticket.redBalls(),
                    ticket.blueBall(),
                    ticket.multiple(),
                    ticket.betAmount(),
                    ticket.status(),
                    ticket.prizeLevel(),
                    LotteryPrizeTier.labelOf(ticket.prizeLevel()),
                    ticket.redHits(),
                    ticket.blueHit(),
                    ticket.payoutAmount(),
                    balanceAfter,
                    ticket.createdAt() == null ? null : ticket.createdAt().toString(),
                    ticket.settledAt() == null ? null : ticket.settledAt().toString());
        }
    }
}
