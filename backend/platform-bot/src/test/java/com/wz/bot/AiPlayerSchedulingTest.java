package com.wz.bot;

import com.wz.auth.repo.UserRepository;
import com.wz.baccarat.BaccaratService;
import com.wz.blackjack.BlackjackService;
import com.wz.holdem.HoldemService;
import com.wz.lottery.LotteryService;
import com.wz.roulette.RouletteService;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import com.wz.slot.SlotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisKeyCommands;
import org.springframework.data.redis.connection.RedisZSetCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiPlayerSchedulingTest {
    private final AiPlayerProperties properties = new AiPlayerProperties();
    private final AiPlayerConfigRepository configs = mock(AiPlayerConfigRepository.class);
    private final GameCatalogRepository catalog = mock(GameCatalogRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SlotService slots = mock(SlotService.class);
    private final BlackjackService blackjack = mock(BlackjackService.class);
    private final HoldemService holdem = mock(HoldemService.class);
    private final LotteryService lottery = mock(LotteryService.class);
    private final RouletteService roulette = mock(RouletteService.class);
    private AiPlayerPoolService pool;
    private AiPlayerSimulator simulator;

    @BeforeEach
    void setUp() {
        UserRepository users = mock(UserRepository.class);
        var bots = LongStream.rangeClosed(1, 16)
                .mapToObj(id -> new UserRepository.UserRow(id, "bot" + id, "测试" + id, null, 5000,
                        "PLAYER", null, "ACTIVE", true, LocalDateTime.now(), null, null))
                .toList();
        when(users.findBots()).thenReturn(bots);
        when(users.findByUsername(anyString())).thenReturn(Optional.of(bots.getFirst()));
        for (String game : AiPlayerConfig.ALL_GAMES) {
            GameConfig config = new GameConfig(game, game, "CARD", "/", "", true, false, 10, 500, 1000, 1, null);
            when(catalog.findByCode(game)).thenReturn(Optional.of(config));
            when(catalog.requireConfig(game)).thenReturn(config);
        }
        pool = new AiPlayerPoolService(users, jdbc, CoinLedger.noop(), configs, properties);
        simulator = createSimulator(null);
    }

    private AiPlayerSimulator createSimulator(StringRedisTemplate redis) {
        return new AiPlayerSimulator(pool, configs, properties, catalog, CoinLedger.noop(), slots, roulette,
                lottery, mock(BaccaratService.class), blackjack, holdem, redis);
    }

    private AiPlayerConfig configure(int count, String... games) {
        AiPlayerConfig config = new AiPlayerConfig(true, true, count, "HIGH", Set.of(games),
                "test", LocalDateTime.now());
        when(configs.get()).thenReturn(config);
        return config;
    }

    @Test
    void coversGamesWithoutChurnAndRotatesPlayersWithinGame() {
        var config = configure(12, AiPlayerConfig.ALL_GAMES.toArray(String[]::new));
        pool.syncOnlineRoster(config, 1000L);
        var first = pool.onlineSnapshot();
        assertThat(first).hasSize(12);
        for (String game : config.enabledGames()) {
            assertThat(pool.onlineBotsForGame(game)).hasSizeBetween(1, 2);
        }
        for (int i = 1; i <= 20; i++) {
            pool.syncOnlineRoster(config, 1000L + i * 3000L);
            assertThat(pool.onlineSnapshot()).isEqualTo(first);
        }
        pool.syncOnlineRoster(configure(4, GameCodes.SLOT), 70_000L);
        Set<Long> cycle = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            cycle.add(pool.pickOnlineBot(GameCodes.SLOT).orElseThrow().userId());
        }
        assertThat(cycle).hasSize(4);
        assertThat(pool.pickOnlineBot(GameCodes.HOLDEM)).isEmpty();
        assertThat(pool.pickOnlineBot(GameCodes.SLOT, cycle)).isEmpty();
        long inactive = cycle.iterator().next();
        pool.toggleBotActive(inactive, false);
        pool.syncOnlineRoster(configure(16, GameCodes.SLOT));
        assertThat(pool.onlineSnapshot()).hasSize(15).doesNotContainKey(inactive);
    }

    @Test
    void pendingHandSurvivesRotationPauseAndRebalanceButNotAForcedBet() {
        var config = configure(1, GameCodes.HOLDEM);
        var playing = mock(HoldemService.HandView.class);
        var settled = mock(HoldemService.HandView.class);
        when(playing.status()).thenReturn("PLAYING");
        when(playing.handId()).thenReturn("78");
        when(playing.playerHandRank()).thenReturn("STRAIGHT_FLUSH");
        when(playing.anteAmount()).thenReturn(10);
        when(playing.canCheck()).thenReturn(true);
        when(settled.status()).thenReturn("SETTLED");
        when(holdem.start(anyLong(), anyInt(), anyString())).thenReturn(playing);

        simulator.scheduledTick();
        long userId = pool.onlineSnapshot().keySet().iterator().next();
        assertThat(pool.pendingHandsSnapshot()).containsEntry(userId, GameCodes.HOLDEM);
        assertThat(simulator.simulatedRoundsByGame().get(GameCodes.HOLDEM)).isZero();
        verify(holdem, never()).check(anyLong(), anyLong());

        pool.syncOnlineRoster(config, System.currentTimeMillis() + 500_000L);
        assertThat(pool.onlineSnapshot()).containsOnlyKeys(userId);
        pool.syncOnlineRoster(configure(16, GameCodes.SLOT));
        assertThat(pool.onlineSnapshot()).doesNotContainKey(userId);
        pool.rebalanceAndTopup(configure(1, GameCodes.HOLDEM));
        assertThat(pool.onlineSnapshot()).containsOnlyKeys(userId);

        when(holdem.activeHand(userId)).thenReturn(Optional.of(playing));
        when(holdem.check(userId, 78)).thenReturn(settled);
        simulator.scheduledTick();
        verify(holdem, times(1)).start(anyLong(), anyInt(), anyString());
        verify(holdem, never()).bet(anyLong(), anyLong(), anyInt());
        assertThat(pool.pendingHandsSnapshot()).isEmpty();
        assertThat(simulator.simulatedRoundsByGame().get(GameCodes.HOLDEM)).isOne();
        assertThat(simulator.botActivitiesSnapshot().get(userId).roundsPlayed()).isOne();
    }

    @Test
    void oldAccountsWithTwoPendingGamesResumeOneAtATimeAndKeepTheirPlace() {
        pool.ensureInitialized();
        pool.trackHand(1L, GameCodes.BLACKJACK, true);
        pool.trackHand(1L, GameCodes.HOLDEM, true);
        pool.syncOnlineRoster(configure(1, GameCodes.HOLDEM));
        assertThat(pool.pendingHandCount()).isEqualTo(2);
        assertThat(pool.pendingHandsSnapshot()).containsEntry(1L, GameCodes.HOLDEM);
        pool.trackHand(2L, GameCodes.BLACKJACK, true);
        var both = configure(1, GameCodes.BLACKJACK, GameCodes.HOLDEM);
        for (int i = 0; i < 15; i++) {
            pool.syncOnlineRoster(both);
            assertThat(pool.onlineSnapshot()).containsOnlyKeys(1L);
            assertThat(pool.pickOnlineBot(GameCodes.HOLDEM)).isPresent();
            assertThat(pool.pickOnlineBot(GameCodes.BLACKJACK)).isEmpty();
        }
        pool.trackHand(1L, GameCodes.HOLDEM, false);
        assertThat(pool.pickOnlineBot(GameCodes.HOLDEM)).isEmpty();
        pool.syncOnlineRoster(both);
        assertThat(pool.pickOnlineBot(GameCodes.BLACKJACK).orElseThrow().userId()).isEqualTo(1L);
        pool.trackHand(1L, GameCodes.BLACKJACK, false);
        pool.syncOnlineRoster(both);
        assertThat(pool.pendingHandsSnapshot()).containsOnlyKeys(2L);
        assertThat(pool.onlineSnapshot()).containsOnlyKeys(2L);
    }

    @Test
    void holdemDistinguishesSharedRoyalFlushFromPrivateWinningCards() {
        configure(1, GameCodes.HOLDEM);
        var river = mock(HoldemService.HandView.class);
        var done = mock(HoldemService.HandView.class);
        when(river.handId()).thenReturn("502");
        when(river.status()).thenReturn("PLAYING");
        when(river.street()).thenReturn("RIVER");
        when(river.anteAmount()).thenReturn(10);
        when(river.canCheck()).thenReturn(true);
        when(river.canBet1x()).thenReturn(true);
        when(river.canBet2x()).thenReturn(true);
        when(river.playerCards()).thenReturn(List.of("D3", "H4"));
        when(river.communityCards()).thenReturn(List.of("S10", "SJ", "SQ", "SK", "SA"));
        when(done.status()).thenReturn("SETTLED");
        when(holdem.activeHand(anyLong())).thenReturn(Optional.of(river));
        when(holdem.check(anyLong(), eq(502L))).thenReturn(done);
        when(holdem.bet(anyLong(), anyLong(), anyInt())).thenReturn(done);
        assertThat(simulator.runBurst().executedActions()).isOne();
        verify(holdem).check(anyLong(), eq(502L));
        verify(holdem, never()).bet(anyLong(), anyLong(), anyInt());

        when(river.handId()).thenReturn("503");
        when(river.playerCards()).thenReturn(List.of("SK", "SA"));
        when(river.communityCards()).thenReturn(List.of("S10", "SJ", "SQ", "H4", "D3"));
        assertThat(simulator.runBurst().executedActions()).isOne();
        verify(holdem).bet(anyLong(), eq(503L), eq(2));
        verify(river, never()).dealerCards();
        verify(river, never()).serverSeed();
    }

    @Test
    void restartRestoresOnlyAiHandsAndContinuesBlackjackBeforeOpeningNewHands() throws Exception {
        doAnswer(invocation -> {
            RowCallbackHandler callback = invocation.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getLong("user_id")).thenReturn(11L, 999L);
            when(rs.getString("game_code")).thenReturn(GameCodes.BLACKJACK);
            callback.processRow(rs);
            callback.processRow(rs);
            return null;
        }).when(jdbc).query(contains("JOIN blackjack_hand"), any(RowCallbackHandler.class));
        var playing = mock(BlackjackService.HandView.class);
        var settled = mock(BlackjackService.HandView.class);
        when(playing.handId()).thenReturn("101");
        when(playing.status()).thenReturn("PLAYING");
        when(playing.playerTotal()).thenReturn(19);
        when(playing.canStand()).thenReturn(true);
        when(settled.status()).thenReturn("SETTLED");
        when(blackjack.activeHand(11L)).thenReturn(Optional.of(playing));
        when(blackjack.stand(11L, 101L)).thenReturn(settled);

        pool.ensureInitialized();
        assertThat(pool.pendingHandsSnapshot()).isEqualTo(Map.of(11L, GameCodes.BLACKJACK));
        configure(1, GameCodes.BLACKJACK);
        var result = simulator.runBurst();
        assertThat(result.executedActions()).isEqualTo(1);
        assertThat(pool.pendingHandsSnapshot()).isEmpty();
        verify(blackjack, never()).start(anyLong(), anyInt(), anyString());
        verify(blackjack).stand(11L, 101L);
    }

    @Test
    void burstAndSchedulerDoNotOverlapOrRepeatAnAccountInOneTick() throws Exception {
        configure(1, GameCodes.SLOT);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        when(slots.spin(anyLong(), anyInt(), anyString())).thenAnswer(call -> {
            started.countDown();
            if (!resume.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("模拟操作未恢复");
            }
            return null;
        });
        var tick = CompletableFuture.runAsync(simulator::scheduledTick);
        try {
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            var busy = simulator.runBurst();
            assertThat(busy.status()).isEqualTo("BUSY");
            assertThat(busy.executedActions()).isZero();
        } finally {
            resume.countDown();
        }
        tick.get(10, TimeUnit.SECONDS);
        verify(slots).spin(anyLong(), anyInt(), anyString());
        assertThat(simulator.runBurst().executedActions()).isOne();
    }

    @Test
    void closedGamesAndPausedSettingsDoNotScheduleOrMisreportRounds() {
        configure(3, GameCodes.SLOT, GameCodes.ROULETTE, GameCodes.DDZZ);
        when(catalog.findByCode(GameCodes.SLOT)).thenReturn(Optional.empty());
        when(roulette.currentState()).thenReturn(mock(RouletteService.RouletteStateView.class));
        var result = simulator.runBurst();
        assertThat(result.skippedByGame()).containsEntry(GameCodes.SLOT, "UNAVAILABLE")
                .containsEntry(GameCodes.ROULETTE, "NOT_READY");
        assertThat(result.executedActions()).isZero();
        assertThat(pool.onlineBotsForGame(GameCodes.SLOT)).isEmpty();
        configure(2, GameCodes.DDZZ);
        assertThat(simulator.runBurst().status()).isEqualTo("TABLES_ONLY");
        configure(0, GameCodes.SLOT);
        assertThat(simulator.runBurst().status()).isEqualTo("PAUSED");
        assertThat(pool.onlineSnapshot()).isEmpty();
        assertThat(pool.pickForTable(GameCodes.SLOT, List.of())).isEmpty();
        verifyNoInteractions(slots);
    }

    @Test
    void lotteryRespectsMinimumStepAndIssueLimit() {
        configure(1, GameCodes.LOTTERY);
        var issue = mock(LotteryService.IssueView.class);
        when(issue.status()).thenReturn("OPEN");
        when(issue.issueNo()).thenReturn("test-1");
        when(lottery.config()).thenReturn(new LotteryService.LotteryConfigView(
                "lottery", "双色球", true, 10, 51, 60, 100_000, 300, 15, 0L, List.of(), issue));
        for (int i = 0; i < 18; i++) {
            assertThat(simulator.runBurst().executedActions()).isOne();
        }
        assertThat(simulator.runBurst().skippedByGame()).containsEntry(GameCodes.LOTTERY, "LIMIT");
        verify(lottery, times(18)).buyTicket(anyLong(), anyList(), anyInt(), eq(6), anyString());
        when(issue.issueNo()).thenReturn("test-2");
        assertThat(simulator.runBurst().executedActions()).isOne();
    }

    @Test
    void redisPresenceRetractsOldAssignmentOnGameChangeAndPause() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        RedisConnection connection = mock(RedisConnection.class);
        RedisZSetCommands sorted = mock(RedisZSetCommands.class);
        when(connection.zSetCommands()).thenReturn(sorted);
        when(connection.keyCommands()).thenReturn(mock(RedisKeyCommands.class));
        when(redis.executePipelined(any(RedisCallback.class))).thenAnswer(call -> {
            RedisCallback<?> operations = call.getArgument(0);
            operations.doInRedis(connection);
            return List.of();
        });
        var live = createSimulator(redis);
        live.syncRoster(configure(1, GameCodes.SLOT));
        byte[] member = pool.onlineSnapshot().keySet().iterator().next().toString().getBytes(StandardCharsets.UTF_8);
        byte[] key = "wz:presence:slot".getBytes(StandardCharsets.UTF_8);
        verify(sorted).zAdd(eq(key), anyDouble(), eq(member));
        live.syncRoster(configure(1, GameCodes.HOLDEM));
        verify(sorted).zRem(key, member);
        byte[] nextMember = pool.onlineSnapshot().keySet().iterator().next().toString().getBytes(StandardCharsets.UTF_8);
        live.syncRoster(configure(0, GameCodes.HOLDEM));
        verify(sorted).zRem("wz:presence:holdem".getBytes(StandardCharsets.UTF_8), nextMember);
    }
}
