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
import com.wz.auth.repo.UserRepository;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.hand.GameMode;
import com.wz.room.config.RoomConfig;
import com.wz.score.game.GameCodes;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 运营后台接口：策略配置、命中预览、审计、复盘、监控、总开关。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final PolicyRepository policyRepository;
    private final HandAdminRepository handAdminRepository;
    private final UserRepository userRepository;
    private final DealPipeline dealPipeline;
    private final JdbcTemplate jdbcTemplate;
    private final RoomConfig.MutableKillSwitch killSwitch;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AdminController(PolicyRepository policyRepository, HandAdminRepository handAdminRepository,
                           UserRepository userRepository, DealPipeline dealPipeline, JdbcTemplate jdbcTemplate,
                           RoomConfig.MutableKillSwitch killSwitch) {
        this.policyRepository = policyRepository;
        this.handAdminRepository = handAdminRepository;
        this.userRepository = userRepository;
        this.dealPipeline = dealPipeline;
        this.jdbcTemplate = jdbcTemplate;
        this.killSwitch = killSwitch;
    }

    @GetMapping("/players")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<List<Map<String, Object>>> players(@RequestParam(required = false) String keyword,
                                                        @RequestParam(defaultValue = "60") int limit) {
        List<UserRepository.UserRow> rows = userRepository.search(keyword, null, null, limit, 0);
        List<Map<String, Object>> items = new ArrayList<>();
        for (UserRepository.UserRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(row.id()));
            item.put("username", row.username());
            item.put("nickname", row.nickname());
            item.put("status", row.status());
            item.put("coin", row.coin());
            items.add(item);
        }
        return ApiResult.ok(items);
    }

    @GetMapping("/policies")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<List<DealPolicy>> policies() {
        return ApiResult.ok(policyRepository.findAll());
    }

    @GetMapping("/policies/stats")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<List<PolicyRepository.PolicyHitStats>> policyStats() {
        return ApiResult.ok(policyRepository.hitStats());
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
        String actor = actorName(request);
        policyRepository.setStatus(id, status, actor);
        policyRepository.audit(id, 0, 0, actor, status, "{}");
        return ApiResult.ok();
    }

    /**
     * 命中预览：给定用户与模式算出当前会命中哪条策略，以及目标区间。
     */
    @GetMapping("/policies/preview")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<Map<String, Object>> preview(@RequestParam long userId,
                                                  @RequestParam(defaultValue = "0") int totalGames,
                                                  @RequestParam(defaultValue = "CLASSIC") String gameMode) {
        GameMode mode = GameMode.parse(gameMode);
        List<DealPolicy> active = policyRepository.findActive();
        DealPolicyResolver resolver = new DealPolicyResolver(active, killSwitch);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("killSwitchEnabled", killSwitch.enabled());
        body.put("userId", userId);
        body.put("totalGames", totalGames);
        body.put("gameMode", mode.name());

        resolver.resolve(userId, PolicyContext.of(totalGames), mode).ifPresentOrElse(policy -> {
            body.put("hit", true);
            body.put("policyId", policy.id());
            body.put("policyName", policy.name());
            body.put("policyGameMode", policy.gameMode());
            body.put("hitRate", policy.hitRate());
            body.put("targetWinrate", List.of(policy.targetWinrateMin(), policy.targetWinrateMax()));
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
                "SELECT table_id, round_no, game_mode, status, landlord_seat FROM game_hand WHERE id = ?", handId);
        if (hands.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "对局不存在");
        }
        long tableId = ((Number) hands.get(0).get("table_id")).longValue();
        int roundNo = ((Number) hands.get(0).get("round_no")).intValue();
        GameMode mode = GameMode.parseOrDefault((String) hands.get(0).get("game_mode"));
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

        DealResult result = dealPipeline.replay(tableId, roundNo, seed, swaps, mode);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("handId", handId);
        body.put("landlordSeat", landlordValue == null ? -1 : ((Number) landlordValue).intValue());
        body.put("tableId", tableId);
        body.put("roundNo", roundNo);
        body.put("gameMode", mode.name());
        body.put("status", handStatus);
        body.put("seed", seed);
        body.put("commit", result.serverSeedCommit());
        body.put("swaps", swaps);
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

    private final com.wz.common.cache.TtlCache<String, Map<String, Object>> statsCache =
            new com.wz.common.cache.TtlCache<>(15_000L, 4);

    @GetMapping("/stats")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<Map<String, Object>> stats() {
        Map<String, Object> cached = statsCache.get("stats", () -> {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("hands", count("SELECT COUNT(*) FROM game_hand"));
            body.put("sessions", count("SELECT COUNT(*) FROM game_session"));
            body.put("syntheticSessions", count("SELECT COUNT(*) FROM game_session WHERE is_synthetic = 1"));
            body.put("plays", count("SELECT COUNT(*) FROM play_record"));
            body.put("activePolicies", count("SELECT COUNT(*) FROM deal_policy WHERE status = 'ACTIVE'"));
            return java.util.Collections.unmodifiableMap(body);
        });
        Map<String, Object> body = new LinkedHashMap<>(cached);
        body.put("killSwitchEnabled", killSwitch.enabled());
        return ApiResult.ok(body);
    }

    @GetMapping("/kill-switch")
    @RequirePermission(RbacPermissions.POLICY_READ)
    public ApiResult<Map<String, Object>> killSwitchState() {
        return ApiResult.ok(Map.of("killSwitchEnabled", killSwitch.enabled()));
    }

    @PostMapping("/kill-switch")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<Map<String, Object>> killSwitch(@RequestParam boolean enabled,
                                                     HttpServletRequest request) {
        killSwitch.setEnabled(enabled);
        statsCache.invalidateAll();
        policyRepository.audit(0, 0, 0, actorName(request), "KILL_SWITCH",
                "{\"enabled\":" + enabled + "}");
        return ApiResult.ok(Map.of("killSwitchEnabled", enabled));
    }

    private String actorName(HttpServletRequest request) {
        Object nickname = request.getAttribute("nickname");
        Object userId = request.getAttribute("userId");
        String name = nickname == null || String.valueOf(nickname).isBlank()
                ? "admin" : String.valueOf(nickname);
        return userId instanceof Long id ? name + "#" + id : name;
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
        if (command.gameMode() != null && !command.gameMode().isBlank()
                && !DealPolicy.isSupportedGameMode(command.gameMode())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非法的适用模式: " + command.gameMode());
        }
        if (command.hitRate() != null
                && (!Double.isFinite(command.hitRate()) || command.hitRate() < 0.0 || command.hitRate() > 1.0)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "触发概率必须在 0~1 之间");
        }
        if (!List.of("USER", "NEWBIE", "USER_GROUP").contains(command.targetType())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非法的目标类型");
        }
        if (command.targetValue() == null || command.targetValue().isBlank()) {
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
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("name", policy.name());
            detail.put("gameMode", policy.gameMode());
            detail.put("targetType", policy.targetType());
            detail.put("targetValue", policy.targetValue());
            detail.put("winrate", List.of(policy.targetWinrateMin(), policy.targetWinrateMax()));
            detail.put("maxSwaps", policy.maxSwaps());
            detail.put("active", policy.active());
            return objectMapper.writeValueAsString(detail);
        } catch (Exception e) {
            return "{}";
        }
    }

    public record PolicyCommand(String name, String gameCode, String gameMode, String targetType, String targetValue,
                                double winrateMin, double winrateMax, Double hitRate, int maxSwaps,
                                int cooldownWindow, int cooldownMax, int dailyQuota, int priority,
                                String status) {

        DealPolicy toPolicy(long id) {
            String mode = gameMode == null || gameMode.isBlank()
                    ? DealPolicy.MODE_ALL
                    : gameMode.trim().toUpperCase(Locale.ROOT);
            double rate = hitRate == null ? 1.0 : hitRate;
            return new DealPolicy(id, name, gameCode == null ? GameCodes.DDZZ : gameCode, mode,
                    targetType == null ? "NEWBIE" : targetType,
                    targetValue == null ? "5" : targetValue,
                    winrateMin, winrateMax, rate,
                    maxSwaps, cooldownWindow, cooldownMax, dailyQuota, priority,
                    "ACTIVE".equals(status));
        }
    }
}
