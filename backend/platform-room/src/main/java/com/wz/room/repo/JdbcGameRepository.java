package com.wz.room.repo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.deal.DealResult;
import com.wz.ddzz.card.Card;
import com.wz.ddzz.play.Play;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.stream.Collectors;

/**
 * 对局落库。发牌种子与置换日志必须在库中留存，否则复盘与对外验证都无从谈起。
 */
@Repository
public class JdbcGameRepository implements GameRepository {

    private static final Logger log = LoggerFactory.getLogger(JdbcGameRepository.class);

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;
    private final com.wz.deal.DealPipeline dealPipeline;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JdbcGameRepository(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator,
                              com.wz.deal.DealPipeline dealPipeline) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
        this.dealPipeline = dealPipeline;
    }

    @Override
    @Transactional
    public long saveHand(long tableId, int roundNo, int baseScore, DealResult deal,
                         Long policyId, long[] userIds) {
        long handId = idGenerator.nextId();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        jdbcTemplate.update(
                "INSERT INTO game_hand (id, table_id, round_no, status, base_score, multiplier, started_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                handId, tableId, roundNo, "DEALING", baseScore, 1, now);

        String swapJson = toJson(deal.swaps());
        boolean synthetic = policyId != null && !deal.swaps().isEmpty();

        for (int seat = 0; seat < deal.hands().size(); seat++) {
            long sessionId = idGenerator.nextId();
            double expectedWinrate = dealPipeline.expectedWinrate(deal.hands().get(seat));
            jdbcTemplate.update(
                    "INSERT INTO game_session (id, hand_id, seat_no, user_id, deal_seed, deal_seed_commit, "
                            + "deal_policy_id, deal_swap_log, expected_winrate, is_synthetic, verify_status, started_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    sessionId, handId, seat, userIds[seat], deal.serverSeed(), deal.serverSeedCommit(),
                    policyId, swapJson, expectedWinrate, synthetic ? 1 : 0, "self_reported", now);
        }
        return handId;
    }

    @Override
    public void saveBid(long handId, int seq, int seat, int score, String source) {
        jdbcTemplate.update(
                "INSERT INTO play_record (id, hand_id, seq, seat_no, play_type, cards, is_pass, "
                        + "bid_score, action_source, created_at) "
                        + "VALUES (?, ?, ?, ?, 'BID', '', 0, ?, ?, ?)",
                idGenerator.nextId(), handId, seq, seat, score, source,
                Timestamp.valueOf(LocalDateTime.now()));
    }

    @Override
    public void savePlay(long handId, int seq, int seat, Play play, String source) {
        String cards = play.cards().stream().map(Card::code).collect(Collectors.joining(","));
        jdbcTemplate.update(
                "INSERT INTO play_record (id, hand_id, seq, seat_no, play_type, cards, is_pass, "
                        + "bid_score, action_source, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?)",
                idGenerator.nextId(), handId, seq, seat, play.type().name(), cards,
                play.isPass() ? 1 : 0, source,
                Timestamp.valueOf(LocalDateTime.now()));
    }

    @Override
    @Transactional
    public void settleHand(long handId, int landlordSeat, int winnerSeat, int multiplier, int[] deltas) {
        jdbcTemplate.update(
                "UPDATE game_hand SET status = ?, landlord_seat = ?, multiplier = ?, ended_at = ? WHERE id = ?",
                "SETTLE", landlordSeat, multiplier, Timestamp.valueOf(LocalDateTime.now()), handId);
        for (int seat = 0; seat < deltas.length; seat++) {
            jdbcTemplate.update(
                    "UPDATE game_session SET won = ?, final_score = ? WHERE hand_id = ? AND seat_no = ?",
                    deltas[seat] > 0 ? 1 : 0, deltas[seat], handId, seat);
        }
        log.debug("结算落库 handId={} winner={} multiplier={}", handId, winnerSeat, multiplier);
    }

    @Override
    public void markHandStatus(long handId, String status) {
        jdbcTemplate.update(
                "UPDATE game_hand SET status = ?, ended_at = ? WHERE id = ?",
                status, Timestamp.valueOf(LocalDateTime.now()), handId);
    }

    @Override
    public void addUserScore(long userId, int delta) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(
                "INSERT INTO app_user (id, nickname, score, created_at, updated_at) VALUES (?, ?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE score = score + ?, updated_at = ?",
                userId, "玩家" + userId, delta, now, now, delta, now);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("序列化置换日志失败: {}", e.getMessage());
            return "[]";
        }
    }
}
