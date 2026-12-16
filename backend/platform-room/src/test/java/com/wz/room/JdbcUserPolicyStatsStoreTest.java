package com.wz.room;

import com.wz.ai.winrate.WinRateTable;
import com.wz.common.id.SnowflakeIdGenerator;
import com.wz.deal.CommitReveal;
import com.wz.deal.DealPipeline;
import com.wz.deal.DealRequest;
import com.wz.deal.DealResult;
import com.wz.deal.policy.DealPolicy;
import com.wz.deal.policy.PolicyContext;
import com.wz.ddzz.hand.GameMode;
import com.wz.room.repo.JdbcGameRepository;
import com.wz.room.service.JdbcUserPolicyStatsStore;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcUserPolicyStatsStoreTest {

    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);

        jdbc.execute("""
                CREATE TABLE game_hand (
                    id BIGINT NOT NULL PRIMARY KEY,
                    table_id BIGINT NOT NULL,
                    round_no INT NOT NULL,
                    game_mode VARCHAR(24) NOT NULL DEFAULT 'CLASSIC',
                    policy_id BIGINT NULL,
                    policy_target_seat INT NULL,
                    status VARCHAR(24) NOT NULL,
                    landlord_seat INT NULL,
                    base_score INT NOT NULL,
                    multiplier INT NOT NULL DEFAULT 1,
                    bottom_cards VARCHAR(64) NULL,
                    started_at DATETIME NOT NULL,
                    ended_at DATETIME NULL
                )
                """);
        jdbc.execute("""
                CREATE TABLE game_session (
                    id BIGINT NOT NULL PRIMARY KEY,
                    hand_id BIGINT NOT NULL,
                    seat_no INT NOT NULL,
                    user_id BIGINT NOT NULL,
                    deal_seed CHAR(64) NOT NULL,
                    deal_seed_commit CHAR(64) NOT NULL,
                    deal_policy_id BIGINT NULL,
                    deal_swap_log VARCHAR(4000) NULL,
                    expected_winrate DECIMAL(6, 5) NULL,
                    won TINYINT(1) NULL,
                    raw_score INT NULL,
                    final_score INT NULL,
                    is_synthetic TINYINT(1) NOT NULL DEFAULT 0,
                    verify_status VARCHAR(24) NOT NULL DEFAULT 'self_reported',
                    started_at DATETIME NOT NULL,
                    ended_at DATETIME NULL
                )
                """);
    }

    private static DealPolicy policy(long id, int cooldownWindow) {
        return new DealPolicy(id, "p-" + id, "ddzz", DealPolicy.MODE_ALL, "ALL", null,
                0.55, 0.70, 1.0, 4, cooldownWindow, 1, 100, 10, true);
    }

    private void insertHandAndSession(long handId, long sessionId, int seatNo, long userId,
                                      Long handPolicyId, Integer handTargetSeat,
                                      Long sessionPolicyId, LocalDateTime bjTime) {
        Timestamp ts = Timestamp.from(bjTime.atZone(BEIJING).toInstant());
        jdbc.update(
                "INSERT INTO game_hand (id, table_id, round_no, game_mode, policy_id, policy_target_seat, "
                        + "status, base_score, multiplier, started_at) VALUES (?, ?, ?, 'CLASSIC', ?, ?, 'SETTLE', 1, 1, ?)",
                handId, 100L, (int) handId, handPolicyId, handTargetSeat, ts);
        jdbc.update(
                "INSERT INTO game_session (id, hand_id, seat_no, user_id, deal_seed, deal_seed_commit, "
                        + "deal_policy_id, is_synthetic, verify_status, started_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, 'self_reported', ?)",
                sessionId, handId, seatNo, userId, "a".repeat(64), "b".repeat(64), sessionPolicyId, ts);
    }

    @Test
    @DisplayName("非正数 userId 直接返回空上下文")
    void ignoresNonPositiveUserId() {
        JdbcUserPolicyStatsStore store = new JdbcUserPolicyStatsStore(jdbc);
        assertThat(store.contextOf(0L, List.of(policy(1L, 10)))).isEqualTo(PolicyContext.of(0));
        assertThat(store.contextOf(-1L, List.of(policy(1L, 10)))).isEqualTo(PolicyContext.of(0));
    }

    @Test
    @DisplayName("按北京时间 00:00 统计当日命中，并按 policy_target_seat 精确归因与兼容旧数据")
    void countsBeijingDayHitsTargetSeatAndLegacyFallback() {
        Instant fixedNow = LocalDateTime.of(2026, 6, 15, 10, 0).atZone(BEIJING).toInstant();
        Clock fixedClock = Clock.fixed(fixedNow, BEIJING);
        JdbcUserPolicyStatsStore store = new JdbcUserPolicyStatsStore(jdbc, fixedClock);

        long userId = 5001L;
        // 北京时间昨天 23:59 -> 不计入今日，但计入 totalGames 与冷却窗口
        insertHandAndSession(1L, 101L, 0, userId, 10L, 0, 10L, LocalDateTime.of(2026, 6, 14, 23, 59));
        // 北京时间今天 00:01（在 UTC 仍是前一天 16:01）-> 必须计入今日
        insertHandAndSession(2L, 102L, 1, userId, 10L, 1, 10L, LocalDateTime.of(2026, 6, 15, 0, 1));
        // 同桌其他人命中（targetSeat=2，当前用户在 seat 0）-> 占位冷却窗口与 totalGames，但不计入命中
        insertHandAndSession(3L, 103L, 0, userId, 10L, 2, null, LocalDateTime.of(2026, 6, 15, 1, 0));
        // 升级前历史数据（hand.policy_id 为空，回退 session.deal_policy_id）-> 计入命中
        insertHandAndSession(4L, 104L, 0, userId, null, null, 20L, LocalDateTime.of(2026, 6, 15, 2, 0));

        PolicyContext ctx = store.contextOf(userId, List.of(policy(10L, 3), policy(20L, 2)));
        assertThat(ctx.totalGames()).isEqualTo(4);
        assertThat(ctx.todayHits(10L)).isEqualTo(1);
        assertThat(ctx.todayHits(20L)).isEqualTo(1);
        // 最近 3 局为 hand 4 (20), hand 3 (未命中), hand 2 (10) -> 策略 10 命中 1 次；最近 2 局策略 20 命中 1 次
        assertThat(ctx.recentHits(10L)).isEqualTo(1);
        assertThat(ctx.recentHits(20L)).isEqualTo(1);
    }

    @Test
    @DisplayName("命中缓存后写入新局即时失效，扩大窗口或跨北京时间零点自动重载")
    void invalidatesOnRecordAndReloadsOnLargerWindowOrDateChange() {
        AtomicReference<Instant> clockRef = new AtomicReference<>(
                LocalDateTime.of(2026, 6, 15, 23, 50).atZone(BEIJING).toInstant());
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return BEIJING;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockRef.get();
            }
        };
        JdbcUserPolicyStatsStore store = new JdbcUserPolicyStatsStore(jdbc, mutableClock);
        long userId = 6001L;

        insertHandAndSession(1L, 201L, 0, userId, 30L, 0, 30L, LocalDateTime.of(2026, 6, 15, 23, 30));
        insertHandAndSession(2L, 202L, 0, userId, null, null, null, LocalDateTime.of(2026, 6, 15, 23, 40));

        // 首次加载（window=1 只看到 hand 2 未命中）
        PolicyContext initial = store.contextOf(userId, List.of(policy(30L, 1)));
        assertThat(initial.totalGames()).isEqualTo(2);
        assertThat(initial.recentHits(30L)).isZero();
        assertThat(initial.todayHits(30L)).isEqualTo(1);

        // 扩大冷却窗口到 2，必须重载从而看到 hand 1
        PolicyContext expanded = store.contextOf(userId, List.of(policy(30L, 2)));
        assertThat(expanded.recentHits(30L)).isEqualTo(1);

        // 写入第 3 局并调用 recordGame 失效缓存
        insertHandAndSession(3L, 203L, 0, userId, 30L, 0, 30L, LocalDateTime.of(2026, 6, 15, 23, 45));
        store.recordGame(userId, 30L);

        PolicyContext afterRecord = store.contextOf(userId, List.of(policy(30L, 3)));
        assertThat(afterRecord.totalGames()).isEqualTo(3);
        assertThat(afterRecord.todayHits(30L)).isEqualTo(2);
        assertThat(afterRecord.recentHits(30L)).isEqualTo(2);

        // 跨越北京时间 00:00（即使仍在缓存 TTL 内）自动重算当日命中为 0
        clockRef.set(LocalDateTime.of(2026, 6, 16, 0, 5).atZone(BEIJING).toInstant());
        PolicyContext nextDay = store.contextOf(userId, List.of(policy(30L, 3)));
        assertThat(nextDay.todayHits(30L)).isZero();
        assertThat(nextDay.recentHits(30L)).isEqualTo(2);
    }

    @Test
    @DisplayName("数据库查询异常时降级到内存统计")
    void fallsBackToInMemoryWhenJdbcFails() {
        JdbcTemplate broken = new JdbcTemplate() {
            @Override
            public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
                throw new IllegalStateException("db down");
            }
        };
        JdbcUserPolicyStatsStore store = new JdbcUserPolicyStatsStore(broken);
        store.recordGame(7001L, 99L);

        PolicyContext ctx = store.contextOf(7001L, List.of(policy(99L, 5)));
        assertThat(ctx.totalGames()).isEqualTo(1);
        assertThat(ctx.recentHits(99L)).isEqualTo(1);
        assertThat(ctx.todayHits(99L)).isEqualTo(1);
    }

    @Test
    @DisplayName("JdbcGameRepository 正确落库 game_hand.policy_id/policy_target_seat 与单座位 deal_policy_id")
    void jdbcGameRepositoryPersistsTargetSeatAndSessionPolicy() {
        DealPipeline pipeline = new DealPipeline(WinRateTable.empty());
        JdbcGameRepository repo = new JdbcGameRepository(jdbc, new SnowflakeIdGenerator(1, 1), pipeline);
        DealPolicy strongPolicy = new DealPolicy(88L, "target", "ddzz", DealPolicy.MODE_NO_SHUFFLE,
                "USER", "8002", 0.70, 0.90, 1.0, 6, 20, 1, 100, 1, true);
        DealResult deal = pipeline.deal(new DealRequest(
                900L, 1, CommitReveal.newServerSeed(), strongPolicy, 1, GameMode.NO_SHUFFLE));

        long handId = repo.saveHand(900L, 1, 5, deal, strongPolicy.id(), 1, new long[]{8001L, 8002L, 8003L});

        Map<String, Object> handRow = jdbc.queryForMap(
                "SELECT policy_id, policy_target_seat, game_mode FROM game_hand WHERE id = ?", handId);
        assertThat(((Number) handRow.get("policy_id")).longValue()).isEqualTo(88L);
        assertThat(((Number) handRow.get("policy_target_seat")).intValue()).isEqualTo(1);
        assertThat(handRow.get("game_mode")).isEqualTo("NO_SHUFFLE");

        List<Map<String, Object>> sessions = jdbc.queryForList(
                "SELECT seat_no, deal_policy_id, is_synthetic FROM game_session WHERE hand_id = ? ORDER BY seat_no",
                handId);
        assertThat(sessions).hasSize(3);
        assertThat(sessions.get(0).get("deal_policy_id")).isNull();
        assertThat(((Number) sessions.get(1).get("deal_policy_id")).longValue()).isEqualTo(88L);
        assertThat(sessions.get(2).get("deal_policy_id")).isNull();
        int expectedSynthetic = deal.swaps().isEmpty() ? 0 : 1;
        assertThat(sessions).allSatisfy(row ->
                assertThat(((Number) row.get("is_synthetic")).intValue()).isEqualTo(expectedSynthetic));
    }
}
