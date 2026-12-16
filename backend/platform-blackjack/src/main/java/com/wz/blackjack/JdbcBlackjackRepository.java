package com.wz.blackjack;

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
public class JdbcBlackjackRepository implements BlackjackRepository {

    private static final TypeReference<List<String>> CARD_LIST_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JdbcBlackjackRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(BlackjackHandRecord record) {
        jdbcTemplate.update(
                "INSERT INTO blackjack_hand (id, user_id, client_req_id, bet_amount, doubled, deck_json, "
                        + "player_cards_json, dealer_cards_json, status, outcome, payout_amount, net_amount, "
                        + "balance_after, server_seed, seed_commit, created_at, settled_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                record.id(),
                record.userId(),
                record.clientReqId(),
                record.betAmount(),
                record.doubled() ? 1 : 0,
                toJson(record.deck()),
                toJson(record.playerCards()),
                toJson(record.dealerCards()),
                record.status(),
                record.outcome(),
                record.payoutAmount(),
                record.netAmount(),
                record.balanceAfter(),
                record.serverSeed(),
                record.seedCommit(),
                Timestamp.valueOf(record.createdAt() == null ? LocalDateTime.now() : record.createdAt()),
                record.settledAt() == null ? null : Timestamp.valueOf(record.settledAt()));
    }

    @Override
    public void update(BlackjackHandRecord record) {
        jdbcTemplate.update(
                "UPDATE blackjack_hand SET bet_amount = ?, doubled = ?, player_cards_json = ?, "
                        + "dealer_cards_json = ?, status = ?, outcome = ?, payout_amount = ?, net_amount = ?, "
                        + "balance_after = ?, settled_at = ? WHERE id = ?",
                record.betAmount(),
                record.doubled() ? 1 : 0,
                toJson(record.playerCards()),
                toJson(record.dealerCards()),
                record.status(),
                record.outcome(),
                record.payoutAmount(),
                record.netAmount(),
                record.balanceAfter(),
                record.settledAt() == null ? null : Timestamp.valueOf(record.settledAt()),
                record.id());
    }

    @Override
    public Optional<BlackjackHandRecord> findById(long id) {
        List<BlackjackHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE id = ?",
                this::mapRow, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<BlackjackHandRecord> findActiveByUser(long userId) {
        List<BlackjackHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? AND status = 'PLAYING' ORDER BY created_at DESC, id DESC LIMIT 1",
                this::mapRow, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<BlackjackHandRecord> findByUserAndReqId(long userId, String clientReqId) {
        if (clientReqId == null || clientReqId.isBlank()) {
            return Optional.empty();
        }
        List<BlackjackHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? AND client_req_id = ?",
                this::mapRow, userId, clientReqId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<BlackjackHandRecord> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT id, user_id, client_req_id, bet_amount, doubled, NULL AS deck_json, player_cards_json, "
                        + "dealer_cards_json, status, outcome, payout_amount, net_amount, balance_after, "
                        + "server_seed, seed_commit, created_at, settled_at FROM blackjack_hand "
                        + "WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                this::mapRow, userId, safeLimit);
    }

    private String baseSelect() {
        return "SELECT id, user_id, client_req_id, bet_amount, doubled, deck_json, player_cards_json, "
                + "dealer_cards_json, status, outcome, payout_amount, net_amount, balance_after, "
                + "server_seed, seed_commit, created_at, settled_at FROM blackjack_hand ";
    }

    private BlackjackHandRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp createdTs = rs.getTimestamp("created_at");
        Timestamp settledTs = rs.getTimestamp("settled_at");
        return new BlackjackHandRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("client_req_id"),
                rs.getInt("bet_amount"),
                rs.getBoolean("doubled"),
                fromJson(rs.getString("deck_json")),
                fromJson(rs.getString("player_cards_json")),
                fromJson(rs.getString("dealer_cards_json")),
                rs.getString("status"),
                rs.getString("outcome"),
                rs.getInt("payout_amount"),
                rs.getInt("net_amount"),
                rs.getInt("balance_after"),
                rs.getString("server_seed"),
                rs.getString("seed_commit"),
                createdTs == null ? null : createdTs.toLocalDateTime(),
                settledTs == null ? null : settledTs.toLocalDateTime());
    }

    private String toJson(List<String> cards) {
        try {
            return objectMapper.writeValueAsString(cards == null ? List.of() : cards);
        } catch (Exception e) {
            throw new IllegalStateException("序列化 21 点牌面失败", e);
        }
    }

    private List<String> fromJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(raw, CARD_LIST_TYPE);
        } catch (Exception e) {
            return List.of();
        }
    }
}
