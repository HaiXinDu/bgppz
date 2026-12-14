package com.wz.score.game.rules;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoundRules implements RoundRules {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final GameRuleRepository repository;
    private final int rakePercent;

    public JdbcRoundRules(JdbcTemplate jdbc, ObjectMapper mapper, GameRuleRepository repository,
                          @Value("${platform.holdem.rake-percent:5}") int rakePercent) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.repository = repository;
        this.rakePercent = Math.clamp(rakePercent, 0, 50);
    }

    @Override
    public Snapshot current(String code, int maxPayout) {
        return repository.active(code)
                .map(v -> checked(code, v.version(), v.rules(), v.rulesHash(), maxPayout))
                .orElseGet(() -> {
                    if (repository.activeRevision(code) != 0) {
                        throw new IllegalStateException("规则版本缺失: " + code);
                    }
                    return new Snapshot(0, RoundRules.defaults(code, rakePercent), maxPayout);
                });
    }

    @Override
    public void bind(String code, long id, Snapshot snapshot) {
        jdbc.update("""
                INSERT INTO game_round_rule(game_code, round_id, version_no, rules_hash, rules_json, max_payout, created_at)
                VALUES(?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """, code, id, snapshot.version(), GameRuleValidator.hash(snapshot.values()),
                snapshot.values().toString(), snapshot.maxPayout());
    }

    @Override
    public Snapshot forRound(String code, long id, int legacyMaxPayout) {
        return jdbc.query("""
                SELECT version_no, rules_json, rules_hash, max_payout FROM game_round_rule
                WHERE game_code = ? AND round_id = ?
                """, (rs, row) -> {
            try {
                return checked(code, rs.getInt(1), mapper.readTree(rs.getString(2)), rs.getString(3), rs.getInt(4));
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("无法读取本局规则", ex);
            }
        }, code, id).stream().findFirst()
                // Hands already in flight before V27 used built-in parameters.
                .orElseGet(() -> new Snapshot(0, RoundRules.defaults(code, rakePercent), legacyMaxPayout));
    }

    private Snapshot checked(String code, int version, JsonNode rules, String hash, int maxPayout) {
        JsonNode valid = GameRuleValidator.validate(code, mapper.convertValue(rules, new TypeReference<>() {}));
        if (!GameRuleValidator.hash(valid).equals(hash)) {
            throw new IllegalStateException("规则哈希校验失败: " + code);
        }
        return new Snapshot(version, valid, maxPayout);
    }
}
