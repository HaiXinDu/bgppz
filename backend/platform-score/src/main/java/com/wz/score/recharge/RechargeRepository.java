package com.wz.score.recharge;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class RechargeRepository {

    private static final String PACKAGE_COLUMNS =
            "id, code, name, price_fen, coin, bonus_coin, sort_no";
    private static final String ORDER_COLUMNS =
            "id, order_no, user_id, package_code, amount_fen, coin, status, ticket, pay_url, "
                    + "partner_order_no, partner_event_id, created_at, paid_at";

    private final JdbcTemplate jdbcTemplate;

    public RechargeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<RechargePackage> packages() {
        return jdbcTemplate.query(
                "SELECT " + PACKAGE_COLUMNS + " FROM recharge_package "
                        + "WHERE enabled = 1 ORDER BY sort_no, id",
                RechargeRepository::mapPackage);
    }

    public Optional<RechargePackage> packageByCode(String code) {
        return jdbcTemplate.query(
                "SELECT " + PACKAGE_COLUMNS + " FROM recharge_package "
                        + "WHERE code = ? AND enabled = 1",
                RechargeRepository::mapPackage, code).stream().findFirst();
    }

    public void insertOrder(long id, String orderNo, long userId, String packageCode,
                            int amountFen, int coin) {
        Timestamp now = now();
        jdbcTemplate.update(
                "INSERT INTO recharge_order (id, order_no, user_id, package_code, amount_fen, coin, "
                        + "status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 'CREATED', ?, ?)",
                id, orderNo, userId, packageCode, amountFen, coin, now, now);
    }

    public void attachTicket(String orderNo, String ticket, String payUrl) {
        jdbcTemplate.update(
                "UPDATE recharge_order SET ticket = ?, pay_url = ?, updated_at = ? WHERE order_no = ?",
                ticket, payUrl, now(), orderNo);
    }

    public void attachPartnerOrder(String orderNo, String partnerOrderNo) {
        jdbcTemplate.update(
                "UPDATE recharge_order SET partner_order_no = ?, updated_at = ? WHERE order_no = ?",
                partnerOrderNo, now(), orderNo);
    }

    public void markClosed(String orderNo, String rawCallback) {
        jdbcTemplate.update(
                "UPDATE recharge_order SET status = 'CLOSED', raw_callback = ?, updated_at = ? "
                        + "WHERE order_no = ? AND status = 'CREATED'",
                rawCallback, now(), orderNo);
    }

    public void markFailed(String orderNo, String reason) {
        jdbcTemplate.update(
                "UPDATE recharge_order SET status = 'FAILED', raw_callback = ?, updated_at = ? "
                        + "WHERE order_no = ? AND status = 'CREATED'",
                reason, now(), orderNo);
    }

    public int markPaid(String orderNo, String partnerOrderNo, String partnerEventId, String rawCallback) {
        Timestamp now = now();
        return jdbcTemplate.update(
                "UPDATE recharge_order SET status = 'PAID', "
                        + "partner_order_no = COALESCE(?, partner_order_no), "
                        + "partner_event_id = COALESCE(?, partner_event_id), "
                        + "raw_callback = ?, paid_at = ?, updated_at = ? "
                        + "WHERE order_no = ? AND status = 'CREATED'",
                partnerOrderNo, partnerEventId, rawCallback, now, now, orderNo);
    }

    public Optional<RechargeOrder> findByOrderNo(String orderNo) {
        return first("SELECT " + ORDER_COLUMNS + " FROM recharge_order WHERE order_no = ?", orderNo);
    }

    public Optional<RechargeOrder> findByPartnerOrderNo(String partnerOrderNo) {
        return first("SELECT " + ORDER_COLUMNS + " FROM recharge_order WHERE partner_order_no = ?",
                partnerOrderNo);
    }

    public List<RechargeOrder> recentByUser(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return jdbcTemplate.query(
                "SELECT " + ORDER_COLUMNS + " FROM recharge_order WHERE user_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?",
                RechargeRepository::mapOrder, userId, safeLimit);
    }

    private Optional<RechargeOrder> first(String sql, Object... args) {
        return jdbcTemplate.query(sql, RechargeRepository::mapOrder, args).stream().findFirst();
    }

    private static RechargePackage mapPackage(ResultSet rs, int rowNum) throws SQLException {
        return new RechargePackage(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getInt("price_fen"),
                rs.getInt("coin"),
                rs.getInt("bonus_coin"),
                rs.getInt("sort_no"));
    }

    private static RechargeOrder mapOrder(ResultSet rs, int rowNum) throws SQLException {
        return new RechargeOrder(
                rs.getLong("id"),
                rs.getString("order_no"),
                rs.getLong("user_id"),
                rs.getString("package_code"),
                rs.getInt("amount_fen"),
                rs.getInt("coin"),
                rs.getString("status"),
                rs.getString("ticket"),
                rs.getString("pay_url"),
                rs.getString("partner_order_no"),
                rs.getString("partner_event_id"),
                toTime(rs, "created_at"),
                toTime(rs, "paid_at"));
    }

    private static LocalDateTime toTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    private static Timestamp now() {
        return Timestamp.valueOf(LocalDateTime.now());
    }
}
