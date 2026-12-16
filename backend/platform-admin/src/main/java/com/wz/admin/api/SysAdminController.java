package com.wz.admin.api;

import com.wz.admin.repo.HandAdminRepository;
import com.wz.admin.repo.PolicyRepository;
import com.wz.auth.crypto.PasswordHasher;
import com.wz.auth.rbac.RbacService;
import com.wz.auth.repo.UserRepository;
import com.wz.auth.reset.PasswordResetService;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RbacRoles;
import com.wz.common.rbac.RequirePermission;
import com.wz.room.cluster.TableLock;
import com.wz.room.model.Seat;
import com.wz.room.model.Table;
import com.wz.room.service.TableBroadcaster;
import com.wz.room.service.TableRegistry;
import com.wz.room.service.TableService;
import com.wz.room.snapshot.TableSnapshotStore;
import com.wz.score.CoinLedger;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 超级管理员接口：用户全生命周期管理、在线牌桌处置、系统状态。
 * 访问控制由 AuthFilter 按 /api/sys 前缀强制校验 SUPER_ADMIN。
 */
@RestController
@RequestMapping("/api/sys")
public class SysAdminController {

    private static final Set<String> STATUSES = Set.of("ACTIVE", "BANNED");
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,32}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern HAS_LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern HAS_DIGIT = Pattern.compile("\\d");

    private final UserRepository userRepository;
    private final HandAdminRepository handAdminRepository;
    private final PolicyRepository policyRepository;
    private final TableRegistry tableRegistry;
    private final TableSnapshotStore snapshotStore;
    private final TableLock tableLock;
    private final TableBroadcaster broadcaster;
    private final PasswordResetService passwordResetService;
    private final RbacService rbacService;
    private final CoinLedger coinLedger;

    public SysAdminController(UserRepository userRepository, HandAdminRepository handAdminRepository,
                              PolicyRepository policyRepository, TableRegistry tableRegistry,
                              TableSnapshotStore snapshotStore, TableLock tableLock,
                              TableBroadcaster broadcaster, PasswordResetService passwordResetService,
                              RbacService rbacService, CoinLedger coinLedger) {
        this.userRepository = userRepository;
        this.handAdminRepository = handAdminRepository;
        this.policyRepository = policyRepository;
        this.tableRegistry = tableRegistry;
        this.snapshotStore = snapshotStore;
        this.tableLock = tableLock;
        this.broadcaster = broadcaster;
        this.passwordResetService = passwordResetService;
        this.rbacService = rbacService;
        this.coinLedger = coinLedger;
    }

    @GetMapping("/users")
    @RequirePermission(RbacPermissions.USER_READ)
    public ApiResult<Map<String, Object>> users(@RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String role,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(defaultValue = "20") int limit,
                                                @RequestParam(defaultValue = "0") int offset) {
        List<UserRepository.UserRow> rows = userRepository.search(keyword, role, status, limit, offset);
        Map<Long, List<String>> roles = rbacService.rolesFor(rows.stream().map(UserRepository.UserRow::id).toList());
        List<Map<String, Object>> items = new ArrayList<>();
        for (UserRepository.UserRow row : rows) {
            items.add(view(row, roles.getOrDefault(row.id(), List.of())));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("total", userRepository.countSearch(keyword, role, status));
        body.put("superAdmins", rbacService.countUsersWithRole(RbacRoles.SUPER_ADMIN));
        return ApiResult.ok(body);
    }

    @GetMapping("/users/{id}")
    @RequirePermission(RbacPermissions.USER_READ)
    public ApiResult<Map<String, Object>> user(@PathVariable("id") long id) {
        UserRepository.UserRow row = require(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("user", view(row, rbacService.rolesOf(id)));
        body.put("permissions", rbacService.permissionsOf(id));
        body.put("sessions", handAdminRepository.countSessionsByUser(id));
        body.put("alerts", handAdminRepository.countAlertsByUser(id));
        body.put("recentHands", handAdminRepository.recentHandsByUser(id, 8));
        body.put("coinLedger", coinLedger.recent(id, 20));
        return ApiResult.ok(body);
    }

    @GetMapping("/roles")
    @RequirePermission(RbacPermissions.USER_READ)
    public ApiResult<List<RbacService.RoleOption>> roles() {
        return ApiResult.ok(rbacService.listRoleOptions());
    }

    @PostMapping("/users")
    @RequirePermission(RbacPermissions.USER_WRITE)
    @Transactional
    public ApiResult<Map<String, Object>> createUser(@RequestBody CreateUserCommand command,
                                                      HttpServletRequest request) {
        String username = command.username() == null ? "" : command.username().trim();
        String password = command.password();
        String email = command.email() == null || command.email().isBlank()
                ? null : command.email().trim().toLowerCase();
        String nickname = command.nickname() == null || command.nickname().isBlank()
                ? username : command.nickname().trim();
        validateNewUser(username, password, email, nickname);

        if (userRepository.findByUsername(username).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "用户名已被占用");
        }
        if (email != null && userRepository.findByEmail(email).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "邮箱已被注册");
        }

        long userId = userRepository.create(username, email, nickname,
                PasswordHasher.hash(password), RbacRoles.PLAYER);
        coinLedger.grantInitial(userId);
        policyRepository.auditUser(userId, actorName(request), "USER_CREATE",
                username + " / " + RbacRoles.PLAYER);

        UserRepository.UserRow created = require(userId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("user", view(created, List.of(RbacRoles.PLAYER)));
        return ApiResult.ok(body);
    }

    private void validateNewUser(String username, String password, String email, String nickname) {
        if (!USERNAME.matcher(username).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "用户名需为 3~32 位字母、数字或下划线");
        }
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码长度需为 8~64 位");
        }
        if (!HAS_LETTER.matcher(password).find() || !HAS_DIGIT.matcher(password).find()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码需同时包含字母和数字");
        }
        if (email != null && !EMAIL.matcher(email).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请输入有效的邮箱地址");
        }
        if (nickname.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "昵称不能超过 64 字符");
        }
    }

    @PostMapping("/users/{id}/status")
    @RequirePermission(RbacPermissions.USER_WRITE)
    @Transactional
    public ApiResult<Void> changeStatus(@PathVariable("id") long id,
                                        @RequestParam String status,
                                        @RequestParam(required = false) String reason,
                                        HttpServletRequest request) {
        if (!STATUSES.contains(status)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "状态只能是 ACTIVE 或 BANNED");
        }
        long actor = actorId(request);
        require(id);
        requireCanManageTarget(actor, id);
        if (id == actor && "BANNED".equals(status)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "不能封禁自己");
        }
        if ("BANNED".equals(status)
                && rbacService.rolesOf(id).contains(RbacRoles.SUPER_ADMIN)
                && rbacService.countUsersWithRole(RbacRoles.SUPER_ADMIN) <= 1) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "至少需要保留一名超级管理员");
        }
        userRepository.updateStatus(id, status, reason);
        policyRepository.auditUser(id, actorName(request), "USER_" + status,
                reason == null ? "" : reason);
        return ApiResult.ok();
    }

    @PostMapping("/users/{id}/role")
    @RequirePermission(RbacPermissions.USER_ROLE)
    public ApiResult<Void> changeRole(@PathVariable("id") long id,
                                      @RequestParam String role,
                                      HttpServletRequest request) {
        assignRoles(id, List.of(role), request);
        return ApiResult.ok();
    }

    @PutMapping("/users/{id}/roles")
    @RequirePermission(RbacPermissions.USER_ROLE)
    public ApiResult<Void> changeRoles(@PathVariable("id") long id,
                                       @RequestBody UserRolesCommand command,
                                       HttpServletRequest request) {
        assignRoles(id, command.roles(), request);
        return ApiResult.ok();
    }

    private void assignRoles(long id, List<String> roles, HttpServletRequest request) {
        if (id == actorId(request)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "不能修改自己的角色");
        }
        require(id);
        rbacService.assignRoles(id, roles, actorName(request));
    }

    @PostMapping("/users/{id}/coin")
    @RequirePermission(RbacPermissions.USER_WRITE)
    @Transactional
    public ApiResult<Map<String, Object>> adjustCoin(@PathVariable("id") long id,
                                                     @RequestParam int delta,
                                                     @RequestParam(required = false) String remark,
                                                     HttpServletRequest request) {
        UserRepository.UserRow row = require(id);
        requireCanManageTarget(actorId(request), id);
        int balance = coinLedger.adjust(id, delta, actorName(request), remark);
        policyRepository.auditUser(id, actorName(request), "USER_COIN",
                row.coin() + " -> " + balance
                        + (remark == null || remark.isBlank() ? "" : " (" + remark + ")"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("coin", balance);
        return ApiResult.ok(body);
    }

    @PostMapping("/users/{id}/reset-password")
    @RequirePermission(RbacPermissions.USER_RESET)
    public ApiResult<Map<String, Object>> resetPassword(@PathVariable("id") long id,
                                                        HttpServletRequest request) {
        UserRepository.UserRow row = require(id);
        requireCanManageTarget(actorId(request), id);
        if (row.email() == null || row.email().isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该账号未绑定邮箱，无法发送密码重置邮件");
        }
        passwordResetService.issue(row.username(), row.email());
        policyRepository.auditUser(id, actorName(request), "USER_RESET_PASSWORD", "email");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("emailSent", true);
        body.put("maskedEmail", maskEmail(row.email()));
        return ApiResult.ok(body);
    }

    @GetMapping("/tables")
    @RequirePermission(RbacPermissions.TABLE_READ)
    public ApiResult<List<Map<String, Object>>> tables() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Table table : tableRegistry.all()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(table.id()));
            row.put("roomCode", table.roomCode());
            row.put("status", table.status().name());
            row.put("roundNo", table.roundNo());
            row.put("baseScore", table.baseScore());
            row.put("gameMode", table.gameMode().name());
            List<Map<String, Object>> seats = new ArrayList<>();
            for (Seat seat : table.seats()) {
                Map<String, Object> seatView = new LinkedHashMap<>();
                seatView.put("seat", seat.no());
                seatView.put("occupied", seat.occupied());
                seatView.put("userId", seat.userId());
                seatView.put("nickname", seat.nickname());
                seatView.put("online", seat.online());
                seatView.put("ready", seat.ready());
                seatView.put("score", seat.score());
                seats.add(seatView);
            }
            row.put("seats", seats);
            items.add(row);
        }
        return ApiResult.ok(items);
    }

    @PostMapping("/tables/{id}/dissolve")
    @RequirePermission(RbacPermissions.TABLE_DISSOLVE)
    public ApiResult<Void> dissolve(@PathVariable("id") long tableId, HttpServletRequest request) {
        tableLock.withLock(tableId, () -> {
            boolean existedLocal = tableRegistry.remove(tableId).isPresent();
            boolean existedSnapshot = snapshotStore.find(tableId).isPresent();
            if (!existedLocal && !existedSnapshot) {
                throw new BizException(ErrorCode.NOT_FOUND, "牌桌不在线");
            }
            snapshotStore.delete(tableId);
            return null;
        });
        broadcaster.broadcast(tableId, new TableService.TableEvent("DISSOLVED",
                Map.of("message", "牌桌已被管理员解散")));
        policyRepository.auditUser(0L, actorName(request), "TABLE_DISSOLVE", String.valueOf(tableId));
        return ApiResult.ok();
    }

    @GetMapping("/system")
    @RequirePermission(RbacPermissions.SYSTEM_INFO)
    public ApiResult<Map<String, Object>> system() {
        Runtime runtime = Runtime.getRuntime();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uptimeSeconds", ProcessHandle.current().info().startInstant()
                .map(start -> (System.currentTimeMillis() - start.toEpochMilli()) / 1000)
                .orElse(0L));
        body.put("heapUsedMb", (runtime.totalMemory() - runtime.freeMemory()) / 1024 / 1024);
        body.put("heapMaxMb", runtime.maxMemory() / 1024 / 1024);
        body.put("threads", Thread.activeCount());
        body.put("tablesOnline", tableRegistry.all().size());
        body.put("superAdmins", rbacService.countUsersWithRole(RbacRoles.SUPER_ADMIN));
        body.put("javaVersion", System.getProperty("java.version"));
        return ApiResult.ok(body);
    }

    private void requireCanManageTarget(long actorId, long targetId) {
        if (actorId == targetId) {
            return;
        }
        if (rbacService.isAdminUser(targetId)
                && !rbacService.rolesOf(actorId).contains(RbacRoles.SUPER_ADMIN)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权操作后台管理员账号");
        }
    }

    private UserRepository.UserRow require(long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
    }

    private long actorId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        return value instanceof Long id ? id : 0L;
    }

    private String actorName(HttpServletRequest request) {
        Object value = request.getAttribute("nickname");
        Object idValue = request.getAttribute("userId");
        String name = value == null ? "unknown" : String.valueOf(value);
        String actor = idValue instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }

    private Map<String, Object> view(UserRepository.UserRow row, Collection<String> roles) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", String.valueOf(row.id()));
        item.put("username", row.username());
        item.put("nickname", row.nickname());
        item.put("email", row.email());
        item.put("role", row.role());
        item.put("roles", roles);
        item.put("status", row.status());
        item.put("bot", row.bot());
        item.put("coin", row.coin());
        item.put("createdAt", row.createdAt());
        item.put("lastLoginAt", row.lastLoginAt());
        return item;
    }

    public record UserRolesCommand(List<String> roles) {
    }

    public record CreateUserCommand(String username, String nickname, String email, String password) {
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
