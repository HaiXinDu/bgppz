package com.wz.score.game.rules;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.cache.TtlCache;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoundRules implements RoundRules {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final GameRuleRepository repository;
    private final int rakePercent;

    private record CachedRule(long epoch, int version, JsonNode values, String hash, String serializedJson) {
    }

    /** 活跃规则缓存（30s TTL + repository activeEpoch 写后即时失效），消除每局重复查库、JSON 校验与双次 SHA-256。 */
    private final TtlCache<String, CachedRule> activeCache = new TtlCache<>(30_000L, 64);

    public JdbcRoundRules(JdbcTemplate jdbc, ObjectMapper mapper, GameRuleRepository repository,
                          @Value("${platform.holdem.rake-percent:5}") int rakePercent) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.repository = repository;
        this.rakePercent = Math.clamp(rakePercent, 0, 50);
    }

    public void evict(String code) {
        if (code == null) {
            activeCache.invalidateAll();
        } else {
            activeCache.invalidate(code);
        }
    }

    private CachedRule activeRule(String code) {
        long epoch = repository.activeEpoch(code);
        CachedRule cached = activeCache.get(code, () -> loadActive(code, epoch));
        if (cached.epoch() != epoch) {
            cached = loadActive(code, epoch);
            activeCache.put(code, cached);
        }
        return cached;
    }

    @Override
    public Snapshot current(String code, int maxPayout) {
        CachedRule cached = activeRule(code);
        return new Snapshot(cached.version(), cached.values(), maxPayout);
    }

    private CachedRule loadActive(String code, long epoch) {
        return repository.active(code)
                .map(v -> checkedCached(code, epoch, v.version(), v.rules(), v.rulesHash()))
                .orElseGet(() -> {
                    if (repository.activeRevision(code) != 0) {
                        throw new IllegalStateException("规则版本缺失: " + code);
                    }
                    JsonNode defaults = RoundRules.defaults(code, rakePercent);
                    return new CachedRule(epoch, 0, defaults, GameRuleValidator.hash(defaults), defaults.toString());
                });
    }

    @Override
    public void bind(String code, long id, Snapshot snapshot) {
        CachedRule cached = activeRule(code);
        String hash;
        String json;
        if (cached.version() == snapshot.version() && cached.values() == snapshot.values()) {
            hash = cached.hash();
            json = cached.serializedJson();
        } else {
            hash = GameRuleValidator.hash(snapshot.values());
            json = snapshot.values().toString();
        }
        jdbc.update("""
                INSERT INTO game_round_rule(game_code, round_id, version_no, rules_hash, rules_json, max_payout, created_at)
                VALUES(?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """, code, id, snapshot.version(), hash, json, snapshot.maxPayout());
    }

    @Override
    public Snapshot forRound(String code, long id, int legacyMaxPayout) {
        return jdbc.query("""
                SELECT version_no, rules_json, rules_hash, max_payout FROM game_round_rule
                WHERE game_code = ? AND round_id = ?
                """, (rs, row) -> {
            try {
                int version = rs.getInt(1);
                String rawJson = rs.getString(2);
                String storedHash = rs.getString(3);
                int maxPayout = rs.getInt(4);
                CachedRule cached = activeRule(code);
                if (cached.version() == version && cached.hash().equals(storedHash)
                        && cached.serializedJson().equals(rawJson)) {
                    return new Snapshot(version, cached.values(), maxPayout);
                }
                return checked(code, version, mapper.readTree(rawJson), storedHash, maxPayout);
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("无法读取本局规则", ex);
            }
        }, code, id).stream().findFirst()
                // Hands already in flight before V27 used built-in parameters.
                .orElseGet(() -> new Snapshot(0, RoundRules.defaults(code, rakePercent), legacyMaxPayout));
    }

    private CachedRule checkedCached(String code, long epoch, int version, JsonNode rules, String hash) {
        JsonNode valid = GameRuleValidator.validate(code, mapper.convertValue(rules, new TypeReference<>() {}));
        String computed = GameRuleValidator.hash(valid);
        if (!computed.equals(hash)) {
            throw new IllegalStateException("规则哈希校验失败: " + code);
        }
        return new CachedRule(epoch, version, valid, computed, valid.toString());
    }

    private Snapshot checked(String code, int version, JsonNode rules, String hash, int maxPayout) {
        CachedRule cached = checkedCached(code, -1L, version, rules, hash);
        return new Snapshot(cached.version(), cached.values(), maxPayout);
    }
}
