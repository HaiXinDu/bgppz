package com.wz.score.recharge;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class RechargeApplicationRepository {

    private static final String COLUMNS =
            "id, apply_no, user_id, package_code, package_name, amount_fen, coin, status, "
                    + "agreement_version, agreed_at, remark, review_remark, reviewer, reviewed_at, "
                    + "created_at, updated_at";

    private final JdbcTemplate jdbcTemplate;

    public RechargeApplicationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(long id, String applyNo, long userId, RechargePackage pkg,
                       String agreementVersion, String remark) {
        Timestamp now = now();
        jdbcTemplate.update(
                "INSERT INTO recharge_application (id, apply_no, user_id, package_code, package_name, "
                        + "amount_fen, coin, status, agreement_version, agreed_at, remark, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?, ?)",
                id, applyNo, userId, pkg.code(), pkg.name(), pkg.priceFen(), pkg.totalCoin(),
                agreementVersion, now, truncate(remark, 255), now, now);
    }

    public void insertCustom(long id, String applyNo, long userId, int amountFen,
                             String agreementVersion, String remark) {
        Timestamp now = now();
        jdbcTemplate.update(
                "INSERT INTO recharge_application (id, apply_no, user_id, package_code, package_name, "
                        + "amount_fen, coin, status, agreement_version, agreed_at, remark, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?, ?)",
                id, applyNo, userId, RechargeCustom.PACKAGE_CODE, RechargeCustom.PACKAGE_NAME,
                amountFen, amountFen, agreementVersion, now, truncate(remark, 255), now, now);
    }

    public Optional<RechargeApplication> findById(long id) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM recharge_application WHERE id = ?",
                RechargeApplicationRepository::mapApplication, id).stream().findFirst();
    }

    public List<RechargeApplication> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM recharge_application WHERE user_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?",
                RechargeApplicationRepository::mapApplication, userId, safeLimit);
    }

    public int countPending(long userId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recharge_application WHERE user_id = ? AND status = 'PENDING'",
                Integer.class, userId);
        return value == null ? 0 : value;
    }

    public int approve(long id, String reviewer, String remark) {
        Timestamp now = now();
        return jdbcTemplate.update(
                "UPDATE recharge_application SET status = 'APPROVED', reviewer = ?, review_remark = ?, "
                        + "reviewed_at = ?, updated_at = ? WHERE id = ? AND status = 'PENDING'",
                truncate(reviewer, 64), truncate(remark, 255), now, now, id);
    }

    public int reject(long id, String reviewer, String reason) {
        Timestamp now = now();
        return jdbcTemplate.update(
                "UPDATE recharge_application SET status = 'REJECTED', reviewer = ?, review_remark = ?, "
                        + "reviewed_at = ?, updated_at = ? WHERE id = ? AND status = 'PENDING'",
                truncate(reviewer, 64), truncate(reason, 255), now, now, id);
    }

    public List<AdminApplicationRow> adminRows(String status, String keyword, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String where = filter(status, keyword, args);
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(
                "SELECT a.id, a.apply_no, a.user_id, u.username, u.nickname, a.package_code, "
                        + "a.package_name, a.amount_fen, a.coin, a.status, a.agreement_version, "
                        + "a.agreed_at, a.remark, a.review_remark, a.reviewer, a.reviewed_at, a.created_at "
                        + "FROM recharge_application a LEFT JOIN app_user u ON u.id = a.user_id "
                        + where + " ORDER BY a.created_at DESC, a.id DESC LIMIT ? OFFSET ?",
                RechargeApplicationRepository::mapAdminRow, args.toArray());
    }

    public int count(String status, String keyword) {
        List<Object> args = new ArrayList<>();
        String where = filter(status, keyword, args);
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recharge_application a LEFT JOIN app_user u ON u.id = a.user_id "
                        + where, Integer.class, args.toArray());
        return value == null ? 0 : value;
    }

    public int countByStatus(String status) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recharge_application WHERE status = ?", Integer.class, status);
        return value == null ? 0 : value;
    }

    public int countReviewedToday(String status) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recharge_application WHERE status = ? AND reviewed_at >= ?",
                Integer.class, status, Timestamp.valueOf(LocalDate.now().atStartOfDay()));
        return value == null ? 0 : value;
    }

    public int sumCoinReviewedToday(String status) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(coin), 0) FROM recharge_application "
                        + "WHERE status = ? AND reviewed_at >= ?",
                Integer.class, status, Timestamp.valueOf(LocalDate.now().atStartOfDay()));
        return value == null ? 0 : value;
    }

    private static String filter(String status, String keyword, List<Object> args) {
        StringBuilder where = new StringBuilder("WHERE 1 = 1");
        if (status != null && !status.isBlank()) {
            where.append(" AND a.status = ?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (a.apply_no LIKE ? OR u.username LIKE ? OR u.nickname LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        return where.toString();
    }

    private static RechargeApplication mapApplication(ResultSet rs, int rowNum) throws SQLException {
        return new RechargeApplication(
                rs.getLong("id"),
                rs.getString("apply_no"),
                rs.getLong("user_id"),
                rs.getString("package_code"),
                rs.getString("package_name"),
                rs.getInt("amount_fen"),
                rs.getInt("coin"),
                rs.getString("status"),
                rs.getString("agreement_version"),
                toTime(rs, "agreed_at"),
                rs.getString("remark"),
                rs.getString("review_remark"),
                rs.getString("reviewer"),
                toTime(rs, "reviewed_at"),
                toTime(rs, "created_at"),
                toTime(rs, "updated_at"));
    }

    private static AdminApplicationRow mapAdminRow(ResultSet rs, int rowNum) throws SQLException {
        return new AdminApplicationRow(
                String.valueOf(rs.getLong("id")),
                rs.getString("apply_no"),
                String.valueOf(rs.getLong("user_id")),
                rs.getString("username"),
                rs.getString("nickname"),
                rs.getString("package_code"),
                rs.getString("package_name"),
                rs.getInt("amount_fen"),
                rs.getInt("coin"),
                rs.getString("status"),
                rs.getString("agreement_version"),
                toTime(rs, "agreed_at"),
                rs.getString("remark"),
                rs.getString("review_remark"),
                rs.getString("reviewer"),
                toTime(rs, "reviewed_at"),
                toTime(rs, "created_at"));
    }

    private static LocalDateTime toTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    private static Timestamp now() {
        return Timestamp.valueOf(LocalDateTime.now());
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    public record AdminApplicationRow(String id, String applyNo, String userId, String username,
                                      String nickname, String packageCode, String packageName,
                                      int amountFen, int coin, String status, String agreementVersion,
                                      LocalDateTime agreedAt, String remark, String reviewRemark,
                                      String reviewer, LocalDateTime reviewedAt, LocalDateTime createdAt) {
    }
}
