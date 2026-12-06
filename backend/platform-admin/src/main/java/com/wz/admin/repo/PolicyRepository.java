package com.wz.admin.repo;

import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.deal.policy.DealPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Repository
public class PolicyRepository {

    private static final String COLUMNS = "id, name, game_code, target_type, target_value, "
            + "target_winrate_min, target_winrate_max, max_swaps, cooldown_window, cooldown_max, "
            + "daily_quota, priority, status";

    private static final RowMapper<DealPolicy> MAPPER = PolicyRepository::map;

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;

    public PolicyRepository(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
    }

    public List<DealPolicy> findAll() {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM deal_policy ORDER BY priority ASC, id ASC", MAPPER);
    }

    public List<DealPolicy> findActive() {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM deal_policy WHERE status = 'ACTIVE' "
                + "ORDER BY priority ASC, id ASC", MAPPER);
    }

    public Optional<DealPolicy> find(long id) {
        List<DealPolicy> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM deal_policy WHERE id = ?", MAPPER, id);
        return rows.stream().findFirst();
    }

    public long create(DealPolicy draft, String actor) {
        long id = nextId();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(
                "INSERT INTO deal_policy (id, name, game_code, target_type, target_value, objective, "
                        + "target_winrate_min, target_winrate_max, max_swaps, cooldown_window, cooldown_max, "
                        + "daily_quota, priority, status, created_by, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'TARGET_WINRATE', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, draft.name(), draft.gameCode(), draft.targetType(), draft.targetValue(),
                draft.targetWinrateMin(), draft.targetWinrateMax(), draft.maxSwaps(),
                draft.cooldownWindow(), draft.cooldownMax(), draft.dailyQuota(), draft.priority(),
                draft.active() ? "ACTIVE" : "DRAFT", actor, now, now);
        return id;
    }

    public void update(long id, DealPolicy draft, String actor) {
        jdbcTemplate.update(
                "UPDATE deal_policy SET name = ?, game_code = ?, target_type = ?, target_value = ?, "
                        + "target_winrate_min = ?, target_winrate_max = ?, max_swaps = ?, cooldown_window = ?, "
                        + "cooldown_max = ?, daily_quota = ?, priority = ?, updated_at = ? WHERE id = ?",
                draft.name(), draft.gameCode(), draft.targetType(), draft.targetValue(),
                draft.targetWinrateMin(), draft.targetWinrateMax(), draft.maxSwaps(),
                draft.cooldownWindow(), draft.cooldownMax(), draft.dailyQuota(), draft.priority(),
                Timestamp.valueOf(LocalDateTime.now()), id);
    }

    public void setStatus(long id, String status, String actor) {
        jdbcTemplate.update("UPDATE deal_policy SET status = ?, updated_at = ? WHERE id = ?",
                status, Timestamp.valueOf(LocalDateTime.now()), id);
    }

    /**
     * 重叠检测：同游戏下目标人群有交集就禁止同时生效。
     * NEWBIE 都从第 0 局起算，任意两条必然重叠；USER 则按 id 集合求交集。
     */
    public Optional<DealPolicy> findConflict(DealPolicy candidate) {
        return findActive().stream()
                .filter(policy -> policy.id() != candidate.id())
                .filter(policy -> policy.gameCode().equals(candidate.gameCode()))
                .filter(policy -> targetsOverlap(policy, candidate))
                .findFirst();
    }

    private boolean targetsOverlap(DealPolicy left, DealPolicy right) {
        if ("NEWBIE".equals(left.targetType()) && "NEWBIE".equals(right.targetType())) {
            return true;
        }
        if ("USER".equals(left.targetType()) && "USER".equals(right.targetType())) {
            java.util.Set<String> leftIds = new java.util.HashSet<>(java.util.List.of(left.targetValue().split(",")));
            java.util.Set<String> rightIds = new java.util.HashSet<>(java.util.List.of(right.targetValue().split(",")));
            leftIds.retainAll(rightIds);
            return !leftIds.isEmpty();
        }
        return false;
    }

    public void audit(long policyId, long handId, long userId, String actor, String action, String detail) {
        jdbcTemplate.update(
                "INSERT INTO control_audit (id, action, policy_id, hand_id, user_id, actor, detail, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                idGenerator.nextId(), action, policyId, handId, userId, actor, detail,
                Timestamp.valueOf(LocalDateTime.now()));
    }

    /**
     * 只针对用户的操作（封禁、改角色、调分），不涉及策略与对局。
     * detail 列是 JSON 类型，必须写入合法 JSON。
     */
    public void auditUser(long userId, String actor, String action, String detail) {
        jdbcTemplate.update(
                "INSERT INTO control_audit (id, action, policy_id, hand_id, user_id, actor, detail, created_at) "
                        + "VALUES (?, ?, NULL, NULL, ?, ?, ?, ?)",
                idGenerator.nextId(), action, userId, actor, jsonNote(detail),
                Timestamp.valueOf(LocalDateTime.now()));
    }

    private static String jsonNote(String note) {
        String safe = note == null ? "" : note.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"note\":\"" + safe + "\"}";
    }

    public List<java.util.Map<String, Object>> recentAudits(int limit, int offset, String action) {
        String sql = "SELECT id, action, policy_id, hand_id, user_id, actor, detail, created_at "
                + "FROM control_audit ";
        if (action == null || action.isBlank()) {
            return jdbcTemplate.queryForList(sql + "ORDER BY created_at DESC LIMIT ? OFFSET ?",
                    Math.min(limit, 200), Math.max(offset, 0));
        }
        return jdbcTemplate.queryForList(sql + "WHERE action = ? ORDER BY created_at DESC LIMIT ? OFFSET ?",
                action, Math.min(limit, 200), Math.max(offset, 0));
    }

    public long countAudits(String action) {
        Long count = action == null || action.isBlank()
                ? jdbcTemplate.queryForObject("SELECT COUNT(*) FROM control_audit", Long.class)
                : jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM control_audit WHERE action = ?", Long.class, action);
        return count == null ? 0 : count;
    }

    public List<String> auditActions() {
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT action FROM control_audit ORDER BY action", String.class);
    }

    /**
     * 策略 id 用 9 位随机数，保证在 JS 安全整数范围内，后台直接用它拼 URL 不会精度丢失。
     */
    private long nextId() {
        long id;
        do {
            id = ThreadLocalRandom.current().nextLong(100_000_000L, 900_000_000L);
        } while (find(id).isPresent());
        return id;
    }

    private static DealPolicy map(ResultSet rs, int rowNum) throws SQLException {        return new DealPolicy(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("game_code"),
                rs.getString("target_type"),
                rs.getString("target_value"),
                rs.getDouble("target_winrate_min"),
                rs.getDouble("target_winrate_max"),
                rs.getInt("max_swaps"),
                rs.getInt("cooldown_window"),
                rs.getInt("cooldown_max"),
                rs.getInt("daily_quota"),
                rs.getInt("priority"),
                "ACTIVE".equals(rs.getString("status")));
    }
}
