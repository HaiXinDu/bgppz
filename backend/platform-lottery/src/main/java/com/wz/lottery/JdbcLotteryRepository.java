package com.wz.lottery;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcLotteryRepository implements LotteryRepository {

    private static final String ISSUE_COLUMNS =
            "id, issue_no, status, open_at, close_at, draw_at, settled_at, "
                    + "server_seed, seed_commit, red_balls, blue_ball, "
                    + "ticket_count, total_bet, total_payout, winner_count, created_at, updated_at";

    private static final String TICKET_COLUMNS =
            "id, issue_id, issue_no, user_id, client_req_id, red_balls, blue_ball, multiple, bet_amount, "
                    + "status, prize_level, red_hits, blue_hit, payout_amount, created_at, settled_at";

    private final JdbcTemplate jdbcTemplate;
    private final LotteryEngine engine;

    public JdbcLotteryRepository(JdbcTemplate jdbcTemplate, LotteryEngine engine) {
        this.jdbcTemplate = jdbcTemplate;
        this.engine = engine;
    }

    @Override
    public Optional<LotteryIssue> findCurrentOpen() {
        List<LotteryIssue> rows = jdbcTemplate.query(
                "SELECT " + ISSUE_COLUMNS + " FROM lottery_issue WHERE status = 'OPEN' ORDER BY id DESC LIMIT 1",
                this::mapIssue);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<LotteryIssue> findByIssueNo(String issueNo) {
        List<LotteryIssue> rows = jdbcTemplate.query(
                "SELECT " + ISSUE_COLUMNS + " FROM lottery_issue WHERE issue_no = ?",
                this::mapIssue, issueNo);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<String> findLatestIssueNoByPrefix(String prefix) {
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT issue_no FROM lottery_issue WHERE issue_no LIKE ? ORDER BY issue_no DESC LIMIT 1",
                String.class, prefix + "%");
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<LotteryIssue> findDueForDraw(LocalDateTime now) {
        return jdbcTemplate.query(
                "SELECT " + ISSUE_COLUMNS + " FROM lottery_issue WHERE status = 'OPEN' AND draw_at <= ? ORDER BY draw_at ASC",
                this::mapIssue, Timestamp.valueOf(now));
    }

    @Override
    public List<LotteryIssue> findStaleDrawing(LocalDateTime updatedBefore) {
        return jdbcTemplate.query(
                "SELECT " + ISSUE_COLUMNS + " FROM lottery_issue WHERE status = 'DRAWING' AND updated_at <= ? ORDER BY id ASC",
                this::mapIssue, Timestamp.valueOf(updatedBefore));
    }

    @Override
    public List<LotteryIssue> recentSettled(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + ISSUE_COLUMNS + " FROM lottery_issue WHERE status = 'SETTLED' ORDER BY settled_at DESC, id DESC LIMIT ?",
                this::mapIssue, safeLimit);
    }

    @Override
    public List<LotteryIssue> recentAll(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + ISSUE_COLUMNS + " FROM lottery_issue ORDER BY id DESC LIMIT ?",
                this::mapIssue, safeLimit);
    }

    @Override
    public void insertIssue(LotteryIssue issue) {
        jdbcTemplate.update(
                "INSERT INTO lottery_issue (" + ISSUE_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                issue.id(),
                issue.issueNo(),
                issue.status(),
                ts(issue.openAt()),
                ts(issue.closeAt()),
                ts(issue.drawAt()),
                ts(issue.settledAt()),
                issue.serverSeed(),
                issue.seedCommit(),
                issue.redBalls().isEmpty() ? null : engine.formatReds(issue.redBalls()),
                issue.blueBall(),
                issue.ticketCount(),
                issue.totalBet(),
                issue.totalPayout(),
                issue.winnerCount(),
                ts(issue.createdAt()),
                ts(issue.updatedAt()));
    }

    @Override
    public boolean tryClaimDrawing(long issueId, LocalDateTime now) {
        int updated = jdbcTemplate.update(
                "UPDATE lottery_issue SET status = 'DRAWING', updated_at = ? WHERE id = ? AND status = 'OPEN'",
                Timestamp.valueOf(now), issueId);
        return updated == 1;
    }

    @Override
    public void incrementIssueTotals(long issueId, int betAmount, LocalDateTime now) {
        jdbcTemplate.update(
                "UPDATE lottery_issue SET ticket_count = ticket_count + 1, total_bet = total_bet + ?, updated_at = ? WHERE id = ?",
                betAmount, Timestamp.valueOf(now), issueId);
    }

    @Override
    public void markIssueSettled(long issueId, String redBalls, int blueBall,
                                 int ticketCount, int totalBet, int totalPayout,
                                 int winnerCount, LocalDateTime settledAt) {
        Timestamp ts = Timestamp.valueOf(settledAt);
        jdbcTemplate.update(
                "UPDATE lottery_issue SET status = 'SETTLED', red_balls = ?, blue_ball = ?, "
                        + "ticket_count = ?, total_bet = ?, total_payout = ?, winner_count = ?, "
                        + "settled_at = ?, updated_at = ? WHERE id = ?",
                redBalls, blueBall, ticketCount, totalBet, totalPayout, winnerCount, ts, ts, issueId);
    }

    @Override
    public void insertTicket(LotteryTicket ticket) {
        jdbcTemplate.update(
                "INSERT INTO lottery_ticket (" + TICKET_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                ticket.id(),
                ticket.issueId(),
                ticket.issueNo(),
                ticket.userId(),
                ticket.clientReqId(),
                engine.formatReds(ticket.redBalls()),
                ticket.blueBall(),
                ticket.multiple(),
                ticket.betAmount(),
                ticket.status(),
                ticket.prizeLevel(),
                ticket.redHits(),
                ticket.blueHit() ? 1 : 0,
                ticket.payoutAmount(),
                ts(ticket.createdAt()),
                ts(ticket.settledAt()));
    }

    @Override
    public Optional<LotteryTicket> findTicketByUserAndReqId(long userId, String clientReqId) {
        if (clientReqId == null || clientReqId.isBlank()) {
            return Optional.empty();
        }
        List<LotteryTicket> rows = jdbcTemplate.query(
                "SELECT " + TICKET_COLUMNS + " FROM lottery_ticket WHERE user_id = ? AND client_req_id = ?",
                this::mapTicket, userId, clientReqId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<LotteryTicket> findAllTicketsByIssue(long issueId) {
        return jdbcTemplate.query(
                "SELECT " + TICKET_COLUMNS + " FROM lottery_ticket WHERE issue_id = ? ORDER BY id ASC",
                this::mapTicket, issueId);
    }

    @Override
    public List<LotteryTicket> findPendingTicketsByIssue(long issueId) {
        return jdbcTemplate.query(
                "SELECT " + TICKET_COLUMNS + " FROM lottery_ticket WHERE issue_id = ? AND status = 'PENDING' ORDER BY id ASC",
                this::mapTicket, issueId);
    }

    @Override
    public boolean settleTicket(long ticketId, String status, int prizeLevel,
                                int redHits, boolean blueHit, int payoutAmount, LocalDateTime settledAt) {
        int updated = jdbcTemplate.update(
                "UPDATE lottery_ticket SET status = ?, prize_level = ?, red_hits = ?, blue_hit = ?, "
                        + "payout_amount = ?, settled_at = ? WHERE id = ? AND status = 'PENDING'",
                status, prizeLevel, redHits, blueHit ? 1 : 0, payoutAmount, Timestamp.valueOf(settledAt), ticketId);
        return updated == 1;
    }

    @Override
    public List<LotteryTicket> recentTicketsByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + TICKET_COLUMNS + " FROM lottery_ticket WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                this::mapTicket, userId, safeLimit);
    }

    private LotteryIssue mapIssue(ResultSet rs, int rowNum) throws SQLException {
        int blue = rs.getInt("blue_ball");
        Integer blueObj = rs.wasNull() ? null : blue;
        return new LotteryIssue(
                rs.getLong("id"),
                rs.getString("issue_no"),
                rs.getString("status"),
                dt(rs.getTimestamp("open_at")),
                dt(rs.getTimestamp("close_at")),
                dt(rs.getTimestamp("draw_at")),
                dt(rs.getTimestamp("settled_at")),
                rs.getString("server_seed"),
                rs.getString("seed_commit"),
                engine.parseReds(rs.getString("red_balls")),
                blueObj,
                rs.getInt("ticket_count"),
                rs.getInt("total_bet"),
                rs.getInt("total_payout"),
                rs.getInt("winner_count"),
                dt(rs.getTimestamp("created_at")),
                dt(rs.getTimestamp("updated_at")));
    }

    private LotteryTicket mapTicket(ResultSet rs, int rowNum) throws SQLException {
        return new LotteryTicket(
                rs.getLong("id"),
                rs.getLong("issue_id"),
                rs.getString("issue_no"),
                rs.getLong("user_id"),
                rs.getString("client_req_id"),
                engine.parseReds(rs.getString("red_balls")),
                rs.getInt("blue_ball"),
                rs.getInt("multiple"),
                rs.getInt("bet_amount"),
                rs.getString("status"),
                rs.getInt("prize_level"),
                rs.getInt("red_hits"),
                rs.getBoolean("blue_hit"),
                rs.getInt("payout_amount"),
                dt(rs.getTimestamp("created_at")),
                dt(rs.getTimestamp("settled_at")));
    }

    private static Timestamp ts(LocalDateTime value) {
        return value == null ? null : Timestamp.valueOf(value);
    }

    private static LocalDateTime dt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}
