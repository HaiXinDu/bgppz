package com.wz.mahjong;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public class JdbcMahjongRepository implements MahjongRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcMahjongRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void saveMatch(MahjongMatchRecord match, List<MahjongPlayerRecord> playerRecords) {
        jdbcTemplate.update(
                "INSERT INTO mahjong_match (id, table_id, room_code, round_no, practice, base_score, "
                        + "dealer_seat, winner_seat, loser_seat, win_type, fan_summary, multiplier, "
                        + "server_seed, seed_commit, players_json, started_at, ended_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                match.id(),
                match.tableId(),
                match.roomCode(),
                match.roundNo(),
                match.practice() ? 1 : 0,
                match.baseScore(),
                match.dealerSeat(),
                match.winnerSeat(),
                match.loserSeat(),
                match.winType(),
                match.fanSummary(),
                match.multiplier(),
                match.serverSeed(),
                match.seedCommit(),
                match.playersJson(),
                ts(match.startedAt()),
                ts(match.endedAt()));

        for (MahjongPlayerRecord rec : playerRecords) {
            jdbcTemplate.update(
                    "INSERT INTO mahjong_player_record (id, match_id, user_id, room_code, seat_no, practice, "
                            + "base_score, win_type, fan_summary, won, delta, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    rec.id(),
                    rec.matchId(),
                    rec.userId(),
                    rec.roomCode(),
                    rec.seatNo(),
                    rec.practice() ? 1 : 0,
                    rec.baseScore(),
                    rec.winType(),
                    rec.fanSummary(),
                    rec.won() ? 1 : 0,
                    rec.delta(),
                    ts(rec.createdAt()));
        }
    }

    @Override
    public List<MahjongPlayerRecord> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT id, match_id, user_id, room_code, seat_no, practice, base_score, "
                        + "win_type, fan_summary, won, delta, created_at "
                        + "FROM mahjong_player_record WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                JdbcMahjongRepository::mapPlayerRecord, userId, safeLimit);
    }

    @Override
    public List<MahjongMatchRecord> recentMatches(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT id, table_id, room_code, round_no, practice, base_score, dealer_seat, "
                        + "winner_seat, loser_seat, win_type, fan_summary, multiplier, "
                        + "server_seed, seed_commit, players_json, started_at, ended_at "
                        + "FROM mahjong_match ORDER BY ended_at DESC, id DESC LIMIT ?",
                JdbcMahjongRepository::mapMatchRecord, safeLimit);
    }

    private static MahjongPlayerRecord mapPlayerRecord(ResultSet rs, int rowNum) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new MahjongPlayerRecord(
                rs.getLong("id"),
                rs.getLong("match_id"),
                rs.getLong("user_id"),
                rs.getString("room_code"),
                rs.getInt("seat_no"),
                rs.getBoolean("practice"),
                rs.getInt("base_score"),
                rs.getString("win_type"),
                rs.getString("fan_summary"),
                rs.getBoolean("won"),
                rs.getInt("delta"),
                ts == null ? null : ts.toLocalDateTime());
    }

    private static MahjongMatchRecord mapMatchRecord(ResultSet rs, int rowNum) throws SQLException {
        int w = rs.getInt("winner_seat");
        Integer winner = rs.wasNull() ? null : w;
        int l = rs.getInt("loser_seat");
        Integer loser = rs.wasNull() ? null : l;
        return new MahjongMatchRecord(
                rs.getLong("id"),
                rs.getLong("table_id"),
                rs.getString("room_code"),
                rs.getInt("round_no"),
                rs.getBoolean("practice"),
                rs.getInt("base_score"),
                rs.getInt("dealer_seat"),
                winner,
                loser,
                rs.getString("win_type"),
                rs.getString("fan_summary"),
                rs.getInt("multiplier"),
                rs.getString("server_seed"),
                rs.getString("seed_commit"),
                rs.getString("players_json"),
                dt(rs.getTimestamp("started_at")),
                dt(rs.getTimestamp("ended_at")));
    }

    private static Timestamp ts(LocalDateTime dt) {
        return dt == null ? null : Timestamp.valueOf(dt);
    }

    private static LocalDateTime dt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}
