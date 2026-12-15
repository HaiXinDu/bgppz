package com.wz.boot.bot;

import com.wz.auth.repo.UserRepository;
import com.wz.baccarat.BaccaratService;
import com.wz.blackjack.BlackjackService;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.holdem.HoldemService;
import com.wz.lottery.LotteryService;
import com.wz.roulette.RouletteService;
import com.wz.score.CoinLedger;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameCodes;
import com.wz.score.game.GameConfig;
import com.wz.slot.SlotService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiPlayerSimulatorTest {

    @Test
    @DisplayName("AiPlayerConfig 能正确解析与规范化游戏列表与活跃度")
    void configNormalization() {
        assertThat(AiPlayerConfig.normalizeActivity("high")).isEqualTo("HIGH");
        assertThat(AiPlayerConfig.normalizeActivity("invalid")).isEqualTo("NORMAL");
        Set<String> parsed = AiPlayerConfig.parseGames("ddzz, slot, unknown_game, holdem");
        assertThat(parsed).containsExactly("ddzz", "slot", "holdem");
    }

    @Test
    @DisplayName("AiPlayerPoolService 能挑选不重复的伪装真人身份并响应牌桌伪装开关")
    void poolServiceDisguiseAndPersonaSelection() {
        UserRepository userRepo = mock(UserRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CoinLedger ledger = CoinLedger.noop();
        AiPlayerConfigRepository configRepo = mock(AiPlayerConfigRepository.class);
        AiPlayerProperties props = new AiPlayerProperties();

        List<UserRepository.UserRow> botRows = List.of(
                new UserRepository.UserRow(1001L, "ai_p01", "晚风拂柳", null, 3000, "PLAYER", null, "ACTIVE", true,
                        LocalDateTime.now(), null, null),
                new UserRepository.UserRow(1002L, "ai_p02", "清茶半盏", null, 2800, "PLAYER", null, "ACTIVE", true,
                        LocalDateTime.now(), null, null),
                new UserRepository.UserRow(1003L, "ai_p03", "阿杰爱打牌", null, 4200, "PLAYER", null, "ACTIVE", true,
                        LocalDateTime.now(), null, null)
        );
        when(userRepo.findBots()).thenReturn(botRows);
        when(userRepo.findByUsername(anyString())).thenReturn(Optional.of(botRows.get(0)));

        AiPlayerConfig enabledCfg = AiPlayerConfig.defaults();
        when(configRepo.get()).thenReturn(enabledCfg);

        AiPlayerPoolService pool = new AiPlayerPoolService(userRepo, jdbc, ledger, configRepo, props);
        pool.ensureInitialized();
        pool.syncOnlineRoster(enabledCfg);

        assertThat(pool.isTableDisguiseEnabled(GameCodes.DDZZ)).isTrue();
        assertThat(pool.isTableDisguiseEnabled(GameCodes.MAHJONG)).isTrue();
        assertThat(pool.onlineSnapshot()).hasSize(3);

        BotPersonaProvider.Persona p1 = pool.pickForTable(GameCodes.DDZZ, List.of()).orElseThrow();
        BotPersonaProvider.Persona p2 = pool.pickForTable(GameCodes.DDZZ, List.of(p1.nickname())).orElseThrow();
        assertThat(p1.nickname()).isNotEqualTo(p2.nickname());

        // 关闭牌桌伪装开关后返回 false
        when(configRepo.get()).thenReturn(new AiPlayerConfig(
                true, false, 12, "NORMAL", Set.copyOf(AiPlayerConfig.ALL_GAMES), "admin", LocalDateTime.now()));
        assertThat(pool.isTableDisguiseEnabled(GameCodes.DDZZ)).isFalse();
    }

    @Test
    @DisplayName("AiPlayerSimulator 一轮 burst 能驱动 6 款游戏完成真实下注/对局并累计统计")
    void burstSimulatesAllSixGames() {
        AiPlayerPoolService pool = mock(AiPlayerPoolService.class);
        AiPlayerConfigRepository configRepo = mock(AiPlayerConfigRepository.class);
        AiPlayerProperties props = new AiPlayerProperties();
        GameCatalogRepository catalog = mock(GameCatalogRepository.class);
        CoinLedger ledger = CoinLedger.noop();
        SlotService slotService = mock(SlotService.class);
        RouletteService rouletteService = mock(RouletteService.class);
        LotteryService lotteryService = mock(LotteryService.class);
        BaccaratService baccaratService = mock(BaccaratService.class);
        BlackjackService blackjackService = mock(BlackjackService.class);
        HoldemService holdemService = mock(HoldemService.class);

        AiPlayerConfig cfg = AiPlayerConfig.defaults();
        when(configRepo.get()).thenReturn(cfg);

        AiPlayerPoolService.BotAccount bot = new AiPlayerPoolService.BotAccount(
                2001L, "ai_p01", "晚风拂柳", "NORMAL", AiPlayerConfig.ALL_GAMES, true);
        when(pool.pickOnlineBot(anyString())).thenReturn(Optional.of(bot));
        when(pool.ensureBotFunds(anyLong(), anyInt())).thenReturn(4000);

        for (String code : AiPlayerConfig.ALL_GAMES) {
            GameConfig gc = new GameConfig(code, code, "ARCADE", "/", "", true, false, 10, 1000, 100_000, 1, null);
            when(catalog.findByCode(code)).thenReturn(Optional.of(gc));
            when(catalog.requireConfig(code)).thenReturn(gc);
        }

        // Roulette BETTING state
        RouletteService.RoundView roundView = new RouletteService.RoundView(
                "1", "202612150001", "BETTING", 1000L, 60_000L, 68_000L, 76_000L, null,
                "commit", null, null, null, null, 0, 0, 0, 0);
        when(rouletteService.currentState()).thenReturn(new RouletteService.RouletteStateView(
                "roulette", "幸运轮盘", true, 10, 1000, 100_000, null,
                45, 8, 8, List.of(10, 50), List.of(0, 32, 15), System.currentTimeMillis(),
                roundView, java.util.Map.of(), List.of()));

        // Lottery OPEN issue
        LotteryService.IssueView issueView = new LotteryService.IssueView(
                "1", "20261215001", "OPEN", 1000L, 60_000L, 75_000L, null,
                "", "", "", "", "commit", null,
                List.of(), null, 0, 0, 0, 0);
        when(lotteryService.config()).thenReturn(new LotteryService.LotteryConfigView(
                "lottery", "幸运双色球", true, 10, 10, 1000, 100_000,
                300, 15, System.currentTimeMillis(), List.of(), issueView));

        // Blackjack: start -> PLAYING (total 18) -> stand -> SETTLED
        when(blackjackService.activeHand(2001L)).thenReturn(Optional.empty());
        BlackjackService.HandView bjPlaying = new BlackjackService.HandView(
                "501", "", "PLAYING", 50, false, List.of("SA", "H7"), 18, true,
                List.of("D6", "BACK"), 6, null, 0, -50, 3950, true, true, false,
                "commit", null, LocalDateTime.now(), null);
        BlackjackService.HandView bjSettled = new BlackjackService.HandView(
                "501", "", "SETTLED", 50, false, List.of("SA", "H7"), 18, true,
                List.of("D6", "DT", "H8"), 24, "WIN", 100, 50, 4050, false, false, false,
                "commit", "seed", LocalDateTime.now(), LocalDateTime.now());
        when(blackjackService.start(anyLong(), anyInt(), anyString())).thenReturn(bjPlaying);
        when(blackjackService.stand(2001L, 501L)).thenReturn(bjSettled);

        // Holdem: start -> PREFLOP -> check/bet -> SETTLED
        when(holdemService.activeHand(2001L)).thenReturn(Optional.empty());
        HoldemService.HandView hdPlaying = new HoldemService.HandView(
                "601", "", "PLAYING", "PREFLOP", "翻牌前", 50, 50, 100,
                List.of("SA", "HK"), List.of("BACK", "BACK"), List.of(),
                null, null, null, null, List.of(), List.of(), "", 0, -50, 3950,
                true, true, true, true, "commit", null, LocalDateTime.now(), null);
        HoldemService.HandView hdSettled = new HoldemService.HandView(
                "601", "", "SETTLED", "SHOWDOWN", "摊牌", 50, 50, 100,
                List.of("SA", "HK"), List.of("D2", "C7"), List.of("S3", "H9", "CA", "D5", "S8"),
                "ONE_PAIR", "一对", "HIGH_CARD", "高牌", List.of(), List.of(), "WIN", 95, 45, 4045,
                false, false, false, false, "commit", "seed", LocalDateTime.now(), LocalDateTime.now());
        when(holdemService.start(anyLong(), anyInt(), anyString())).thenReturn(hdPlaying);
        when(holdemService.check(2001L, 601L)).thenReturn(hdSettled);
        when(holdemService.bet(anyLong(), anyLong(), anyInt())).thenReturn(hdSettled);

        AiPlayerSimulator simulator = new AiPlayerSimulator(
                pool, configRepo, props, catalog, ledger,
                slotService, rouletteService, lotteryService, baccaratService, blackjackService, holdemService, null);

        AiPlayerSimulator.BurstResult result = simulator.runBurst();

        assertThat(result.executedActions()).isEqualTo(6);
        assertThat(result.byGame()).containsOnlyKeys(
                GameCodes.SLOT, GameCodes.ROULETTE, GameCodes.LOTTERY,
                GameCodes.BLACKJACK, GameCodes.BACCARAT, GameCodes.HOLDEM);
        verify(slotService, atLeastOnce()).spin(anyLong(), anyInt(), anyString());
        verify(baccaratService, atLeastOnce()).deal(anyLong(), anyList(), anyString());
        verify(rouletteService, atLeastOnce()).placeBet(anyLong(), anyString(), any(), anyInt(), anyString());
        verify(lotteryService, atLeastOnce()).buyTicket(anyLong(), anyList(), anyInt(), anyInt(), anyString());
        verify(blackjackService, atLeastOnce()).start(anyLong(), anyInt(), anyString());
        verify(holdemService, atLeastOnce()).start(anyLong(), anyInt(), anyString());
    }
}
