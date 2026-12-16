package com.wz.admin.repo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.deal.policy.DealPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Repository
public class PolicyRepository {

    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    private static final String COLUMNS = "id, name, game_code, game_mode, target_type, target_value, "
            + "target_winrate_min, target_winrate_max, hit_rate, max_swaps, cooldown_window, cooldown_max, "
            + "daily_quota, priority, status";

    private static final RowMapper<DealPolicy> MAPPER = PolicyRepository::map;

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PolicyRepository(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
    }

    private final com.wz.common.cache.TtlCache<String, List<DealPolicy>> activeCache =
            new com.wz.common.cache.TtlCache<>(30_000L, 4);
    private final com.wz.common.cache.TtlCache<String, List<String>> auditActionsCache =
            new com.wz.common.cache.TtlCache<>(30_000L, 4);

    public List<DealPolicy> findAll() {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM deal_policy ORDER BY priority ASC, id ASC", MAPPER);
    }

    public List<DealPolicy> findActive() {
        return activeCache.get("active", () -> List.copyOf(
                jdbcTemplate.query("SELECT " + COLUMNS + " FROM deal_policy WHERE status = 'ACTIVE' "
                        + "ORDER BY priority ASC, id ASC", MAPPER)));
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
                "INSERT INTO deal_policy (id, name, game_code, game_mode, target_type, target_value, objective, "
                        + "target_winrate_min, target_winrate_max, hit_rate, max_swaps, cooldown_window, cooldown_max, "
                        + "daily_quota, priority, status, created_by, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'TARGET_WINRATE', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, draft.name(), draft.gameCode(), draft.gameMode(), draft.targetType(), draft.targetValue(),
                draft.targetWinrateMin(), draft.targetWinrateMax(), draft.hitRate(), draft.maxSwaps(),
                draft.cooldownWindow(), draft.cooldownMax(), draft.dailyQuota(), draft.priority(),
                draft.active() ? "ACTIVE" : "PAUSED", actor, now, now);
        activeCache.invalidateAll();
        return id;
    }

    public void update(long id, DealPolicy draft, String actor) {
        jdbcTemplate.update(
                "UPDATE deal_policy SET name = ?, game_code = ?, game_mode = ?, target_type = ?, target_value = ?, "
                        + "target_winrate_min = ?, target_winrate_max = ?, hit_rate = ?, max_swaps = ?, cooldown_window = ?, "
                        + "cooldown_max = ?, daily_quota = ?, priority = ?, status = ?, updated_at = ? WHERE id = ?",
                draft.name(), draft.gameCode(), draft.gameMode(), draft.targetType(), draft.targetValue(),
                draft.targetWinrateMin(), draft.targetWinrateMax(), draft.hitRate(), draft.maxSwaps(),
                draft.cooldownWindow(), draft.cooldownMax(), draft.dailyQuota(), draft.priority(),
                draft.active() ? "ACTIVE" : "PAUSED", Timestamp.valueOf(LocalDateTime.now()), id);
        activeCache.invalidateAll();
    }

    public void setStatus(long id, String status, String actor) {
        jdbcTemplate.update("UPDATE deal_policy SET status = ?, updated_at = ? WHERE id = ?",
                status, Timestamp.valueOf(LocalDateTime.now()), id);
        activeCache.invalidateAll();
    }

    /**
     * 重叠检测：同游戏且适用模式下目标人群有交集就禁止同时生效。
     * NEWBIE 都从第 0 局起算，任意两条必然重叠；USER 则按 id 集合求交集。
     */
    public Optional<DealPolicy> findConflict(DealPolicy candidate) {
        return findActive().stream()
                .filter(policy -> policy.id() != candidate.id())
                .filter(policy -> policy.gameCode().equals(candidate.gameCode()))
                .filter(policy -> modesOverlap(policy.gameMode(), candidate.gameMode()))
                .filter(policy -> targetsOverlap(policy, candidate))
                .findFirst();
    }

    private boolean modesOverlap(String leftMode, String rightMode) {
        String left = leftMode == null || leftMode.isBlank() ? DealPolicy.MODE_ALL : leftMode;
        String right = rightMode == null || rightMode.isBlank() ? DealPolicy.MODE_ALL : rightMode;
        return DealPolicy.MODE_ALL.equals(left)
                || DealPolicy.MODE_ALL.equals(right)
                || left.equals(right);
    }

    private boolean targetsOverlap(DealPolicy left, DealPolicy right) {
        if ("ALL".equals(left.targetType()) && "ALL".equals(right.targetType())) {
            return true;
        }
        if ("NEWBIE".equals(left.targetType()) && "NEWBIE".equals(right.targetType())) {
            return true;
        }
        if ("USER".equals(left.targetType()) && "USER".equals(right.targetType())) {
            java.util.Set<String> leftIds = java.util.Arrays.stream(
                            (left.targetValue() == null ? "" : left.targetValue()).split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(java.util.stream.Collectors.toSet());
            java.util.Set<String> rightIds = java.util.Arrays.stream(
                            (right.targetValue() == null ? "" : right.targetValue()).split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(java.util.stream.Collectors.toSet());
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

    private String jsonNote(String note) {
        try {
            return objectMapper.writeValueAsString(java.util.Map.of("note", note == null ? "" : note));
        } catch (Exception e) {
            return "{\"note\":\"\"}";
        }
    }

    public List<java.util.Map<String, Object>> recentAudits(int limit, int offset, String action) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(offset, 0);
        String sql = "SELECT CAST(id AS CHAR) AS id, action, policy_id, CAST(hand_id AS CHAR) AS hand_id, "
                + "user_id, actor, detail, created_at FROM control_audit ";
        if (action == null || action.isBlank()) {
            return jdbcTemplate.queryForList(sql + "ORDER BY created_at DESC LIMIT ? OFFSET ?",
                    safeLimit, safeOffset);
        }
        return jdbcTemplate.queryForList(sql + "WHERE action = ? ORDER BY created_at DESC LIMIT ? OFFSET ?",
                action, safeLimit, safeOffset);
    }

    public long countAudits(String action) {
        Long count = action == null || action.isBlank()
                ? jdbcTemplate.queryForObject("SELECT COUNT(*) FROM control_audit", Long.class)
                : jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM control_audit WHERE action = ?", Long.class, action);
        return count == null ? 0 : count;
    }

    public List<String> auditActions() {
        return auditActionsCache.get("actions", () -> List.copyOf(jdbcTemplate.queryForList(
                "SELECT DISTINCT action FROM control_audit ORDER BY action", String.class)));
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

    /**
     * 按北京时间统计各策略今日命中、近 7 天命中及目标座位实测胜率。
     */
    public List<PolicyHitStats> hitStats() {
        LocalDate bjToday = LocalDate.now(BEIJING);
        Timestamp todayStart = Timestamp.from(bjToday.atStartOfDay(BEIJING).toInstant());
        Timestamp sevenDayStart = Timestamp.from(bjToday.minusDays(6).atStartOfDay(BEIJING).toInstant());

        Map<Long, long[]> countsByPolicy = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT policy_id, "
                        + "SUM(CASE WHEN started_at >= ? THEN 1 ELSE 0 END) AS today_hits, "
                        + "COUNT(*) AS seven_day_hits "
                        + "FROM game_hand "
                        + "WHERE policy_id IS NOT NULL AND started_at >= ? "
                        + "GROUP BY policy_id",
                rs -> {
                    long policyId = rs.getLong("policy_id");
                    long[] counts = countsByPolicy.computeIfAbsent(policyId, k -> new long[4]);
                    counts[0] = rs.getLong("today_hits");
                    counts[1] = rs.getLong("seven_day_hits");
                },
                todayStart, sevenDayStart);

        jdbcTemplate.query(
                "SELECT h.policy_id, "
                        + "COUNT(*) AS settled_hits, "
                        + "SUM(CASE WHEN s.won = 1 THEN 1 ELSE 0 END) AS target_wins "
                        + "FROM game_hand h "
                        + "JOIN game_session s ON s.hand_id = h.id AND s.seat_no = h.policy_target_seat "
                        + "WHERE h.policy_id IS NOT NULL AND h.policy_target_seat IS NOT NULL "
                        + "AND h.started_at >= ? AND s.won IS NOT NULL "
                        + "GROUP BY h.policy_id",
                rs -> {
                    long policyId = rs.getLong("policy_id");
                    long[] counts = countsByPolicy.computeIfAbsent(policyId, k -> new long[4]);
                    counts[2] = rs.getLong("settled_hits");
                    counts[3] = rs.getLong("target_wins");
                },
                sevenDayStart);

        List<PolicyHitStats> results = new ArrayList<>(countsByPolicy.size());
        for (Map.Entry<Long, long[]> entry : countsByPolicy.entrySet()) {
            long[] counts = entry.getValue();
            long settledHits = counts[2];
            long targetWins = counts[3];
            Double actualWinrate = settledHits > 0 ? (double) targetWins / settledHits : null;
            results.add(new PolicyHitStats(
                    entry.getKey(), counts[0], counts[1], settledHits, targetWins, actualWinrate));
        }
        return results;
    }

    public record PolicyHitStats(long policyId, long todayHits, long sevenDayHits,
                                 long settledHits, long targetWins, Double actualWinrate) {
    }

    private static DealPolicy map(ResultSet rs, int rowNum) throws SQLException {
        return new DealPolicy(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("game_code"),
                rs.getString("game_mode"),
                rs.getString("target_type"),
                rs.getString("target_value"),
                rs.getDouble("target_winrate_min"),
                rs.getDouble("target_winrate_max"),
                rs.getDouble("hit_rate"),
                rs.getInt("max_swaps"),
                rs.getInt("cooldown_window"),
                rs.getInt("cooldown_max"),
                rs.getInt("daily_quota"),
                rs.getInt("priority"),
                "ACTIVE".equals(rs.getString("status")));
    }
}
