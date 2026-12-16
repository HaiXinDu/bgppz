package com.wz.score.game.rules;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.id.SnowflakeIdGenerator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class GameRuleRepository {
    private final JdbcTemplate jdbc;
    private final SnowflakeIdGenerator ids;
    private final ObjectMapper mapper;

    public GameRuleRepository(JdbcTemplate jdbc, SnowflakeIdGenerator ids, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.mapper = mapper;
    }

    public boolean gameExists(String code) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM game_catalog WHERE game_code = ?", Integer.class, code);
        return count != null && count > 0;
    }

    public void lockGame(String code) {
        jdbc.queryForObject("SELECT game_code FROM game_catalog WHERE game_code = ? FOR UPDATE", String.class, code);
    }

    public Optional<GameRuleModels.Draft> draft(String code) {
        return jdbc.query("SELECT revision, rules_json FROM game_rule_draft WHERE game_code = ?",
                (rs, row) -> new GameRuleModels.Draft(rs.getLong("revision"), read(rs.getString("rules_json"))), code)
                .stream().findFirst();
    }

    public Optional<GameRuleModels.Active> active(String code) {
        return jdbc.query("""
                SELECT v.id, v.version_no, v.rules_json, v.rules_hash, v.created_by, v.created_at, v.reason
                FROM game_rule_active a JOIN game_rule_version v ON v.id = a.active_version_id AND v.game_code = a.game_code
                WHERE a.game_code = ?
                """, (rs, row) -> new GameRuleModels.Active(
                String.valueOf(rs.getLong("id")), rs.getInt("version_no"), read(rs.getString("rules_json")),
                rs.getString("rules_hash"), rs.getString("created_by"),
                rs.getTimestamp("created_at").toLocalDateTime(), rs.getString("reason")), code).stream().findFirst();
    }

    public long activeRevision(String code) {
        List<Long> rows = jdbc.query("SELECT revision FROM game_rule_active WHERE game_code = ?",
                (rs, row) -> rs.getLong(1), code);
        return rows.isEmpty() ? 0 : rows.getFirst();
    }

    public int nextVersion(String code) {
        Integer next = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) + 1 FROM game_rule_version WHERE game_code = ?", Integer.class, code);
        return next == null ? 1 : next;
    }

    public void upsertDraft(String code, long revision, JsonNode rules, String actor) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int changed = jdbc.update("""
                UPDATE game_rule_draft SET rules_json = ?, revision = ?, updated_by = ?, updated_at = ?
                WHERE game_code = ? AND revision = ?
                """, write(rules), revision, actor, now, code, revision - 1);
        if (changed == 0) {
            jdbc.update("""
                    INSERT INTO game_rule_draft(game_code, schema_version, rules_json, revision, updated_by, updated_at)
                    VALUES(?, ?, ?, ?, ?, ?)
                    """, code, 1, write(rules), revision, actor, now);
        }
    }

    public long insertVersion(String code, JsonNode rules, String hash, String actor, String reason) {
        long id = ids.nextId();
        jdbc.update("""
                INSERT INTO game_rule_version(id, game_code, version_no, schema_version, algorithm_version,
                    rules_json, rules_hash, created_by, created_at, reason)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, code, nextVersion(code), 1, rules.get("algorithmVersion").asText(), write(rules), hash,
                actor, Timestamp.valueOf(LocalDateTime.now()), reason);
        return id;
    }

    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong> activeEpochs =
            new java.util.concurrent.ConcurrentHashMap<>();

    public long activeEpoch(String code) {
        java.util.concurrent.atomic.AtomicLong epoch = activeEpochs.get(code);
        return epoch == null ? 0L : epoch.get();
    }

    public void setActive(String code, long versionId, long revision) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int changed = jdbc.update("""
                UPDATE game_rule_active SET active_version_id = ?, revision = ?, updated_at = ? WHERE game_code = ?
                """, versionId, revision, now, code);
        if (changed == 0) {
            jdbc.update("INSERT INTO game_rule_active(game_code, active_version_id, revision, updated_at) VALUES(?, ?, ?, ?)",
                    code, versionId, revision, now);
        }
        activeEpochs.computeIfAbsent(code, k -> new java.util.concurrent.atomic.AtomicLong()).incrementAndGet();
    }

    public Optional<GameRuleModels.Version> version(String code, long id) {
        return jdbc.query("SELECT * FROM game_rule_version WHERE game_code = ? AND id = ?",
                (rs, row) -> versionRow(rs), code, id).stream().findFirst();
    }

    public List<GameRuleModels.Version> versions(String code, int limit, int offset) {
        return jdbc.query("SELECT * FROM game_rule_version WHERE game_code = ? ORDER BY version_no DESC LIMIT ? OFFSET ?",
                (rs, row) -> versionRow(rs), code, limit, offset);
    }

    public void audit(String actor, String detail) {
        jdbc.update("""
                INSERT INTO control_audit(id, action, policy_id, hand_id, user_id, actor, detail, created_at)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?)
                """, ids.nextId(), "GAME_RULE", null, null, 0L, actor, detail, Timestamp.valueOf(LocalDateTime.now()));
    }

    private GameRuleModels.Version versionRow(ResultSet rs) throws SQLException {
        return new GameRuleModels.Version(String.valueOf(rs.getLong("id")), rs.getString("game_code"),
                rs.getInt("version_no"), read(rs.getString("rules_json")), rs.getString("rules_hash"),
                rs.getString("created_by"), rs.getTimestamp("created_at").toLocalDateTime(), rs.getString("reason"));
    }

    private JsonNode read(String value) {
        try {
            return mapper.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("读取规则JSON失败", e);
        }
    }

    private String write(JsonNode value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化规则JSON失败", e);
        }
    }
}
