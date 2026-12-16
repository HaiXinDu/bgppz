package com.wz.auth.repo;

import com.wz.common.cache.TtlCache;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Repository
public class UserRepository {

    private static final String COLUMNS =
            "id, username, nickname, password_hash, coin_balance, role, email, status, is_bot, created_at, last_login_at, password_updated_at";

    private final JdbcTemplate jdbcTemplate;
    private final TtlCache<Long, Optional<AuthState>> authStateCache = new TtlCache<>(5_000L, 4096);

    public record AuthState(long id, String role, String status, LocalDateTime passwordUpdatedAt) {
    }

    public UserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<AuthState> findAuthState(long id) {
        return authStateCache.get(id, () -> {
            List<AuthState> rows = jdbcTemplate.query(
                    "SELECT id, role, status, password_updated_at FROM app_user WHERE id = ?",
                    (rs, rowNum) -> new AuthState(
                            rs.getLong("id"),
                            rs.getString("role"),
                            rs.getString("status"),
                            toTime(rs, "password_updated_at")),
                    id);
            return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
        });
    }

    public void evictAuthState(long id) {
        authStateCache.invalidate(id);
    }

    public Optional<UserRow> findByUsername(String username) {
        return first("SELECT " + COLUMNS + " FROM app_user WHERE username = ?", username);
    }

    public Optional<UserRow> findByEmail(String email) {
        return first("SELECT " + COLUMNS + " FROM app_user WHERE email = ?", email);
    }

    /**
     * 登录支持用户名或邮箱，两者都按原样精确匹配。
     */
    public Optional<UserRow> findByAccount(String account) {
        if (account == null || account.isBlank()) {
            return Optional.empty();
        }
        return first("SELECT " + COLUMNS + " FROM app_user WHERE username = ? OR email = ?",
                account.trim(), account.trim().toLowerCase());
    }

    public Optional<UserRow> findById(long id) {
        return first("SELECT " + COLUMNS + " FROM app_user WHERE id = ?", id);
    }

    @Transactional
    public long create(String username, String email, String nickname, String passwordHash, String role) {
        return createInternal(username, email, nickname, passwordHash, role, false);
    }

    @Transactional
    public long createBot(String username, String nickname) {
        return createInternal(username, null, nickname, null, "PLAYER", true);
    }

    private long createInternal(String username, String email, String nickname, String passwordHash,
                                String role, boolean bot) {
        long id = nextId();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        jdbcTemplate.update(
                "INSERT INTO app_user (id, username, email, nickname, password_hash, coin_balance, role, status, is_bot, "
                        + "created_at, updated_at, password_updated_at) VALUES (?, ?, ?, ?, ?, 0, ?, 'ACTIVE', ?, ?, ?, ?)",
                id, username, email, nickname, passwordHash, role, bot ? 1 : 0, now, now, now);
        jdbcTemplate.update(
                "INSERT IGNORE INTO rbac_user_role (user_id, role_code, created_at) VALUES (?, ?, ?)",
                id, role, now);
        return id;
    }

    public List<UserRow> findBots() {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM app_user WHERE is_bot = 1 ORDER BY id ASC",
                UserRepository::map);
    }

    public void updatePassword(long id, String passwordHash) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        jdbcTemplate.update(
                "UPDATE app_user SET password_hash = ?, password_updated_at = ?, updated_at = ? WHERE id = ?",
                passwordHash, now, now, id);
        authStateCache.invalidate(id);
    }

    public void markLogin(long id) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update("UPDATE app_user SET last_login_at = ?, updated_at = ? WHERE id = ?",
                now, now, id);
    }

    public void updateStatus(long id, String status, String reason) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        if ("BANNED".equals(status)) {
            jdbcTemplate.update(
                    "UPDATE app_user SET status = ?, banned_reason = ?, banned_at = ?, updated_at = ? WHERE id = ?",
                    status, reason, now, now, id);
        } else {
            jdbcTemplate.update(
                    "UPDATE app_user SET status = ?, banned_reason = NULL, banned_at = NULL, updated_at = ? WHERE id = ?",
                    status, now, id);
        }
        authStateCache.invalidate(id);
    }

    @Transactional
    public void updateRole(long id, String role) {
        jdbcTemplate.update("UPDATE app_user SET role = ?, updated_at = ? WHERE id = ?",
                role, Timestamp.valueOf(LocalDateTime.now()), id);
        jdbcTemplate.update("DELETE FROM rbac_user_role WHERE user_id = ?", id);
        jdbcTemplate.update("INSERT INTO rbac_user_role (user_id, role_code, created_at) VALUES (?, ?, ?)",
                id, role, Timestamp.valueOf(LocalDateTime.now()));
        authStateCache.invalidate(id);
    }

    public long countByRole(String role) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT user_id) FROM rbac_user_role WHERE role_code = ?",
                Long.class, role);
        return count == null ? 0 : count;
    }

    public List<UserRow> search(String keyword, String role, String status, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String sql = "SELECT " + COLUMNS + " FROM app_user" + where(keyword, role, status, args)
                + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";
        args.add(Math.max(1, Math.min(limit, 100)));
        args.add(Math.max(offset, 0));
        return jdbcTemplate.query(sql, UserRepository::map, args.toArray());
    }

    public long countSearch(String keyword, String role, String status) {
        List<Object> args = new ArrayList<>();
        String sql = "SELECT COUNT(*) FROM app_user" + where(keyword, role, status, args);
        Long count = jdbcTemplate.queryForObject(sql, Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    private String where(String keyword, String role, String status, List<Object> args) {
        StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (username LIKE ? ESCAPE '\\\\' OR nickname LIKE ? ESCAPE '\\\\' "
                    + "OR email LIKE ? ESCAPE '\\\\' OR CAST(id AS CHAR) LIKE ? ESCAPE '\\\\')");
            String like = "%" + escapeLike(keyword.trim()) + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (role != null && !role.isBlank()) {
            sql.append(" AND EXISTS (SELECT 1 FROM rbac_user_role ur "
                    + "WHERE ur.user_id = app_user.id AND ur.role_code = ?)");
            args.add(role);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            args.add(status);
        }
        return sql.toString();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private Optional<UserRow> first(String sql, Object... args) {
        List<UserRow> rows = jdbcTemplate.query(sql, UserRepository::map, args);
        return rows.stream().findFirst();
    }

    /**
     * 用户 id 直接暴露给前端，必须落在 JS 安全整数范围内，因此不用雪花 ID。
     */
    private long nextId() {
        long id;
        do {
            id = ThreadLocalRandom.current().nextLong(100_000_000L, 900_000_000L);
        } while (findById(id).isPresent());
        return id;
    }

    private static UserRow map(ResultSet rs, int rowNum) throws SQLException {
        return new UserRow(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("nickname"),
                rs.getString("password_hash"),
                rs.getInt("coin_balance"),
                rs.getString("role"),
                rs.getString("email"),
                rs.getString("status"),
                rs.getBoolean("is_bot"),
                toTime(rs, "created_at"),
                toTime(rs, "last_login_at"),
                toTime(rs, "password_updated_at"));
    }

    private static LocalDateTime toTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    public record UserRow(long id, String username, String nickname, String passwordHash,
                          int coin, String role, String email, String status, boolean bot,
                          LocalDateTime createdAt, LocalDateTime lastLoginAt,
                          LocalDateTime passwordUpdatedAt) {

        public UserRow(long id, String username, String nickname, String passwordHash,
                       int coin, String role, String email, String status,
                       LocalDateTime createdAt, LocalDateTime lastLoginAt,
                       LocalDateTime passwordUpdatedAt) {
            this(id, username, nickname, passwordHash, coin, role, email, status, false,
                    createdAt, lastLoginAt, passwordUpdatedAt);
        }

        public UserRow(long id, String username, String nickname, String passwordHash,
                       int coin, String role, String email, String status,
                       LocalDateTime createdAt, LocalDateTime lastLoginAt) {
            this(id, username, nickname, passwordHash, coin, role, email, status, false,
                    createdAt, lastLoginAt, null);
        }
    }
}
