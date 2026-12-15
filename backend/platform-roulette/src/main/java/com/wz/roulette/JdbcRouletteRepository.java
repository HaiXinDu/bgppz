package com.wz.roulette;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class JdbcRouletteRepository implements RouletteRepository {

    private static final String ROUND_COLUMNS =
            "id, round_no, status, bet_open_at, bet_close_at, settle_at, next_round_at, settled_at, "
                    + "server_seed, seed_commit, winning_number, winning_color, "
                    + "bet_count, total_bet, total_payout, winner_count, created_at, updated_at";

    private static final String BET_COLUMNS =
            "id, round_id, round_no, user_id, client_req_id, bet_type, bet_number, bet_key, "
                    + "bet_amount, multiplier, status, payout_amount, created_at, settled_at";

    private final JdbcTemplate jdbcTemplate;

    public JdbcRouletteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<RouletteRound> findLatestRound() {
        List<RouletteRound> rows = jdbcTemplate.query(
                "SELECT " + ROUND_COLUMNS + " FROM roulette_round ORDER BY id DESC LIMIT 1",
                JdbcRouletteRepository::mapRound);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<RouletteRound> findByRoundNo(String roundNo) {
        List<RouletteRound> rows = jdbcTemplate.query(
                "SELECT " + ROUND_COLUMNS + " FROM roulette_round WHERE round_no = ?",
                JdbcRouletteRepository::mapRound, roundNo);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<String> findLatestRoundNoByPrefix(String prefix) {
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT round_no FROM roulette_round WHERE round_no LIKE ? "
                        + "ORDER BY LENGTH(round_no) DESC, round_no DESC LIMIT 1",
                String.class, prefix + "%");
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<RouletteRound> recentSettled(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + ROUND_COLUMNS + " FROM roulette_round WHERE status = 'SETTLED' ORDER BY settled_at DESC, id DESC LIMIT ?",
                JdbcRouletteRepository::mapRound, safeLimit);
    }

    @Override
    public List<RouletteRound> recentAll(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + ROUND_COLUMNS + " FROM roulette_round ORDER BY id DESC LIMIT ?",
                JdbcRouletteRepository::mapRound, safeLimit);
    }

    @Override
    public void insertRound(RouletteRound round) {
        jdbcTemplate.update(
                "INSERT INTO roulette_round (" + ROUND_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                round.id(),
                round.roundNo(),
                round.status(),
                ts(round.betOpenAt()),
                ts(round.betCloseAt()),
                ts(round.settleAt()),
                ts(round.nextRoundAt()),
                ts(round.settledAt()),
                round.serverSeed(),
                round.seedCommit(),
                round.winningNumber(),
                round.winningColor(),
                round.betCount(),
                round.totalBet(),
                round.totalPayout(),
                round.winnerCount(),
                ts(round.createdAt()),
                ts(round.updatedAt()));
    }

    @Override
    public boolean tryTransitionToSpinning(long roundId, int winningNumber, String winningColor, LocalDateTime now) {
        int updated = jdbcTemplate.update(
                "UPDATE roulette_round SET status = 'SPINNING', winning_number = ?, winning_color = ?, updated_at = ? "
                        + "WHERE id = ? AND status = 'BETTING'",
                winningNumber, winningColor, Timestamp.valueOf(now), roundId);
        return updated == 1;
    }

    @Override
    public boolean tryMarkSettled(long roundId, int betCount, int totalBet, int totalPayout,
                                  int winnerCount, LocalDateTime settledAt) {
        Timestamp ts = Timestamp.valueOf(settledAt);
        int updated = jdbcTemplate.update(
                "UPDATE roulette_round SET status = 'SETTLED', bet_count = ?, total_bet = ?, total_payout = ?, "
                        + "winner_count = ?, settled_at = ?, updated_at = ? WHERE id = ? AND status = 'SPINNING'",
                betCount, totalBet, totalPayout, winnerCount, ts, ts, roundId);
        return updated == 1;
    }

    @Override
    public void incrementRoundBet(long roundId, int betAmount, LocalDateTime now) {
        jdbcTemplate.update(
                "UPDATE roulette_round SET bet_count = bet_count + 1, total_bet = total_bet + ?, updated_at = ? WHERE id = ?",
                betAmount, Timestamp.valueOf(now), roundId);
    }

    @Override
    public void insertBet(RouletteBet bet) {
        jdbcTemplate.update(
                "INSERT INTO roulette_bet (" + BET_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                bet.id(),
                bet.roundId(),
                bet.roundNo(),
                bet.userId(),
                bet.clientReqId(),
                bet.betType().name(),
                bet.betNumber(),
                bet.betKey(),
                bet.betAmount(),
                bet.multiplier(),
                bet.status(),
                bet.payoutAmount(),
                ts(bet.createdAt()),
                ts(bet.settledAt()));
    }

    @Override
    public Optional<RouletteBet> findBetByUserAndReqId(long userId, String clientReqId) {
        if (clientReqId == null || clientReqId.isBlank()) {
            return Optional.empty();
        }
        List<RouletteBet> rows = jdbcTemplate.query(
                "SELECT " + BET_COLUMNS + " FROM roulette_bet WHERE user_id = ? AND client_req_id = ?",
                JdbcRouletteRepository::mapBet, userId, clientReqId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public int sumUserBetInRound(long roundId, long userId) {
        Integer sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(bet_amount), 0) FROM roulette_bet WHERE round_id = ? AND user_id = ?",
                Integer.class, roundId, userId);
        return sum == null ? 0 : sum;
    }

    @Override
    public Map<String, Integer> sumPoolByBetKey(long roundId) {
        Map<String, Integer> pool = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT bet_key, COALESCE(SUM(bet_amount), 0) AS total FROM roulette_bet WHERE round_id = ? GROUP BY bet_key",
                rs -> {
                    pool.put(rs.getString("bet_key"), rs.getInt("total"));
                },
                roundId);
        return pool;
    }

    @Override
    public List<RouletteBet> findPendingBetsByRound(long roundId) {
        return jdbcTemplate.query(
                "SELECT " + BET_COLUMNS + " FROM roulette_bet WHERE round_id = ? AND status = 'PENDING' ORDER BY id ASC",
                JdbcRouletteRepository::mapBet, roundId);
    }

    @Override
    public List<RouletteBet> findAllBetsByRound(long roundId) {
        return jdbcTemplate.query(
                "SELECT " + BET_COLUMNS + " FROM roulette_bet WHERE round_id = ? ORDER BY id ASC",
                JdbcRouletteRepository::mapBet, roundId);
    }

    @Override
    public boolean settleBet(long betId, String status, int payoutAmount, LocalDateTime settledAt) {
        int updated = jdbcTemplate.update(
                "UPDATE roulette_bet SET status = ?, payout_amount = ?, settled_at = ? WHERE id = ? AND status = 'PENDING'",
                status, payoutAmount, Timestamp.valueOf(settledAt), betId);
        return updated == 1;
    }

    @Override
    public List<RouletteBet> recentBetsByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + BET_COLUMNS + " FROM roulette_bet WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                JdbcRouletteRepository::mapBet, userId, safeLimit);
    }

    private static RouletteRound mapRound(ResultSet rs, int rowNum) throws SQLException {
        int winNum = rs.getInt("winning_number");
        Integer winNumObj = rs.wasNull() ? null : winNum;
        return new RouletteRound(
                rs.getLong("id"),
                rs.getString("round_no"),
                rs.getString("status"),
                dt(rs.getTimestamp("bet_open_at")),
                dt(rs.getTimestamp("bet_close_at")),
                dt(rs.getTimestamp("settle_at")),
                dt(rs.getTimestamp("next_round_at")),
                dt(rs.getTimestamp("settled_at")),
                rs.getString("server_seed"),
                rs.getString("seed_commit"),
                winNumObj,
                rs.getString("winning_color"),
                rs.getInt("bet_count"),
                rs.getInt("total_bet"),
                rs.getInt("total_payout"),
                rs.getInt("winner_count"),
                dt(rs.getTimestamp("created_at")),
                dt(rs.getTimestamp("updated_at")));
    }

    private static RouletteBet mapBet(ResultSet rs, int rowNum) throws SQLException {
        int num = rs.getInt("bet_number");
        Integer numObj = rs.wasNull() ? null : num;
        return new RouletteBet(
                rs.getLong("id"),
                rs.getLong("round_id"),
                rs.getString("round_no"),
                rs.getLong("user_id"),
                rs.getString("client_req_id"),
                RouletteBetType.valueOf(rs.getString("bet_type")),
                numObj,
                rs.getString("bet_key"),
                rs.getInt("bet_amount"),
                rs.getInt("multiplier"),
                rs.getString("status"),
                rs.getInt("payout_amount"),
                dt(rs.getTimestamp("created_at")),
                dt(rs.getTimestamp("settled_at")));
    }

    private static Timestamp ts(LocalDateTime dt) {
        return dt == null ? null : Timestamp.valueOf(dt);
    }

    private static LocalDateTime dt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}
