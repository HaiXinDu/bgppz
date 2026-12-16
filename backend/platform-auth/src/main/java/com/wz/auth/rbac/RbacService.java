package com.wz.auth.rbac;

import com.wz.common.api.ErrorCode;
import com.wz.common.cache.TtlCache;
import com.wz.common.exception.BizException;
import com.wz.common.rbac.RbacRoles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class RbacService {

    private static final Pattern ROLE_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,31}$");

    private final RbacRepository repository;
    private final TtlCache<Long, UserAccess> accessCache = new TtlCache<>(15_000L, 4096);
    private final TtlCache<String, Set<String>> allPermissionsCache = new TtlCache<>(60_000L, 4);

    public record UserAccess(Set<String> roles, Set<String> permissions, boolean admin) {
    }

    public RbacService(RbacRepository repository) {
        this.repository = repository;
    }

    /**
     * 单次汇总读取用户的角色、权限与后台标记，带 15s 内存缓存与变更即时失效，
     * 消除鉴权过滤器中对 rbac_user_role 的 3 次重复查询。
     */
    public UserAccess accessOf(long userId) {
        return accessCache.get(userId, () -> loadAccess(userId));
    }

    private UserAccess loadAccess(long userId) {
        Set<String> rbacRoles = repository.rolesOf(userId);
        if (rbacRoles.isEmpty()) {
            String legacy = repository.legacyRole(userId);
            if (legacy == null || legacy.isBlank()) {
                return new UserAccess(Set.of(RbacRoles.PLAYER), Set.of(), false);
            }
            boolean admin = repository.findRole(legacy).map(RbacRepository.RoleRow::adminRole).orElse(false);
            Set<String> perms = RbacRoles.SUPER_ADMIN.equals(legacy)
                    ? allPermissionCodes()
                    : Collections.unmodifiableSet(repository.permissionsOfRole(legacy));
            return new UserAccess(Set.of(legacy), perms, admin);
        }
        boolean admin = rbacRoles.contains(RbacRoles.SUPER_ADMIN) || repository.isAdminUser(userId);
        Set<String> perms = rbacRoles.contains(RbacRoles.SUPER_ADMIN)
                ? allPermissionCodes()
                : Collections.unmodifiableSet(repository.permissionsOf(userId));
        return new UserAccess(Collections.unmodifiableSet(rbacRoles), perms, admin);
    }

    public Set<String> rolesOf(long userId) {
        return accessOf(userId).roles();
    }

    public Set<String> permissionsOf(long userId) {
        return accessOf(userId).permissions();
    }

    public boolean isAdminUser(long userId) {
        return accessOf(userId).admin();
    }

    public void evictUser(long userId) {
        accessCache.invalidate(userId);
    }

    public void evictAll() {
        accessCache.invalidateAll();
        allPermissionsCache.invalidateAll();
    }

    public long countUsersWithRole(String roleCode) {
        return repository.countUsersWithRole(roleCode);
    }

    public Map<Long, List<String>> rolesFor(Collection<Long> userIds) {
        return repository.rolesFor(userIds);
    }

    public List<RoleView> listRoles() {
        Set<String> all = allPermissionCodes();
        Map<String, Set<String>> permsByRole = repository.allRolePermissions();
        return repository.findRoles().stream()
                .map(role -> new RoleView(role.code(), role.name(), role.description(),
                        role.builtIn(), role.adminRole(),
                        RbacRoles.SUPER_ADMIN.equals(role.code())
                                ? all : permsByRole.getOrDefault(role.code(), Set.of())))
                .toList();
    }

    public List<RoleOption> listRoleOptions() {
        return repository.findRoles().stream()
                .map(role -> new RoleOption(role.code(), role.name(), role.builtIn()))
                .toList();
    }

    public List<PermissionView> listPermissions() {
        return repository.findPermissions().stream()
                .map(permission -> new PermissionView(permission.code(), permission.name(),
                        permission.groupCode(), permission.sensitive(), permission.description()))
                .toList();
    }

    @Transactional
    public RoleView createRole(String code, String name, String description,
                               Collection<String> permissions, String actor) {
        String roleCode = normalizeCode(code);
        if (repository.findRole(roleCode).isPresent()) {
            throw new BizException(ErrorCode.CONFLICT, "角色编码已存在: " + roleCode);
        }
        String roleName = requireName(name);
        String roleDesc = validateDescription(description);
        Set<String> granted = normalizePermissions(roleCode, permissions);
        if (granted.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "自定义角色至少需要一个权限");
        }
        repository.createRole(roleCode, roleName, roleDesc, true);
        repository.replaceRolePermissions(roleCode, granted);
        evictAll();
        repository.audit(actor, "ROLE_CREATE", roleCode + " " + String.join(",", granted));
        return findRoleView(roleCode);
    }

    @Transactional
    public RoleView updateRole(String code, String name, String description,
                               Collection<String> permissions, String actor) {
        String roleCode = normalizeCode(code);
        RbacRepository.RoleRow role = repository.findRole(roleCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "角色不存在: " + roleCode));
        String roleName = requireName(name);
        String roleDesc = validateDescription(description);
        Set<String> granted = normalizePermissions(roleCode, permissions);
        if (role.builtIn() && RbacRoles.SUPER_ADMIN.equals(roleCode)) {
            granted = allPermissionCodes();
        }
        repository.updateRole(roleCode, roleName, roleDesc);
        repository.replaceRolePermissions(roleCode, granted);
        evictAll();
        repository.audit(actor, "ROLE_UPDATE", roleCode + " " + String.join(",", granted));
        return findRoleView(roleCode);
    }

    @Transactional
    public void deleteRole(String code, String actor) {
        String roleCode = normalizeCode(code);
        RbacRepository.RoleRow role = repository.findRole(roleCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "角色不存在: " + roleCode));
        if (role.builtIn()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "内置角色不能删除");
        }
        if (repository.roleInUse(roleCode)) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "角色仍被用户使用，不能删除");
        }
        repository.deleteRole(roleCode);
        evictAll();
        repository.audit(actor, "ROLE_DELETE", roleCode);
    }

    @Transactional
    public void assignRoles(long userId, Collection<String> roles, String actor) {
        List<String> normalized = normalizeRoles(roles);
        Map<String, RbacRepository.RoleRow> existing = repository.findRoles().stream()
                .collect(Collectors.toMap(RbacRepository.RoleRow::code, Function.identity()));
        for (String role : normalized) {
            if (!existing.containsKey(role)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "角色不存在: " + role);
            }
        }

        Set<String> current = repository.rolesOf(userId);
        if (current.contains(RbacRoles.SUPER_ADMIN)
                && !normalized.contains(RbacRoles.SUPER_ADMIN)
                && repository.countUsersWithRole(RbacRoles.SUPER_ADMIN) <= 1) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "至少需要保留一名超级管理员");
        }

        repository.replaceUserRoles(userId, normalized);
        String primary = primaryRole(normalized, existing);
        repository.updatePrimaryRole(userId, primary);
        evictUser(userId);
        repository.auditUser(userId, actor, "USER_ROLES", String.join(",", normalized));
    }

    public RoleView findRoleView(String code) {
        RbacRepository.RoleRow role = repository.findRole(code)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "角色不存在: " + code));
        Set<String> permissions = RbacRoles.SUPER_ADMIN.equals(role.code())
                ? allPermissionCodes() : repository.permissionsOfRole(role.code());
        return new RoleView(role.code(), role.name(), role.description(),
                role.builtIn(), role.adminRole(), permissions);
    }

    private Set<String> normalizePermissions(String roleCode, Collection<String> permissions) {
        Set<String> requested = permissions == null ? new LinkedHashSet<>()
                : permissions.stream().filter(code -> code != null && !code.isBlank())
                .map(String::trim).collect(Collectors.toCollection(LinkedHashSet::new));
        if (RbacRoles.SUPER_ADMIN.equals(roleCode)) {
            return allPermissionCodes();
        }
        if (RbacRoles.PLAYER.equals(roleCode)) {
            if (!requested.isEmpty()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "PLAYER 角色不能拥有后台权限");
            }
            return Set.of();
        }

        Map<String, RbacRepository.PermissionRow> catalog = repository.findPermissions().stream()
                .collect(Collectors.toMap(RbacRepository.PermissionRow::code, Function.identity()));
        for (String permission : requested) {
            RbacRepository.PermissionRow row = catalog.get(permission);
            if (row == null) {
                throw new BizException(ErrorCode.BAD_REQUEST, "权限不存在: " + permission);
            }
            if (row.sensitive()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "敏感权限仅超级管理员可用: " + permission);
            }
        }
        return requested;
    }

    private List<String> normalizeRoles(Collection<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return List.of(RbacRoles.PLAYER);
        }
        List<String> normalized = roles.stream()
                .filter(role -> role != null && !role.isBlank())
                .map(role -> role.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        return normalized.isEmpty() ? List.of(RbacRoles.PLAYER) : normalized;
    }

    private String primaryRole(List<String> roles, Map<String, RbacRepository.RoleRow> existing) {
        if (roles.contains(RbacRoles.SUPER_ADMIN)) {
            return RbacRoles.SUPER_ADMIN;
        }
        boolean admin = roles.stream()
                .map(existing::get)
                .anyMatch(role -> role != null && role.adminRole());
        return admin ? RbacRoles.ADMIN : RbacRoles.PLAYER;
    }

    private Set<String> allPermissionCodes() {
        return allPermissionsCache.get("all", () -> {
            Set<String> codes = repository.findPermissions().stream()
                    .map(RbacRepository.PermissionRow::code)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            return Collections.unmodifiableSet(codes);
        });
    }

    private String normalizeCode(String code) {
        String value = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!ROLE_CODE.matcher(value).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "角色编码需为 2~32 位大写字母、数字或下划线");
        }
        return value;
    }

    private String requireName(String name) {
        String value = trim(name);
        if (value == null || value.isBlank() || value.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "角色名称不能为空且不超过 64 字符");
        }
        return value;
    }

    private String validateDescription(String description) {
        String value = trim(description);
        if (value != null && value.length() > 255) {
            throw new BizException(ErrorCode.BAD_REQUEST, "角色说明不能超过 255 字符");
        }
        return value;
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    public record RoleView(String code, String name, String description, boolean builtIn,
                           boolean adminRole, Set<String> permissions) {
    }

    public record RoleOption(String code, String name, boolean builtIn) {
    }

    public record PermissionView(String code, String name, String groupCode, boolean sensitive,
                                 String description) {
    }
}
