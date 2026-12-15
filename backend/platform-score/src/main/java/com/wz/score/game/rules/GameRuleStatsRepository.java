package com.wz.score.game.rules;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Only settled, wallet-backed play. A snapshot on its own is not evidence of a played round. */
@Repository
public class GameRuleStatsRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public GameRuleStatsRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public record Totals(int version, JsonNode rules, long rounds, long stake, long payout) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Totals> totals(String code) {
        // Only constant SQL fragments can enter the query. One row per ticket/bet, hand or table.
        String play = switch (code) {
            case "slot" -> wallet("slot_spin b", "b.id", "b.bet_amount", "b.payout_amount",
                    "CONCAT('slot:',b.id,':bet')", "CONCAT('slot:',b.id,':win')", "GAME_BET", "GAME_WIN", "", "1=1");
            case "baccarat" -> wallet("baccarat_round b", "b.id", "b.total_bet", "b.total_payout",
                    "CONCAT('bacc:',b.id,':bet')", "CONCAT('bacc:',b.id,':win')", "GAME_BET", "GAME_WIN", "", "1=1");
            case "lottery" -> wallet("lottery_ticket b JOIN lottery_issue i ON i.id=b.issue_id", "b.issue_id",
                    "b.bet_amount", "b.payout_amount", "CONCAT('lottery:bet:',b.id)", "CONCAT('lottery:win:',b.id)",
                    "GAME_BET", "GAME_WIN", "", "i.status='SETTLED' AND b.status IN ('WON','LOST')");
            case "roulette" -> wallet("roulette_bet b JOIN roulette_round i ON i.id=b.round_id", "b.round_id",
                    "b.bet_amount", "b.payout_amount", "CONCAT('roulette:bet:',b.id)", "CONCAT('roulette:win:',b.id)",
                    "GAME_BET", "GAME_WIN", "", "i.status='SETTLED' AND b.status IN ('WON','LOST')");
            case "blackjack" -> wallet("blackjack_hand b", "b.id", "b.bet_amount", "b.payout_amount",
                    "CONCAT('bj:bet:',b.id)", "CONCAT('bj:win:',b.id)", "BLACKJACK_BET", "BLACKJACK_WIN",
                    extra("dbl", "CONCAT('bj:dbl:',b.id)", "BLACKJACK_DOUBLE"), "b.status='SETTLED'");
            case "holdem" -> wallet("holdem_hand b", "b.id", "b.player_invested", "b.payout_amount",
                    "CONCAT('holdem:ante:',b.id)", "CONCAT('holdem:win:',b.id)", "HOLDEM_ANTE", "HOLDEM_WIN",
                    raise("PREFLOP") + raise("FLOP") + raise("TURN") + raise("RIVER"), "b.status='SETTLED'");
            case "ddzz" -> DDZZ;
            case "mahjong" -> MAHJONG;
            default -> throw new BizException(ErrorCode.BAD_REQUEST, "不支持规则配置的游戏");
        };

        Map<Integer, Totals> result = new TreeMap<>(Comparator.reverseOrder());
        // Include published versions with no valid rounds. v0 has no game_rule_version row.
        jdbc.query("SELECT version_no, rules_json FROM game_rule_version WHERE game_code=?",
                rs -> { int v = rs.getInt(1); result.put(v, new Totals(v, read(rs.getString(2)), 0, 0, 0)); }, code);

        String sql = """
                SELECT a.version_no, a.rounds, a.stake, a.payout, snap.rules_json
                FROM (
                    SELECT r.version_no, MIN(r.round_id) sample_id, COUNT(DISTINCT r.round_id) rounds,
                           SUM(p.stake) stake, SUM(p.payout) payout
                    FROM game_round_rule r JOIN (%s) p ON p.round_id=r.round_id
                    WHERE r.game_code=? AND p.stake>0
                    GROUP BY r.version_no
                ) a JOIN game_round_rule snap ON snap.game_code=? AND snap.round_id=a.sample_id
                """.formatted(play);
        jdbc.query(sql, rs -> {
            int v = rs.getInt("version_no");
            result.put(v, new Totals(v, read(rs.getString("rules_json")), rs.getLong("rounds"),
                    rs.getLong("stake"), rs.getLong("payout")));
        }, code, code, code);
        return List.copyOf(result.values());
    }

    private JsonNode read(String json) {
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("读取规则JSON失败", e);
        }
    }

    // All bets in a shared draw settle independently. Never use the issue's combined totals
    // (they include simulated users). Match the full debit and payout to the settled record.
    private static String wallet(String tables, String roundId, String stake, String payout,
                                 String debitKey, String winKey, String debitSource, String winSource,
                                 String extras, String settled) {
        String debits = switch (debitSource) {
            case "BLACKJACK_BET" -> "-d.delta-COALESCE(dbl.delta,0)";
            case "HOLDEM_ANTE" -> "-d.delta-COALESCE(xPREFLOP.delta,0)-COALESCE(xFLOP.delta,0)"
                    + "-COALESCE(xTURN.delta,0)-COALESCE(xRIVER.delta,0)";
            default -> "-d.delta";
        };
        return """
                SELECT %s round_id, %s stake, COALESCE(w.delta,0) payout
                FROM %s
                JOIN app_user u ON u.id=b.user_id AND u.is_bot=0 AND u.id>0
                JOIN coin_ledger d ON d.biz_id=%s AND d.user_id=u.id AND d.game_code=?
                    AND d.source='%s' AND d.delta<0
                LEFT JOIN coin_ledger w ON w.biz_id=%s AND w.user_id=u.id AND w.game_code=d.game_code
                    AND w.source='%s' AND w.delta>0
                %s
                WHERE %s AND %s=(%s) AND %s=COALESCE(w.delta,0)
                """.formatted(roundId, debits, tables, debitKey, debitSource, winKey, winSource,
                extras, settled, stake, debits, payout);
    }

    private static String raise(String street) {
        return extra("x" + street, "CONCAT('holdem:bet:',b.id,':" + street + "')", "HOLDEM_BET");
    }

    private static String extra(String alias, String key, String source) {
        return """
                LEFT JOIN coin_ledger %1$s ON %1$s.biz_id=%2$s AND %1$s.user_id=u.id
                    AND %1$s.game_code=d.game_code AND %1$s.source='%3$s' AND %1$s.delta<0
                """.formatted(alias, key, source);
    }

    // DDZZ entry fees have table_id + round_no, settlements have hand_id. A redeal is refunded.
    private static final String DDZZ = """
            SELECT h.id round_id,
                   SUM(-e.delta + CASE WHEN s.final_score<0 THEN -s.final_score ELSE 0 END) stake,
                   SUM(CASE WHEN s.final_score>0 THEN s.final_score ELSE 0 END) payout
            FROM game_hand h JOIN game_session s ON s.hand_id=h.id
            JOIN app_user u ON u.id=s.user_id AND u.id>0 AND u.is_bot=0
            JOIN coin_ledger e ON e.table_id=h.table_id AND e.round_no=h.round_no AND e.user_id=s.user_id
                AND e.game_code=? AND e.source='ENTRY' AND e.delta=-h.base_score
            LEFT JOIN coin_ledger w ON w.hand_id=h.id AND w.user_id=s.user_id
                AND w.game_code=e.game_code AND w.source='SETTLE'
            WHERE h.status='SETTLE' AND s.final_score=COALESCE(w.delta,0)
                AND NOT EXISTS (SELECT 1 FROM coin_ledger f WHERE f.table_id=h.table_id
                    AND f.round_no=h.round_no AND f.game_code='ddzz' AND f.source='REFUND')
            GROUP BY h.id HAVING COUNT(*)=3 AND COUNT(DISTINCT s.user_id)=3 AND COUNT(DISTINCT s.seat_no)=3
            """;

    // Bots do not receive a mahjong_player_record. Require all four human seats, including
    // those with no balance change, and match each nonzero result to its wallet entry.
    private static final String MAHJONG = """
            SELECT m.id round_id, SUM(CASE WHEN p.delta<0 THEN -p.delta ELSE 0 END) stake,
                   SUM(CASE WHEN p.delta>0 THEN p.delta ELSE 0 END) payout
            FROM mahjong_match m JOIN mahjong_player_record p ON p.match_id=m.id
            JOIN app_user u ON u.id=p.user_id AND u.id>0 AND u.is_bot=0
            LEFT JOIN coin_ledger w ON w.game_code=? AND w.user_id=u.id
                AND w.biz_id=CONCAT('mj:',m.id,CASE WHEN p.delta>0 THEN ':win:' ELSE ':lose:' END,p.seat_no)
                AND w.source=CASE WHEN p.delta>0 THEN 'GAME_WIN' ELSE 'GAME_BET' END
            WHERE m.practice=0 AND p.practice=0 AND p.delta=COALESCE(w.delta,0)
            GROUP BY m.id HAVING COUNT(*)=4 AND COUNT(DISTINCT p.user_id)=4 AND COUNT(DISTINCT p.seat_no)=4
            """;
}
