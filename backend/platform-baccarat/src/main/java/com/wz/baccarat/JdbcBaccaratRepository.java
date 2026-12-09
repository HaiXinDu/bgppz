package com.wz.baccarat;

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
public class JdbcBaccaratRepository implements BaccaratRepository {

    private static final TypeReference<List<String>> CARD_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<BaccaratEngine.SettledBet>> BET_LIST_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JdbcBaccaratRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(BaccaratRoundRecord record) {
        jdbcTemplate.update(
                "INSERT INTO baccarat_round (id, user_id, client_req_id, bets_json, total_bet, total_payout, "
                        + "net_amount, player_cards_json, banker_cards_json, player_points, banker_points, winner, "
                        + "player_pair, banker_pair, banker_six, balance_after, server_seed, seed_commit, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                record.id(),
                record.userId(),
                record.clientReqId(),
                toJson(record.bets()),
                record.totalBet(),
                record.totalPayout(),
                record.netAmount(),
                toJson(record.playerCards()),
                toJson(record.bankerCards()),
                record.playerPoints(),
                record.bankerPoints(),
                record.winner(),
                record.playerPair() ? 1 : 0,
                record.bankerPair() ? 1 : 0,
                record.bankerSix() ? 1 : 0,
                record.balanceAfter(),
                record.serverSeed(),
                record.seedCommit(),
                Timestamp.valueOf(record.createdAt() == null ? LocalDateTime.now() : record.createdAt()));
    }

    @Override
    public Optional<BaccaratRoundRecord> findByUserAndReqId(long userId, String clientReqId) {
        if (clientReqId == null || clientReqId.isBlank()) {
            return Optional.empty();
        }
        List<BaccaratRoundRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? AND client_req_id = ?",
                this::mapRow, userId, clientReqId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<BaccaratRoundRecord> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 60));
        return jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                this::mapRow, userId, safeLimit);
    }

    private String baseSelect() {
        return "SELECT id, user_id, client_req_id, bets_json, total_bet, total_payout, net_amount, "
                + "player_cards_json, banker_cards_json, player_points, banker_points, winner, "
                + "player_pair, banker_pair, banker_six, balance_after, server_seed, seed_commit, created_at "
                + "FROM baccarat_round ";
    }

    private BaccaratRoundRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new BaccaratRoundRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("client_req_id"),
                fromJson(rs.getString("bets_json"), BET_LIST_TYPE),
                rs.getInt("total_bet"),
                rs.getInt("total_payout"),
                rs.getInt("net_amount"),
                fromJson(rs.getString("player_cards_json"), CARD_LIST_TYPE),
                fromJson(rs.getString("banker_cards_json"), CARD_LIST_TYPE),
                rs.getInt("player_points"),
                rs.getInt("banker_points"),
                rs.getString("winner"),
                rs.getBoolean("player_pair"),
                rs.getBoolean("banker_pair"),
                rs.getBoolean("banker_six"),
                rs.getInt("balance_after"),
                rs.getString("server_seed"),
                rs.getString("seed_commit"),
                ts == null ? null : ts.toLocalDateTime());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? List.of() : value);
        } catch (Exception e) {
            throw new IllegalStateException("序列化百家乐数据失败", e);
        }
    }

    private <T> List<T> fromJson(String raw, TypeReference<List<T>> type) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(raw, type);
        } catch (Exception e) {
            return List.of();
        }
    }
}
