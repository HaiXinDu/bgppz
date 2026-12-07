package com.wz.admin.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.deal.DealPipeline;
import com.wz.deal.DealResult;
import com.wz.deal.Swap;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.DealPolicyResolver;
import com.wz.deal.policy.PolicyContext;
import com.wz.admin.repo.HandAdminRepository;
import com.wz.admin.repo.PolicyRepository;
import com.wz.ddzz.card.Card;
import com.wz.room.config.RoomConfig;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 运营后台接口：策略配置、命中预览、审计、复盘、监控、总开关。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final PolicyRepository policyRepository;
    private final HandAdminRepository handAdminRepository;
    private final DealPipeline dealPipeline;
    private final JdbcTemplate jdbcTemplate;
    private final RoomConfig.MutableKillSwitch killSwitch;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AdminController(PolicyRepository policyRepository, HandAdminRepository handAdminRepository,
                           DealPipeline dealPipeline, JdbcTemplate jdbcTemplate,
                           RoomConfig.MutableKillSwitch killSwitch) {
        this.policyRepository = policyRepository;
        this.handAdminRepository = handAdminRepository;
        this.dealPipeline = dealPipeline;
        this.jdbcTemplate = jdbcTemplate;
        this.killSwitch = killSwitch;
    }

    @GetMapping("/policies")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<List<DealPolicy>> policies() {
        return ApiResult.ok(policyRepository.findAll());
    }

    @GetMapping("/players")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<List<Map<String, Object>>> players(@RequestParam(required = false) String keyword,
                                                        @RequestParam(defaultValue = "50") int limit) {
        int clampedLimit = Math.max(1, Math.min(limit, 100));
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT id, username, nickname, status, score FROM app_user WHERE 1 = 1");
        if (keyword != null && !keyword.isBlank()) {
            String escaped = keyword.trim()
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_");
            String like = "%" + escaped + "%";
            sql.append(" AND (username LIKE ? ESCAPE '\\\\' OR nickname LIKE ? ESCAPE '\\\\' "
                    + "OR CAST(id AS CHAR) LIKE ? ESCAPE '\\\\')");
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        args.add(clampedLimit);
        List<Map<String, Object>> items = jdbcTemplate.query(sql.toString(), (rs, rowNum) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(rs.getLong("id")));
            item.put("username", rs.getString("username"));
            item.put("nickname", rs.getString("nickname"));
            item.put("status", rs.getString("status"));
            item.put("score", rs.getInt("score"));
            return item;
        }, args.toArray());
        return ApiResult.ok(items);
    }

    @PostMapping("/policies")
    @RequirePermission(RbacPermissions.POLICY_WRITE)
    public ApiResult<Map<String, Object>> createPolicy(@RequestBody PolicyCommand command,
                                                       HttpServletRequest request) {
        validatePolicyCommand(command);
        DealPolicy draft = command.toPolicy(0L);
        if (draft.active()) {
            policyRepository.findConflict(draft).ifPresent(conflict -> {
                throw new BizException(ErrorCode.POLICY_CONFLICT,
                        "与策略 " + conflict.id() + "（" + conflict.name() + "）目标重叠");
            });
        }
        String actor = actorName(request);
        long id = policyRepository.create(draft, actor);
        policyRepository.audit(id, 0, 0, actor, "CREATE", describe(draft));
        return ApiResult.ok(Map.of("id", String.valueOf(id)));
    }

    @PutMapping("/policies/{id}")
    @RequirePermission(RbacPermissions.POLICY_WRITE)
    public ApiResult<Void> updatePolicy(@PathVariable("id") long id, @RequestBody PolicyCommand command,
                                        HttpServletRequest request) {
        DealPolicy existing = policyRepository.find(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "策略不存在"));
        validatePolicyCommand(command);
        DealPolicy draft = command.toPolicy(id);
        if (draft.active()) {
            policyRepository.findConflict(draft).ifPresent(conflict -> {
                throw new BizException(ErrorCode.POLICY_CONFLICT,
                        "与策略 " + conflict.id() + "（" + conflict.name() + "）目标重叠");
            });
        }
        String actor = actorName(request);
        policyRepository.update(id, draft, actor);
        policyRepository.audit(id, 0, 0, actor, "UPDATE", describe(draft));
        return ApiResult.ok();
    }

    @PostMapping("/policies/{id}/status")
    @RequirePermission(RbacPermissions.POLICY_WRITE)
    public ApiResult<Void> changeStatus(@PathVariable("id") long id, @RequestParam String status,
                                        HttpServletRequest request) {
        if (!List.of("ACTIVE", "PAUSED", "DRAFT", "ARCHIVED").contains(status)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非法的状态: " + status);
        }
        DealPolicy existing = policyRepository.find(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "策略不存在"));
        if ("ACTIVE".equals(status)) {
            DealPolicy activating = new DealPolicy(existing.id(), existing.name(), existing.gameCode(),
                    existing.targetType(), existing.targetValue(),
                    existing.targetWinrateMin(), existing.targetWinrateMax(), existing.hitRate(),
                    existing.maxSwaps(), existing.cooldownWindow(), existing.cooldownMax(),
                    existing.dailyQuota(), existing.priority(), true);
            policyRepository.findConflict(activating).ifPresent(conflict -> {
                throw new BizException(ErrorCode.POLICY_CONFLICT,
                        "与策略 " + conflict.id() + "（" + conflict.name() + "）目标重叠");
            });
        }
        String actor = actorName(request);
        policyRepository.setStatus(id, status, actor);
        policyRepository.audit(id, 0, 0, actor, status, "{}");
        return ApiResult.ok();
    }

    /**
     * 命中预览：给定用户算出当前会命中哪条策略，以及目标区间。
     */
    @GetMapping("/policies/preview")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<Map<String, Object>> preview(@RequestParam long userId,
                                                  @RequestParam(defaultValue = "0") int totalGames) {
        List<DealPolicy> active = policyRepository.findActive();
        DealPolicyResolver resolver = new DealPolicyResolver(active, killSwitch);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("killSwitchEnabled", killSwitch.enabled());
        body.put("userId", userId);
        body.put("totalGames", totalGames);

        resolver.preview(userId, PolicyContext.of(totalGames)).ifPresentOrElse(policy -> {
            body.put("hit", true);
            body.put("policyId", policy.id());
            body.put("policyName", policy.name());
            body.put("targetWinrate", List.of(policy.targetWinrateMin(), policy.targetWinrateMax()));
            body.put("hitRate", policy.hitRate());
            body.put("maxSwaps", policy.maxSwaps());
        }, () -> body.put("hit", false));
        return ApiResult.ok(body);
    }

    @GetMapping("/audits")
    @RequirePermission(RbacPermissions.AUDIT_READ)
    public ApiResult<Map<String, Object>> audits(@RequestParam(defaultValue = "20") int limit,
                                                 @RequestParam(defaultValue = "0") int offset,
                                                 @RequestParam(required = false) String action) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", policyRepository.recentAudits(limit, offset, action));
        body.put("total", policyRepository.countAudits(action));
        body.put("actions", policyRepository.auditActions());
        return ApiResult.ok(body);
    }

    /**
     * 最近对局列表：复盘页直接点选，不用再手输 ID。
     */
    @GetMapping("/hands")
    @RequirePermission(RbacPermissions.HAND_READ)
    public ApiResult<Map<String, Object>> hands(@RequestParam(defaultValue = "20") int limit,
                                                @RequestParam(defaultValue = "0") int offset) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", handAdminRepository.recentHands(limit, offset));
        body.put("total", handAdminRepository.countHands());
        return ApiResult.ok(body);
    }

    /**
     * 近 N 天的对局 / 干预 / 出牌趋势。
     */
    @GetMapping("/trend")
    @RequirePermission(RbacPermissions.HAND_READ)
    public ApiResult<List<Map<String, Object>>> trend(@RequestParam(defaultValue = "7") int days) {
        return ApiResult.ok(handAdminRepository.trend(days));
    }

    /**
     * 复盘：用库里的种子与置换日志重建整桌牌，验证发牌是否被改动。
     */
    @GetMapping("/hands/{handId}/replay")
    @RequirePermission(RbacPermissions.HAND_REPLAY)
    public ApiResult<Map<String, Object>> replay(@PathVariable("handId") String handIdText) {
        long handId;
        try {
            handId = Long.parseLong(handIdText);
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "对局 ID 必须是数字");
        }
        List<Map<String, Object>> hands = jdbcTemplate.queryForList(
                "SELECT table_id, round_no, status, landlord_seat FROM game_hand WHERE id = ?", handId);
        if (hands.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "对局不存在");
        }
        long tableId = ((Number) hands.get(0).get("table_id")).longValue();
        int roundNo = ((Number) hands.get(0).get("round_no")).intValue();
        String handStatus = String.valueOf(hands.get(0).get("status"));
        Object landlordValue = hands.get(0).get("landlord_seat");

        List<Map<String, Object>> sessions = jdbcTemplate.queryForList(
                "SELECT deal_seed, deal_swap_log, deal_policy_id FROM game_session WHERE hand_id = ? LIMIT 1",
                handId);
        if (sessions.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "该对局没有发牌记录");
        }
        String seed = (String) sessions.get(0).get("deal_seed");
        String swapJson = (String) sessions.get(0).get("deal_swap_log");

        List<Swap> swaps;
        try {
            swaps = swapJson == null || swapJson.isBlank()
                    ? List.of()
                    : objectMapper.readValue(swapJson, new TypeReference<List<Swap>>() {
                    });
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL, "置换日志解析失败");
        }

        DealResult result = dealPipeline.replay(tableId, roundNo, seed, swaps);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("handId", String.valueOf(handId));
        body.put("landlordSeat", landlordValue == null ? -1 : ((Number) landlordValue).intValue());
        body.put("tableId", tableId);
        body.put("roundNo", roundNo);
        body.put("status", handStatus);
        body.put("seed", seed);
        body.put("commit", result.serverSeedCommit());
        body.put("swaps", swaps.stream().map(AdminController::swapView).toList());
        body.put("hands", result.hands().stream()
                .map(hand -> hand.stream().map(Card::code).toList())
                .toList());
        body.put("bottom", result.bottom().stream().map(Card::code).toList());
        body.put("players", seatPlayers(handId));
        body.put("actions", actionTimeline(handId));
        return ApiResult.ok(body);
    }

    private List<Map<String, Object>> seatPlayers(long handId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT s.seat_no, s.user_id, u.username, u.nickname FROM game_session s "
                        + "LEFT JOIN app_user u ON u.id = s.user_id "
                        + "WHERE s.hand_id = ? ORDER BY s.seat_no", handId);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("seatNo", ((Number) row.get("seat_no")).intValue());
            item.put("userId", row.get("user_id"));
            item.put("username", row.get("username"));
            item.put("nickname", row.get("nickname"));
            items.add(item);
        }
        return items;
    }

    private List<Map<String, Object>> actionTimeline(long handId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT seq, seat_no, play_type, cards, is_pass, bid_score, action_source, created_at "
                        + "FROM play_record WHERE hand_id = ? ORDER BY seq", handId);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            String cards = String.valueOf(row.get("cards"));
            item.put("seq", ((Number) row.get("seq")).intValue());
            item.put("seatNo", ((Number) row.get("seat_no")).intValue());
            item.put("playType", row.get("play_type"));
            item.put("cards", cards.isBlank()
                    ? List.of() : List.of(cards.split(",")));
            item.put("isPass", Boolean.TRUE.equals(row.get("is_pass"))
                    || Integer.valueOf(1).equals(row.get("is_pass")));
            item.put("bidScore", row.get("bid_score"));
            item.put("source", row.get("action_source"));
            item.put("createdAt", row.get("created_at") == null
                    ? null : row.get("created_at").toString());
            items.add(item);
        }
        return items;
    }

    @GetMapping("/stats")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<Map<String, Object>> stats() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("hands", count("SELECT COUNT(*) FROM game_hand"));
        body.put("sessions", count("SELECT COUNT(*) FROM game_session"));
        body.put("syntheticSessions", count("SELECT COUNT(*) FROM game_session WHERE is_synthetic = 1"));
        body.put("plays", count("SELECT COUNT(*) FROM play_record"));
        body.put("activePolicies", count("SELECT COUNT(*) FROM deal_policy WHERE status = 'ACTIVE'"));
        body.put("killSwitchEnabled", killSwitch.enabled());
        return ApiResult.ok(body);
    }

    @PostMapping("/kill-switch")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<Map<String, Object>> killSwitch(@RequestParam boolean enabled,
                                                     HttpServletRequest request) {
        killSwitch.setEnabled(enabled);
        policyRepository.audit(0, 0, 0, actorName(request), "KILL_SWITCH",
                "{\"enabled\":" + enabled + "}");
        return ApiResult.ok(Map.of("killSwitchEnabled", enabled));
    }

    private String actorName(HttpServletRequest request) {
        Object nickname = request.getAttribute("nickname");
        Object userId = request.getAttribute("userId");
        String name = nickname == null || String.valueOf(nickname).isBlank()
                ? "admin" : String.valueOf(nickname);
        String actor = userId instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private void validatePolicyCommand(PolicyCommand command) {
        if (command == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "策略参数不能为空");
        }
        if (command.name() == null || command.name().isBlank() || command.name().length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "策略名称需为 1~64 个字符");
        }
        if (command.gameCode() == null || command.gameCode().isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "游戏编码不能为空");
        }
        if (!List.of("USER", "NEWBIE", "ALL").contains(command.targetType())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非法的目标类型");
        }
        if (!"ALL".equals(command.targetType())
                && (command.targetValue() == null || command.targetValue().isBlank())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "目标值不能为空");
        }
        if ("NEWBIE".equals(command.targetType())) {
            try {
                if (Integer.parseInt(command.targetValue().trim()) <= 0) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "新手局数必须大于 0");
                }
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "新手目标值必须是正整数");
            }
        }
        if ("USER".equals(command.targetType())) {
            try {
                for (String id : command.targetValue().split(",")) {
                    if (Long.parseLong(id.trim()) <= 0) {
                        throw new BizException(ErrorCode.BAD_REQUEST, "目标用户 ID 必须是正整数");
                    }
                }
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "用户目标值必须为逗号分隔的正整数 ID");
            }
        }
        if (!Double.isFinite(command.winrateMin()) || !Double.isFinite(command.winrateMax())
                || command.winrateMin() < 0 || command.winrateMax() > 1
                || command.winrateMin() >= command.winrateMax()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "目标胜率必须在 0~1 之间且下限小于上限");
        }
        double rate = command.hitRate() == null ? 1.0 : command.hitRate();
        if (!Double.isFinite(rate) || rate <= 0 || rate > 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "触发概率必须在 (0, 1] 之间");
        }
        if (command.maxSwaps() < 0 || command.maxSwaps() > 17) {
            throw new BizException(ErrorCode.BAD_REQUEST, "换牌次数需在 0~17 之间");
        }
        if (command.cooldownWindow() < 1 || command.cooldownWindow() > 1_000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "冷却窗口需在 1~1000 局之间");
        }
        if (command.cooldownMax() < 0 || command.cooldownMax() > command.cooldownWindow()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "冷却命中次数不能超过窗口大小");
        }
        if (command.dailyQuota() < 0 || command.dailyQuota() > 1_000_000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "每日配额需在 0~1000000 之间");
        }
        if (command.priority() < 0 || command.priority() > 100_000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "优先级需在 0~100000 之间");
        }
    }

    private String describe(DealPolicy policy) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "name", policy.name(),
                    "targetType", policy.targetType(),
                    "targetValue", policy.targetValue(),
                    "winrate", List.of(policy.targetWinrateMin(), policy.targetWinrateMax()),
                    "hitRate", policy.hitRate(),
                    "maxSwaps", policy.maxSwaps(),
                    "active", policy.active()));
        } catch (Exception e) {
            return "{}";
        }
    }

    private static Map<String, Object> swapView(Swap swap) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("targetSeat", swap.targetSeat());
        view.put("targetOut", swap.targetOut().code());
        view.put("donorSeat", swap.donorSeat());
        view.put("donorIn", swap.donorIn().code());
        return view;
    }

    public record PolicyCommand(String name, String gameCode, String targetType, String targetValue,
                                double winrateMin, double winrateMax, Double hitRate, int maxSwaps,
                                int cooldownWindow, int cooldownMax, int dailyQuota, int priority,
                                String status) {

        DealPolicy toPolicy(long id) {
            String type = targetType == null ? "NEWBIE" : targetType;
            String value;
            if ("ALL".equals(type)) {
                value = "*";
            } else if ("USER".equals(type) && targetValue != null) {
                value = Arrays.stream(targetValue.split(","))
                        .map(String::trim)
                        .filter(item -> !item.isEmpty())
                        .distinct()
                        .collect(Collectors.joining(","));
            } else {
                value = targetValue == null ? "5" : targetValue.trim();
            }
            double rate = hitRate == null ? 1.0 : hitRate;
            return new DealPolicy(id, name, gameCode == null ? "ddzz" : gameCode,
                    type, value,
                    winrateMin, winrateMax, rate,
                    maxSwaps, cooldownWindow, cooldownMax, dailyQuota, priority,
                    "ACTIVE".equals(status));
        }
    }
}
