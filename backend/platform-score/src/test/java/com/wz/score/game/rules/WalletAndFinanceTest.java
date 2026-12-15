package com.wz.score.game.rules;

import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.score.CoinService;
import com.wz.score.DailyCheckinService;
import com.wz.score.ScoreBoard;
import com.wz.score.game.GameCatalogRepository;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class WalletAndFinanceTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private DailyCheckinService checkins;

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=OPERATOR");
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        jdbc.execute("CREATE TABLE app_user(id BIGINT PRIMARY KEY, coin_balance INT, updated_at TIMESTAMP)");
        jdbc.execute("INSERT INTO app_user(id, coin_balance) VALUES(1, 100), (2, 0)");
        jdbc.execute("""
                CREATE TABLE coin_ledger(id BIGINT PRIMARY KEY, user_id BIGINT, delta INT, balance_after INT,
                    source VARCHAR(24), game_code VARCHAR(32), biz_id VARCHAR(64) UNIQUE, table_id BIGINT,
                    hand_id BIGINT, round_no INT, operator VARCHAR(64), remark VARCHAR(255), created_at TIMESTAMP)
                """);
        var ledger = new CoinService(jdbc, new SnowflakeIdGenerator(1, 1), ScoreBoard.noop());
        checkins = new DailyCheckinService(jdbc, ledger);
    }

    @Test
    void concurrentCheckinsCreditOneRowPerUserAndDay() throws Exception {
        var gate = new CountDownLatch(1);
        assertFalse(checkins.status(1).checkedIn());
        try (var pool = Executors.newFixedThreadPool(6)) {
            var claims = IntStream.range(0, 6).mapToObj(i -> pool.submit(() -> {
                gate.await();
                return tx.execute(status -> checkins.claim(1));
            })).toList();
            gate.countDown();
            int credited = 0;
            for (var claim : claims) credited += claim.get().credited();
            assertEquals(200, credited);
        }
        assertTrue(checkins.status(1).checkedIn());
        assertEquals(300, checkins.status(1).balance());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM coin_ledger", Integer.class));
        assertFalse(checkins.status(2).checkedIn());
        assertTrue(new GameCatalogRepository(jdbc).financeStats().isEmpty());
    }

    @Test
    void financeIncludesDoublesRaisesAndPayoutsWithoutCountingExtraRounds() {
        jdbc.execute("""
                INSERT INTO coin_ledger(id,user_id,game_code,source,delta) VALUES
                    (1,1,'blackjack','BLACKJACK_BET',-10), (2,1,'blackjack','BLACKJACK_DOUBLE',-10),
                    (3,1,'blackjack','BLACKJACK_WIN',40), (4,2,'holdem','HOLDEM_ANTE',-50),
                    (5,2,'holdem','HOLDEM_BET',-100), (6,2,'holdem','HOLDEM_WIN',120),
                    (7,2,'ddzz','ENTRY',-5), (8,2,'ddzz','SETTLE',-10), (9,1,'ddzz','SETTLE',10)
                """);
        var rows = new GameCatalogRepository(jdbc).financeStats();
        assertEquals(20, rows.get("blackjack").totalBet());
        assertEquals(40, rows.get("blackjack").totalPayout());
        assertEquals(1, rows.get("blackjack").rounds());
        assertEquals(1, rows.get("holdem").rounds());
        assertEquals(30, rows.get("holdem").houseNet());
        assertEquals(80.0, rows.get("holdem").actualRtp());
        assertEquals(5, rows.get("ddzz").houseNet());
    }

    @Test
    void settleIsIdempotentAndCreditRejectsOverflow() {
        var ledger = new CoinService(jdbc, new SnowflakeIdGenerator(1, 1), ScoreBoard.noop());
        ledger.settle(1L, 777L, 50);
        assertDoesNotThrow(() -> ledger.settle(1L, 777L, 50));
        assertEquals(150, ledger.balanceOf(1L));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM coin_ledger WHERE hand_id = 777", Integer.class));

        jdbc.update("UPDATE app_user SET coin_balance = ? WHERE id = 2", Integer.MAX_VALUE - 10);
        assertThrows(com.wz.common.exception.BizException.class,
                () -> ledger.credit(2L, 100, "slot", "overflow:1", "GAME_WIN", "overflow"));
        assertEquals(Integer.MAX_VALUE - 10, ledger.balanceOf(2L));
    }
}
