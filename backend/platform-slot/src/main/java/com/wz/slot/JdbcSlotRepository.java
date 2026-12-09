package com.wz.slot;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcSlotRepository implements SlotRepository {

    private static final TypeReference<List<List<String>>> GRID_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<SlotEngine.WinLine>> WIN_LINES_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JdbcSlotRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(SlotSpinRecord record) {
        jdbcTemplate.update(
                "INSERT INTO slot_spin (id, user_id, client_req_id, bet_amount, payout_amount, net_amount, "
                        + "multiplier, grid_json, win_lines_json, server_seed, seed_commit, balance_after, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                record.id(),
                record.userId(),
                record.clientReqId(),
                record.betAmount(),
                record.payoutAmount(),
                record.netAmount(),
                record.multiplier(),
                toJson(record.grid()),
                toJson(record.winLines()),
                record.serverSeed(),
                record.seedCommit(),
                record.balanceAfter(),
                Timestamp.valueOf(record.createdAt() == null ? LocalDateTime.now() : record.createdAt()));
    }

    @Override
    public Optional<SlotSpinRecord> findByUserAndReqId(long userId, String clientReqId) {
        if (clientReqId == null || clientReqId.isBlank()) {
            return Optional.empty();
        }
        List<SlotSpinRecord> rows = jdbcTemplate.query(
                "SELECT id, user_id, client_req_id, bet_amount, payout_amount, net_amount, multiplier, "
                        + "grid_json, win_lines_json, server_seed, seed_commit, balance_after, created_at "
                        + "FROM slot_spin WHERE user_id = ? AND client_req_id = ?",
                this::mapRow, userId, clientReqId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<SlotSpinRecord> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT id, user_id, client_req_id, bet_amount, payout_amount, net_amount, multiplier, "
                        + "grid_json, win_lines_json, server_seed, seed_commit, balance_after, created_at "
                        + "FROM slot_spin WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                this::mapRow, userId, safeLimit);
    }

    private SlotSpinRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new SlotSpinRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("client_req_id"),
                rs.getInt("bet_amount"),
                rs.getInt("payout_amount"),
                rs.getInt("net_amount"),
                rs.getInt("multiplier"),
                fromJson(rs.getString("grid_json"), GRID_TYPE, List.of()),
                fromJson(rs.getString("win_lines_json"), WIN_LINES_TYPE, List.of()),
                rs.getString("server_seed"),
                rs.getString("seed_commit"),
                rs.getInt("balance_after"),
                ts == null ? null : ts.toLocalDateTime());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("序列化老虎机记录失败", e);
        }
    }

    private <T> T fromJson(String json, TypeReference<T> type, T fallback) {
        if (json == null || json.isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            return fallback;
        }
    }
}
