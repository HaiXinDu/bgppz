package com.wz.score;

import com.wz.score.game.GameCodes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;

@Service
public class DailyCheckinService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int REWARD = 200;
    private final JdbcTemplate jdbc;
    private final CoinLedger ledger;

    public DailyCheckinService(JdbcTemplate jdbc, CoinLedger ledger) {
        this.jdbc = jdbc;
        this.ledger = ledger;
    }

    public record Result(LocalDate day, boolean checkedIn, int reward, int credited, int balance) {}

    public Result status(long userId) {
        LocalDate day = LocalDate.now(ZONE);
        return new Result(day, claimed(key(userId, day)), REWARD, 0, ledger.balanceOf(userId));
    }

    @Transactional
    public Result claim(long userId) {
        // Serialize claims with all other wallet writes. uk_coin_biz_id also enforces uniqueness.
        int balance = jdbc.queryForObject("SELECT coin_balance FROM app_user WHERE id = ? FOR UPDATE",
                Integer.class, userId);
        LocalDate day = LocalDate.now(ZONE);
        String key = key(userId, day);
        if (claimed(key)) {
            return new Result(day, true, REWARD, 0, balance);
        }
        int updated = ledger.credit(userId, REWARD, GameCodes.PLATFORM, key, "DAILY_CHECKIN", "每日签到");
        return new Result(day, true, REWARD, REWARD, updated);
    }

    private boolean claimed(String key) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coin_ledger WHERE biz_id = ?", Integer.class, key) > 0;
    }

    private String key(long userId, LocalDate day) {
        return "checkin:" + userId + ":" + day;
    }
}
