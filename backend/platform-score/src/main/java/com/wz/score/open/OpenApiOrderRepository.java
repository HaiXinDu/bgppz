package com.wz.score.open;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public class OpenApiOrderRepository {

    private static final String COLUMNS =
            "id, order_no, app_id, partner_order_no, external_user_id, user_id, package_code, "
                    + "package_name, amount_fen, paid_amount_fen, coin, status, partner_paid_at, "
                    + "paid_at, created_at";

    private final JdbcTemplate jdbcTemplate;

    public OpenApiOrderRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(long id, String orderNo, String appId, String partnerOrderNo,
                       String externalUserId, long userId, String packageCode, String packageName,
                       int amountFen, Integer paidAmountFen, int coin,
                       LocalDateTime partnerPaidAt, LocalDateTime paidAt) {
        jdbcTemplate.update(
                "INSERT INTO open_recharge_order (id, order_no, app_id, partner_order_no, "
                        + "external_user_id, user_id, package_code, package_name, amount_fen, "
                        + "paid_amount_fen, coin, status, partner_paid_at, paid_at, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PAID', ?, ?, ?)",
                id, orderNo, appId, partnerOrderNo, externalUserId, userId, packageCode, packageName,
                amountFen, paidAmountFen, coin,
                partnerPaidAt == null ? null : Timestamp.valueOf(partnerPaidAt),
                Timestamp.valueOf(paidAt), Timestamp.valueOf(paidAt));
    }

    public Optional<OpenOrder> findByPartnerOrderNo(String appId, String partnerOrderNo) {
        return query(appId, partnerOrderNo, false);
    }

    /**
     * 并发重复发货时使用当前读，避免 REPEATABLE READ 快照看不到刚提交的订单。
     */
    public Optional<OpenOrder> findByPartnerOrderNoForUpdate(String appId, String partnerOrderNo) {
        return query(appId, partnerOrderNo, true);
    }

    private Optional<OpenOrder> query(String appId, String partnerOrderNo, boolean forUpdate) {
        String sql = "SELECT " + COLUMNS + " FROM open_recharge_order "
                + "WHERE app_id = ? AND partner_order_no = ?" + (forUpdate ? " FOR UPDATE" : "");
        return jdbcTemplate.query(sql, OpenApiOrderRepository::mapOrder, appId, partnerOrderNo)
                .stream().findFirst();
    }

    private static OpenOrder mapOrder(ResultSet rs, int rowNum) throws SQLException {
        int paidAmount = rs.getInt("paid_amount_fen");
        Integer paidAmountFen = rs.wasNull() ? null : paidAmount;
        return new OpenOrder(
                rs.getLong("id"),
                rs.getString("order_no"),
                rs.getString("app_id"),
                rs.getString("partner_order_no"),
                rs.getString("external_user_id"),
                rs.getLong("user_id"),
                rs.getString("package_code"),
                rs.getString("package_name"),
                rs.getInt("amount_fen"),
                paidAmountFen,
                rs.getInt("coin"),
                rs.getString("status"),
                toTime(rs, "partner_paid_at"),
                toTime(rs, "paid_at"),
                toTime(rs, "created_at"));
    }

    private static LocalDateTime toTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    public record OpenOrder(long id, String orderNo, String appId, String partnerOrderNo,
                            String externalUserId, long userId, String packageCode,
                            String packageName, int amountFen, Integer paidAmountFen, int coin,
                            String status, LocalDateTime partnerPaidAt, LocalDateTime paidAt,
                            LocalDateTime createdAt) {
    }
}
