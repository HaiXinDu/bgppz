package com.wz.score.game.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.exception.BizException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GameRuleStatsRepositoryTest {
    private JdbcTemplate jdbc;
    private GameRuleStatsRepository stats;

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        stats = new GameRuleStatsRepository(jdbc, new ObjectMapper());
        jdbc.execute("CREATE TABLE app_user(id BIGINT PRIMARY KEY, is_bot INT)");
        jdbc.execute("INSERT INTO app_user VALUES(1,0),(2,0),(3,0),(4,0),(5,1)");
        jdbc.execute("CREATE TABLE game_round_rule(game_code VARCHAR, round_id BIGINT, version_no INT, rules_json VARCHAR, PRIMARY KEY(game_code,round_id))");
        jdbc.execute("CREATE TABLE game_rule_version(game_code VARCHAR, version_no INT, rules_json VARCHAR)");
        jdbc.execute("CREATE TABLE coin_ledger(game_code VARCHAR, user_id BIGINT, source VARCHAR, delta INT, biz_id VARCHAR UNIQUE, hand_id BIGINT, table_id BIGINT, round_no INT)");
    }

    private void bind(String code, int id, int version) {
        jdbc.update("INSERT INTO game_round_rule VALUES(?,?,?,?)", code, id, version,
                GameRuleValidator.defaults(code).toString());
    }

    private void money(String code, int user, String source, int delta, String key) {
        jdbc.update("INSERT INTO coin_ledger(game_code,user_id,source,delta,biz_id) VALUES(?,?,?,?,?)",
                code, user, source, delta, key);
    }

    private void check(String code, int rounds, int stake, int payout) {
        var result = stats.totals(code);
        assertEquals(1, result.size());
        var row = result.getFirst();
        assertEquals(rounds, row.rounds());
        assertEquals(stake, row.stake());
        assertEquals(payout, row.payout());
    }

    @Test
    void instantGamesUseFrozenVersionsIgnoreBotsMissingPaymentsAndLegacyRows() {
        jdbc.execute("CREATE TABLE slot_spin(id BIGINT, user_id BIGINT, bet_amount INT, payout_amount INT)");
        jdbc.execute("CREATE TABLE baccarat_round(id BIGINT, user_id BIGINT, total_bet INT, total_payout INT)");
        jdbc.execute("INSERT INTO game_rule_version VALUES('slot',3,'{}')");
        jdbc.execute("INSERT INTO slot_spin VALUES(1,1,10,0),(2,1,10,20),(3,5,10,0),(4,1,10,0),(5,1,10,20)");
        for (int i = 1; i <= 5; i++) {
            if (i != 4) bind("slot", i, i == 1 ? 0 : 2);
            money("slot", i == 3 ? 5 : 1, "GAME_BET", -10, "slot:" + i + ":bet");
        }
        money("slot", 1, "GAME_WIN", 20, "slot:2:win");
        bind("baccarat", 1, 7);
        jdbc.execute("INSERT INTO baccarat_round VALUES(1,1,100,100)");
        money("baccarat", 1, "GAME_BET", -100, "bacc:1:bet");
        money("baccarat", 1, "GAME_WIN", 100, "bacc:1:win");
        check("baccarat", 1, 100, 100);
        var rows = stats.totals("slot");
        assertEquals(3, rows.size());
        assertEquals(3, rows.getFirst().version());
        assertEquals(0, rows.getFirst().rounds());
        assertEquals(2, rows.get(1).version());
        assertEquals(1, rows.get(1).rounds());
        assertEquals(10, rows.get(1).stake());
        assertEquals(20, rows.get(1).payout());
        assertEquals(0, rows.getLast().version());
        assertEquals(10, rows.getLast().stake());
        assertEquals(0, rows.getLast().payout());
        assertThrows(BizException.class, () -> stats.totals("unknown"));
    }

    @Test
    void sharedDrawCountsOnceWithMultipleTicketsAndIgnoresUnsettledAndBotBets() {
        for (String code : new String[]{"lottery", "roulette"}) {
            boolean lotto = code.equals("lottery");
            String draw = lotto ? "lottery_issue" : "roulette_round";
            String bet = lotto ? "lottery_ticket" : "roulette_bet";
            jdbc.execute("CREATE TABLE " + draw + "(id BIGINT,status VARCHAR)");
            jdbc.execute("CREATE TABLE " + bet + "(id BIGINT,user_id BIGINT,bet_amount INT,payout_amount INT,status VARCHAR,"
                    + (lotto ? "issue_id" : "round_id") + " BIGINT)");
            jdbc.execute("INSERT INTO " + draw + " VALUES(1,'SETTLED'),(2,'OPEN')");
            jdbc.execute("INSERT INTO " + bet + " VALUES(1,1,10,30,'WON',1),(2,1,10,0,'LOST',1),"
                    + "(3,5,10,0,'LOST',1),(4,1,10,0,'PENDING',1),(5,1,10,0,'LOST',2)");
            bind(code, 1, 4);
            bind(code, 2, 4);
            for (int i = 1; i <= 5; i++) money(code, i == 3 ? 5 : 1, "GAME_BET", -10, code + ":bet:" + i);
            money(code, 1, "GAME_WIN", 30, code + ":win:1");
            check(code, 1, 20, 30);
        }
    }

    @Test
    void includesDoublesRaisesAndPushesOnlyForSettledHands() {
        jdbc.execute("CREATE TABLE blackjack_hand(id BIGINT,user_id BIGINT,bet_amount INT,payout_amount INT,status VARCHAR)");
        jdbc.execute("CREATE TABLE holdem_hand(id BIGINT,user_id BIGINT,player_invested INT,payout_amount INT,status VARCHAR)");
        jdbc.execute("INSERT INTO blackjack_hand VALUES(1,1,20,20,'SETTLED'),(2,1,10,0,'PLAYING')");
        jdbc.execute("INSERT INTO holdem_hand VALUES(1,1,90,160,'SETTLED')");
        bind("blackjack", 1, 1);
        bind("blackjack", 2, 1);
        bind("holdem", 1, 1);
        money("blackjack", 1, "BLACKJACK_BET", -10, "bj:bet:1");
        money("blackjack", 1, "BLACKJACK_DOUBLE", -10, "bj:dbl:1");
        money("blackjack", 1, "BLACKJACK_WIN", 20, "bj:win:1");
        money("blackjack", 1, "BLACKJACK_BET", -10, "bj:bet:2");
        money("holdem", 1, "HOLDEM_ANTE", -20, "holdem:ante:1");
        money("holdem", 1, "HOLDEM_BET", -30, "holdem:bet:1:PREFLOP");
        money("holdem", 1, "HOLDEM_BET", -40, "holdem:bet:1:RIVER");
        money("holdem", 1, "HOLDEM_WIN", 160, "holdem:win:1");
        check("blackjack", 1, 20, 20);
        check("holdem", 1, 90, 160);
    }

    @Test
    void multiplayerRequiresWholeHumanTableAndNoRefunds() {
        jdbc.execute("CREATE TABLE game_hand(id BIGINT,table_id BIGINT,round_no INT,status VARCHAR,base_score INT)");
        jdbc.execute("CREATE TABLE game_session(hand_id BIGINT,user_id BIGINT,seat_no INT,final_score INT)");
        jdbc.execute("INSERT INTO game_hand VALUES(1,7,2,'SETTLE',5)");
        jdbc.execute("INSERT INTO game_session VALUES(1,1,0,20),(1,2,1,-10),(1,3,2,-10)");
        bind("ddzz", 1, 0);
        for (int i = 1; i <= 3; i++) {
            jdbc.update("INSERT INTO coin_ledger VALUES('ddzz',?,'ENTRY',-5,NULL,NULL,7,2)", i);
            jdbc.update("INSERT INTO coin_ledger VALUES('ddzz',?,'SETTLE',?,NULL,1,NULL,NULL)", i, i == 1 ? 20 : -10);
        }
        check("ddzz", 1, 35, 20);
        jdbc.execute("UPDATE app_user SET is_bot=1 WHERE id=3");
        assertTrue(stats.totals("ddzz").isEmpty());
        jdbc.execute("UPDATE app_user SET is_bot=0 WHERE id=3");
        jdbc.execute("INSERT INTO coin_ledger VALUES('ddzz',1,'REFUND',5,NULL,NULL,7,2)");
        assertTrue(stats.totals("ddzz").isEmpty());

        jdbc.execute("CREATE TABLE mahjong_match(id BIGINT,practice INT)");
        jdbc.execute("CREATE TABLE mahjong_player_record(match_id BIGINT,user_id BIGINT,seat_no INT,delta INT,practice INT)");
        jdbc.execute("INSERT INTO mahjong_match VALUES(1,0)");
        jdbc.execute("INSERT INTO mahjong_player_record VALUES(1,1,0,30,0),(1,2,1,-30,0),(1,3,2,0,0)");
        bind("mahjong", 1, 1);
        money("mahjong", 1, "GAME_WIN", 30, "mj:1:win:0");
        money("mahjong", 2, "GAME_BET", -30, "mj:1:lose:1");
        assertTrue(stats.totals("mahjong").isEmpty());
        jdbc.execute("INSERT INTO mahjong_player_record VALUES(1,4,3,0,0)");
        check("mahjong", 1, 30, 30);
        jdbc.execute("UPDATE mahjong_match SET practice=1");
        assertTrue(stats.totals("mahjong").isEmpty());
    }
}
