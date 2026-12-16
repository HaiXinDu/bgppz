package com.wz.holdem;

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
public class JdbcHoldemRepository implements HoldemRepository {

    private static final TypeReference<List<String>> CARD_LIST_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JdbcHoldemRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(HoldemHandRecord record) {
        jdbcTemplate.update(
                "INSERT INTO holdem_hand (id, user_id, client_req_id, ante_amount, player_invested, pot_amount, "
                        + "street, status, outcome, deck_json, player_cards_json, dealer_cards_json, "
                        + "community_cards_json, player_hand_rank, dealer_hand_rank, last_action_note, "
                        + "payout_amount, net_amount, balance_after, server_seed, seed_commit, created_at, settled_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                record.id(),
                record.userId(),
                record.clientReqId(),
                record.anteAmount(),
                record.playerInvested(),
                record.potAmount(),
                record.street(),
                record.status(),
                record.outcome(),
                toJson(record.deck()),
                toJson(record.playerCards()),
                toJson(record.dealerCards()),
                toJson(record.communityCards()),
                record.playerHandRank(),
                record.dealerHandRank(),
                record.lastActionNote(),
                record.payoutAmount(),
                record.netAmount(),
                record.balanceAfter(),
                record.serverSeed(),
                record.seedCommit(),
                Timestamp.valueOf(record.createdAt() == null ? LocalDateTime.now() : record.createdAt()),
                record.settledAt() == null ? null : Timestamp.valueOf(record.settledAt()));
    }

    @Override
    public void update(HoldemHandRecord record) {
        jdbcTemplate.update(
                "UPDATE holdem_hand SET player_invested = ?, pot_amount = ?, street = ?, status = ?, outcome = ?, "
                        + "community_cards_json = ?, player_hand_rank = ?, dealer_hand_rank = ?, last_action_note = ?, "
                        + "payout_amount = ?, net_amount = ?, balance_after = ?, settled_at = ? WHERE id = ?",
                record.playerInvested(),
                record.potAmount(),
                record.street(),
                record.status(),
                record.outcome(),
                toJson(record.communityCards()),
                record.playerHandRank(),
                record.dealerHandRank(),
                record.lastActionNote(),
                record.payoutAmount(),
                record.netAmount(),
                record.balanceAfter(),
                record.settledAt() == null ? null : Timestamp.valueOf(record.settledAt()),
                record.id());
    }

    @Override
    public Optional<HoldemHandRecord> findById(long id) {
        List<HoldemHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE id = ?",
                this::mapRow, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<HoldemHandRecord> findActiveByUser(long userId) {
        List<HoldemHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? AND status = 'PLAYING' ORDER BY created_at DESC, id DESC LIMIT 1",
                this::mapRow, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<HoldemHandRecord> findByUserAndReqId(long userId, String clientReqId) {
        if (clientReqId == null || clientReqId.isBlank()) {
            return Optional.empty();
        }
        List<HoldemHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? AND client_req_id = ?",
                this::mapRow, userId, clientReqId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<HoldemHandRecord> findLatestSettled(long userId) {
        List<HoldemHandRecord> rows = jdbcTemplate.query(
                baseSelect() + "WHERE user_id = ? AND status = 'SETTLED' AND settled_at IS NOT NULL "
                        + "ORDER BY settled_at DESC, id DESC LIMIT 1",
                this::mapRow, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public int countCreatedSince(long userId, LocalDateTime since) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM holdem_hand WHERE user_id = ? AND created_at >= ?",
                Integer.class, userId, Timestamp.valueOf(since));
        return count == null ? 0 : count;
    }

    @Override
    public List<HoldemHandRecord> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT id, user_id, client_req_id, ante_amount, player_invested, pot_amount, street, status, "
                        + "outcome, NULL AS deck_json, player_cards_json, dealer_cards_json, community_cards_json, "
                        + "player_hand_rank, dealer_hand_rank, last_action_note, payout_amount, net_amount, "
                        + "balance_after, server_seed, seed_commit, created_at, settled_at FROM holdem_hand "
                        + "WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                this::mapRow, userId, safeLimit);
    }

    private String baseSelect() {
        return "SELECT id, user_id, client_req_id, ante_amount, player_invested, pot_amount, street, status, "
                + "outcome, deck_json, player_cards_json, dealer_cards_json, community_cards_json, "
                + "player_hand_rank, dealer_hand_rank, last_action_note, payout_amount, net_amount, "
                + "balance_after, server_seed, seed_commit, created_at, settled_at FROM holdem_hand ";
    }

    private HoldemHandRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp createdTs = rs.getTimestamp("created_at");
        Timestamp settledTs = rs.getTimestamp("settled_at");
        return new HoldemHandRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("client_req_id"),
                rs.getInt("ante_amount"),
                rs.getInt("player_invested"),
                rs.getInt("pot_amount"),
                rs.getString("street"),
                rs.getString("status"),
                rs.getString("outcome"),
                fromJson(rs.getString("deck_json")),
                fromJson(rs.getString("player_cards_json")),
                fromJson(rs.getString("dealer_cards_json")),
                fromJson(rs.getString("community_cards_json")),
                rs.getString("player_hand_rank"),
                rs.getString("dealer_hand_rank"),
                rs.getString("last_action_note"),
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
            throw new IllegalStateException("序列化德州牌面失败", e);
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
