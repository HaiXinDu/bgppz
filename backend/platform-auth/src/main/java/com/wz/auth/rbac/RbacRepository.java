package com.wz.auth.rbac;

import com.wz.common.id.SnowflakeIdGenerator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Repository
public class RbacRepository {

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;

    public RbacRepository(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
    }

    public List<RoleRow> findRoles() {
        return jdbcTemplate.query(
                "SELECT code, name, description, built_in, admin_role FROM rbac_role "
                        + "ORDER BY built_in DESC, code ASC",
                RbacRepository::mapRole);
    }

    public Optional<RoleRow> findRole(String code) {
        return jdbcTemplate.query(
                        "SELECT code, name, description, built_in, admin_role FROM rbac_role WHERE code = ?",
                        RbacRepository::mapRole, code)
                .stream().findFirst();
    }

    public List<PermissionRow> findPermissions() {
        return jdbcTemplate.query(
                "SELECT code, name, group_code, sensitive_flag, description FROM rbac_permission "
                        + "ORDER BY group_code ASC, code ASC",
                RbacRepository::mapPermission);
    }

    public Set<String> rolesOf(long userId) {
        return new LinkedHashSet<>(jdbcTemplate.queryForList(
                "SELECT role_code FROM rbac_user_role WHERE user_id = ? ORDER BY role_code",
                String.class, userId));
    }

    public Set<String> permissionsOf(long userId) {
        return new LinkedHashSet<>(jdbcTemplate.queryForList(
                "SELECT DISTINCT rp.permission_code FROM rbac_user_role ur "
                        + "JOIN rbac_role_permission rp ON rp.role_code = ur.role_code "
                        + "WHERE ur.user_id = ?",
                String.class, userId));
    }

    public Set<String> permissionsOfRole(String roleCode) {
        return new LinkedHashSet<>(jdbcTemplate.queryForList(
                "SELECT permission_code FROM rbac_role_permission WHERE role_code = ?",
                String.class, roleCode));
    }

    public Map<String, Set<String>> allRolePermissions() {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT role_code, permission_code FROM rbac_role_permission ORDER BY role_code, permission_code",
                rs -> {
                    result.computeIfAbsent(rs.getString(1), ignored -> new LinkedHashSet<>())
                            .add(rs.getString(2));
                });
        return result;
    }

    public boolean isAdminUser(long userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rbac_user_role ur "
                        + "JOIN rbac_role r ON r.code = ur.role_code "
                        + "WHERE ur.user_id = ? AND r.admin_role = 1",
                Long.class, userId);
        return count != null && count > 0;
    }

    public long countUsersWithRole(String roleCode) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT ur.user_id) FROM rbac_user_role ur "
                        + "JOIN app_user u ON u.id = ur.user_id "
                        + "WHERE ur.role_code = ? AND u.status = 'ACTIVE'",
                Long.class, roleCode);
        return count == null ? 0 : count;
    }

    public boolean roleInUse(String roleCode) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rbac_user_role WHERE role_code = ?", Long.class, roleCode);
        return count != null && count > 0;
    }

    public Map<Long, List<String>> rolesFor(Collection<Long> userIds) {
        Map<Long, List<String>> result = new LinkedHashMap<>();
        if (userIds == null || userIds.isEmpty()) {
            return result;
        }
        String placeholders = userIds.stream().map(id -> "?").collect(Collectors.joining(","));
        jdbcTemplate.query(
                "SELECT user_id, role_code FROM rbac_user_role WHERE user_id IN (" + placeholders + ") "
                        + "ORDER BY role_code",
                rs -> {
                    long userId = rs.getLong("user_id");
                    result.computeIfAbsent(userId, ignored -> new ArrayList<>())
                            .add(rs.getString("role_code"));
                },
                userIds.toArray());
        return result;
    }

    public String legacyRole(long userId) {
        List<String> roles = jdbcTemplate.queryForList(
                "SELECT role FROM app_user WHERE id = ?", String.class, userId);
        return roles.isEmpty() ? null : roles.get(0);
    }

    public void replaceUserRoles(long userId, Collection<String> roles) {
        jdbcTemplate.update("DELETE FROM rbac_user_role WHERE user_id = ?", userId);
        if (roles == null || roles.isEmpty()) {
            return;
        }
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        List<Object[]> rows = roles.stream()
                .map(role -> new Object[]{userId, role, now})
                .toList();
        jdbcTemplate.batchUpdate(
                "INSERT INTO rbac_user_role (user_id, role_code, created_at) VALUES (?, ?, ?)", rows);
    }

    public void updatePrimaryRole(long userId, String role) {
        jdbcTemplate.update("UPDATE app_user SET role = ?, updated_at = ? WHERE id = ?",
                role, Timestamp.valueOf(LocalDateTime.now()), userId);
    }

    public void createRole(String code, String name, String description, boolean adminRole) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(
                "INSERT INTO rbac_role (code, name, description, built_in, admin_role, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 0, ?, ?, ?)",
                code, name, description, adminRole ? 1 : 0, now, now);
    }

    public void updateRole(String code, String name, String description) {
        jdbcTemplate.update(
                "UPDATE rbac_role SET name = ?, description = ?, updated_at = ? WHERE code = ?",
                name, description, Timestamp.valueOf(LocalDateTime.now()), code);
    }

    public void deleteRole(String code) {
        jdbcTemplate.update("DELETE FROM rbac_role_permission WHERE role_code = ?", code);
        jdbcTemplate.update("DELETE FROM rbac_role WHERE code = ?", code);
    }

    public void replaceRolePermissions(String roleCode, Collection<String> permissions) {
        jdbcTemplate.update("DELETE FROM rbac_role_permission WHERE role_code = ?", roleCode);
        if (permissions == null || permissions.isEmpty()) {
            return;
        }
        List<Object[]> rows = permissions.stream()
                .map(permission -> new Object[]{roleCode, permission})
                .toList();
        jdbcTemplate.batchUpdate(
                "INSERT INTO rbac_role_permission (role_code, permission_code) VALUES (?, ?)", rows);
    }

    public void audit(String actor, String action, String detail) {
        jdbcTemplate.update(
                "INSERT INTO control_audit (id, action, policy_id, hand_id, user_id, actor, detail, created_at) "
                        + "VALUES (?, ?, NULL, NULL, NULL, ?, JSON_OBJECT('detail', ?), ?)",
                idGenerator.nextId(), action, actor, detail, Timestamp.valueOf(LocalDateTime.now()));
    }

    public void auditUser(long userId, String actor, String action, String detail) {
        jdbcTemplate.update(
                "INSERT INTO control_audit (id, action, policy_id, hand_id, user_id, actor, detail, created_at) "
                        + "VALUES (?, ?, NULL, NULL, ?, ?, JSON_OBJECT('detail', ?), ?)",
                idGenerator.nextId(), action, userId, actor, detail, Timestamp.valueOf(LocalDateTime.now()));
    }

    private static RoleRow mapRole(ResultSet rs, int rowNum) throws SQLException {
        return new RoleRow(rs.getString("code"), rs.getString("name"), rs.getString("description"),
                rs.getBoolean("built_in"), rs.getBoolean("admin_role"));
    }

    private static PermissionRow mapPermission(ResultSet rs, int rowNum) throws SQLException {
        return new PermissionRow(rs.getString("code"), rs.getString("name"), rs.getString("group_code"),
                rs.getBoolean("sensitive_flag"), rs.getString("description"));
    }

    public record RoleRow(String code, String name, String description, boolean builtIn, boolean adminRole) {
    }

    public record PermissionRow(String code, String name, String groupCode, boolean sensitive,
                                String description) {
    }
}
