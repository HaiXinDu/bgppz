package com.wz.score;

import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.game.GameCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 蛙币账户实现：所有余额变动都在这里落库并写流水，再同步排行榜。
 * 扣费与下注使用条件更新，保证并发下不会扣成负数。
 */
@Service
public class CoinService implements CoinLedger {

    private static final Logger log = LoggerFactory.getLogger(CoinService.class);
    private static final String GLOBAL_BOARD = "global";
    private static final String DDZZ_GAME = GameCodes.DDZZ;
    private static final String PLATFORM_GAME = GameCodes.PLATFORM;

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;
    private final ScoreBoard scoreBoard;

    @Value("${platform.coin.register-gift:1000}")
    private int registerGift;

    public CoinService(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator, ScoreBoard scoreBoard) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
        this.scoreBoard = scoreBoard;
    }

    @Override
    public int balanceOf(long userId) {
        List<Integer> rows = jdbcTemplate.queryForList(
                "SELECT coin_balance FROM app_user WHERE id = ?", Integer.class, userId);
        return rows.isEmpty() || rows.get(0) == null ? 0 : rows.get(0);
    }

    @Override
    public void ensureBalance(long userId, int amount) {
        if (amount <= 0) {
            return;
        }
        int balance = balanceOf(userId);
        if (balance < amount) {
            throw new BizException(ErrorCode.INSUFFICIENT_COIN,
                    "蛙币不足，至少需要 " + amount + "，当前 " + balance);
        }
    }

    @Override
    @Transactional
    public void chargeEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {
        if (amount <= 0 || userIds == null || userIds.isEmpty()) {
            return;
        }
        List<Long> sorted = userIds.stream().filter(id -> id != null && id > 0)
                .distinct().sorted().toList();
        for (Long userId : sorted) {
            int updated = jdbcTemplate.update(
                    "UPDATE app_user SET coin_balance = coin_balance - ?, updated_at = ? "
                            + "WHERE id = ? AND coin_balance >= ?",
                    amount, now(), userId, amount);
            if (updated == 0) {
                throw new BizException(ErrorCode.INSUFFICIENT_COIN,
                        "蛙币不足，至少需要 " + amount + "，无法开始本局");
            }
        }
        for (Long userId : sorted) {
            int balance = balanceOf(userId);
            insertLedger(userId, -amount, balance, "ENTRY", DDZZ_GAME, null,
                    tableId, null, roundNo, null, "第 " + roundNo + " 局底注");
            syncScore(DDZZ_GAME, userId, -amount, balance, false);
        }
    }

    @Override
    @Transactional
    public void refundEntries(long tableId, int roundNo, int amount, Collection<Long> userIds) {
        if (amount <= 0 || userIds == null || userIds.isEmpty()) {
            return;
        }
        List<Long> sorted = userIds.stream().filter(id -> id != null && id > 0)
                .distinct().sorted().toList();
        for (Long userId : sorted) {
            jdbcTemplate.update(
                    "UPDATE app_user SET coin_balance = coin_balance + ?, updated_at = ? WHERE id = ?",
                    amount, now(), userId);
        }
        for (Long userId : sorted) {
            int balance = balanceOf(userId);
            insertLedger(userId, amount, balance, "REFUND", DDZZ_GAME, null,
                    tableId, null, roundNo, null, "第 " + roundNo + " 局重发底注退回");
            syncScore(DDZZ_GAME, userId, amount, balance, false);
        }
    }

    @Override
    @Transactional
    public void settle(long userId, long handId, int delta) {
        if (delta == 0) {
            return;
        }
        // 带业务幂等键：同一 handId+user 重复结算会被 uk_coin_biz_id 拦截并回滚
        String bizId = truncate("ddzz:settle:" + handId + ":" + userId, 64);
        Integer settled = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM coin_ledger WHERE biz_id = ?", Integer.class, bizId);
        if (settled != null && settled > 0) {
            return;
        }
        if (delta > 0) {
            creditBalance(userId, delta);
        } else {
            jdbcTemplate.update(
                    "UPDATE app_user SET coin_balance = coin_balance + ?, updated_at = ? WHERE id = ?",
                    delta, now(), userId);
        }
        int balance = balanceOf(userId);
        insertLedger(userId, delta, balance, "SETTLE", DDZZ_GAME, bizId,
                null, handId, null, null, "对局结算");
        syncScore(DDZZ_GAME, userId, delta, balance, false);
    }

    @Override
    @Transactional
    public int debit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
        if (amount <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "扣减金额必须大于 0");
        }
        int updated = jdbcTemplate.update(
                "UPDATE app_user SET coin_balance = coin_balance - ?, updated_at = ? "
                        + "WHERE id = ? AND coin_balance >= ?",
                amount, now(), userId, amount);
        if (updated == 0) {
            int balance = balanceOf(userId);
            throw new BizException(ErrorCode.INSUFFICIENT_COIN,
                    "蛙币不足，至少需要 " + amount + "，当前 " + balance);
        }
        int balance = balanceOf(userId);
        String code = normalizeGameCode(gameCode);
        String ledgerSource = (source == null || source.isBlank()) ? "GAME_BET" : source;
        insertLedger(userId, -amount, balance, ledgerSource, code, truncate(bizId, 64),
                null, null, null, null, truncate(remark, 255));
        syncScore(code, userId, -amount, balance, false);
        return balance;
    }

    @Override
    @Transactional
    public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
        if (amount <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "入账金额必须大于 0");
        }
        creditBalance(userId, amount);
        int balance = balanceOf(userId);
        String code = normalizeGameCode(gameCode);
        String ledgerSource = (source == null || source.isBlank()) ? "GAME_WIN" : source;
        insertLedger(userId, amount, balance, ledgerSource, code, truncate(bizId, 64),
                null, null, null, null, truncate(remark, 255));
        syncScore(code, userId, amount, balance, false);
        return balance;
    }

    @Override
    @Transactional
    public int betAndSettle(long userId, int betAmount, int payoutAmount, String gameCode,
                            String bizId, Long refId, String remark) {
        if (betAmount <= 0 || payoutAmount < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "下注与派奖金额不合法");
        }
        int updated = jdbcTemplate.update(
                "UPDATE app_user SET coin_balance = coin_balance - ?, updated_at = ? "
                        + "WHERE id = ? AND coin_balance >= ?",
                betAmount, now(), userId, betAmount);
        if (updated == 0) {
            int balance = balanceOf(userId);
            throw new BizException(ErrorCode.INSUFFICIENT_COIN,
                    "蛙币不足，至少需要 " + betAmount + "，当前 " + balance);
        }
        String code = normalizeGameCode(gameCode);
        if (bizId == null || bizId.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "结算缺少业务幂等键");
        }
        String betBizId = truncate(bizId + ":bet", 64);
        int afterBet = balanceOf(userId);
        insertLedger(userId, -betAmount, afterBet, "GAME_BET", code, betBizId,
                null, refId, null, null, truncate(remark, 255));

        int finalBalance = afterBet;
        if (payoutAmount > 0) {
            creditBalance(userId, payoutAmount);
            finalBalance = afterBet + payoutAmount;
            String winBizId = truncate(bizId + ":win", 64);
            insertLedger(userId, payoutAmount, finalBalance, "GAME_WIN", code, winBizId,
                    null, refId, null, null, truncate(remark, 255));
        }

        syncGlobalAndGame(code, userId, payoutAmount - betAmount, finalBalance);
        return finalBalance;
    }

    @Override
    @Transactional
    public int recharge(long userId, long orderId, int coin, String remark) {
        if (coin <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "充值蛙币必须大于 0");
        }
        creditBalance(userId, coin);
        int balance = balanceOf(userId);
        insertLedger(userId, coin, balance, "RECHARGE", PLATFORM_GAME, "recharge:" + orderId,
                null, null, null, null,
                truncate(remark == null ? "充值订单 " + orderId : remark, 255));
        // 充值只更新全局余额榜，不写游戏战绩榜，否则充钱即可刷榜
        syncScore(PLATFORM_GAME, userId, coin, balance, false);
        return balance;
    }

    @Override
    @Transactional
    public int adjust(long userId, int delta, String operator, String remark) {
        if (delta == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "蛙币增减值不能为 0");
        }
        int updated;
        if (delta < 0) {
            updated = jdbcTemplate.update(
                    "UPDATE app_user SET coin_balance = coin_balance + ?, updated_at = ? "
                            + "WHERE id = ? AND coin_balance + ? >= 0",
                    delta, now(), userId, delta);
            if (updated == 0) {
                int balance = balanceOf(userId);
                throw new BizException(ErrorCode.INSUFFICIENT_COIN,
                        "蛙币不足，当前 " + balance + "，最多可扣 " + Math.max(0, balance));
            }
        } else {
            creditBalance(userId, delta);
            updated = 1;
        }
        if (updated == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        int balance = balanceOf(userId);
        insertLedger(userId, delta, balance, "ADMIN_ADJUST", PLATFORM_GAME, null,
                null, null, null, truncate(operator, 64), truncate(remark, 255));
        syncScore(PLATFORM_GAME, userId, balance, balance, true);
        return balance;
    }

    @Override
    @Transactional
    public int grantInitial(long userId) {
        if (registerGift <= 0) {
            return balanceOf(userId);
        }
        creditBalance(userId, registerGift);
        int balance = balanceOf(userId);
        insertLedger(userId, registerGift, balance, "REGISTER_BONUS", PLATFORM_GAME, "reg:" + userId,
                null, null, null, null, "新用户注册赠送");
        syncScore(PLATFORM_GAME, userId, balance, balance, true);
        return balance;
    }

    @Override
    public List<Entry> recent(long userId, int limit) {
        return recent(userId, null, limit);
    }

    @Override
    public List<Entry> recent(long userId, String gameCode, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        if (gameCode == null || gameCode.isBlank()) {
            return jdbcTemplate.query(
                    "SELECT id, user_id, delta, balance_after, source, game_code, biz_id, "
                            + "table_id, hand_id, round_no, operator, remark, created_at FROM coin_ledger "
                            + "WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                    CoinService::mapEntry, userId, safeLimit);
        }
        return jdbcTemplate.query(
                "SELECT id, user_id, delta, balance_after, source, game_code, biz_id, "
                        + "table_id, hand_id, round_no, operator, remark, created_at FROM coin_ledger "
                        + "WHERE user_id = ? AND game_code = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                CoinService::mapEntry, userId, gameCode.trim(), safeLimit);
    }

    private void insertLedger(long userId, int delta, int balanceAfter, String source,
                              String gameCode, String bizId, Long tableId, Long handId,
                              Integer roundNo, String operator, String remark) {
        jdbcTemplate.update(
                "INSERT INTO coin_ledger (id, user_id, delta, balance_after, source, game_code, biz_id, "
                        + "table_id, hand_id, round_no, operator, remark, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                idGenerator.nextId(), userId, delta, balanceAfter, source, gameCode, bizId,
                tableId, handId, roundNo, operator, remark, now());
    }

    /**
     * 排行榜同步失败不影响蛙币落库，余额始终以数据库为准。
     */
    /** 正数入账统一走这里，用条件更新防止 coin_balance(int) 溢出成负数。 */
    private void creditBalance(long userId, int amount) {
        int updated = jdbcTemplate.update(
                "UPDATE app_user SET coin_balance = coin_balance + ?, updated_at = ? "
                        + "WHERE id = ? AND coin_balance <= ?",
                amount, now(), userId, Integer.MAX_VALUE - amount);
        if (updated == 0) {
            Integer current = jdbcTemplate.queryForObject(
                    "SELECT coin_balance FROM app_user WHERE id = ?", Integer.class, userId);
            if (current == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
            }
            throw new BizException(ErrorCode.INTERNAL, "蛙币余额已达上限，无法入账");
        }
    }

    private void runAfterCommit(Runnable action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
        } else {
            action.run();
        }
    }

    private void syncScore(String gameCode, long userId, int value, int balanceAfter, boolean absolute) {
        runAfterCommit(() -> {
            try {
                if (absolute) {
                    scoreBoard.setScore(GLOBAL_BOARD, userId, balanceAfter);
                    scoreBoard.setScore(gameCode, userId, value);
                } else {
                    scoreBoard.setScore(GLOBAL_BOARD, userId, balanceAfter);
                    scoreBoard.addScore(gameCode, userId, value);
                }
            } catch (RuntimeException e) {
                log.warn("同步蛙币排行榜失败 user={}: {}", userId, e.getMessage());
            }
        });
    }

    private void syncGlobalAndGame(String gameCode, long userId, int netDelta, int balanceAfter) {
        runAfterCommit(() -> {
            try {
                scoreBoard.setScore(GLOBAL_BOARD, userId, balanceAfter);
                scoreBoard.setScore(DDZZ_GAME, userId, balanceAfter);
                if (!DDZZ_GAME.equals(gameCode) && !PLATFORM_GAME.equals(gameCode) && netDelta != 0) {
                    scoreBoard.addScore(gameCode, userId, netDelta);
                }
            } catch (RuntimeException e) {
                log.warn("同步多游戏排行榜失败 user={} game={}: {}", userId, gameCode, e.getMessage());
            }
        });
    }

    private static String normalizeGameCode(String gameCode) {
        return (gameCode == null || gameCode.isBlank()) ? PLATFORM_GAME : gameCode.trim();
    }

    private static Timestamp now() {
        return Timestamp.valueOf(LocalDateTime.now());
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static Entry mapEntry(ResultSet rs, int rowNum) throws SQLException {
        Timestamp createdAt = rs.getTimestamp("created_at");
        return new Entry(
                String.valueOf(rs.getLong("id")),
                rs.getLong("user_id"),
                rs.getInt("delta"),
                rs.getInt("balance_after"),
                rs.getString("source"),
                rs.getString("game_code"),
                rs.getString("biz_id"),
                nullableLong(rs, "table_id"),
                nullableLong(rs, "hand_id"),
                nullableInt(rs, "round_no"),
                rs.getString("operator"),
                rs.getString("remark"),
                createdAt == null ? null : createdAt.toLocalDateTime());
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
