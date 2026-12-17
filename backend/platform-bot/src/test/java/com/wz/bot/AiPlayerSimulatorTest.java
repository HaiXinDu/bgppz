package com.wz.bot;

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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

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
    @DisplayName("AiPlayerWalletManager 强制执行每日与总额度限制，跨日刷新每日额度")
    void walletQuotaEnforcesDailyAndTotalLimits() {
        Map<Long, Integer> balances = new HashMap<>();
        balances.put(3001L, 0);
        CoinLedger ledger = new CoinLedger() {
            @Override public int balanceOf(long userId) { return balances.getOrDefault(userId, 0); }
            @Override public void ensureBalance(long userId, int amount) {}
            @Override public void chargeEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {}
            @Override public void refundEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {}
            @Override public void settle(long userId, long handId, int delta) {}
            @Override public int recharge(long userId, long orderId, int coin, String remark) { return 0; }
            @Override public int adjust(long userId, int delta, String operator, String remark) { return 0; }
            @Override public int grantInitial(long userId) { return 0; }
            @Override public List<Entry> recent(long userId, int limit) { return List.of(); }
            @Override public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
                int next = balances.getOrDefault(userId, 0) + amount;
                balances.put(userId, next);
                return next;
            }
        };

        AiPlayerProperties props = new AiPlayerProperties();
        props.setMinBotBalance(200);
        props.setTopupTargetBalance(1000);
        props.setDailyWalletQuota(1000);
        props.setTotalWalletQuota(1500);

        AtomicReference<LocalDate> clock = new AtomicReference<>(LocalDate.of(2026, 12, 16));
        AiPlayerWalletManager wallet = new AiPlayerWalletManager(ledger, props) {
            @Override protected LocalDate today() { return clock.get(); }
        };

        // 当日首次补币消耗满 1000 日额度
        OptionalInt first = wallet.tryEnsureFunds(3001L, 100);
        assertThat(first).isPresent();
        assertThat(first.getAsInt()).isEqualTo(1000);
        assertThat(wallet.remainingDailyQuota(3001L)).isZero();

        // 余额花光后当日无法再补币，触发切换账号信号
        balances.put(3001L, 0);
        assertThat(wallet.tryEnsureFunds(3001L, 100)).isEmpty();
        assertThat(wallet.canPlay(3001L, 100)).isFalse();

        // 次日日额度刷新，但总额度仅剩 500
        clock.set(LocalDate.of(2026, 12, 17));
        assertThat(wallet.remainingDailyQuota(3001L)).isEqualTo(1000);
        assertThat(wallet.remainingTotalQuota(3001L)).isEqualTo(500);
        OptionalInt nextDay = wallet.tryEnsureFunds(3001L, 100);
        assertThat(nextDay).isPresent();
        assertThat(nextDay.getAsInt()).isEqualTo(500);

        // 总额度也耗尽后彻底拒绝补币
        balances.put(3001L, 0);
        assertThat(wallet.tryEnsureFunds(3001L, 100)).isEmpty();
    }

    @Test
    @DisplayName("AiPlayerPoolService 能挑选不重复的伪装真人身份并在余额耗尽时自动切换账号")
    void poolServiceDisguiseAndAutoSwitchAccount() {
        UserRepository userRepo = mock(UserRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Map<Long, Integer> balances = new HashMap<>();
        balances.put(1001L, 0);     // 已无余额
        balances.put(1002L, 2800);  // 余额充足
        balances.put(1003L, 4200);
        CoinLedger ledger = new CoinLedger() {
            @Override public int balanceOf(long userId) { return balances.getOrDefault(userId, 0); }
            @Override public void ensureBalance(long userId, int amount) {}
            @Override public void chargeEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {}
            @Override public void refundEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {}
            @Override public void settle(long userId, long handId, int delta) {}
            @Override public int recharge(long userId, long orderId, int coin, String remark) { return 0; }
            @Override public int adjust(long userId, int delta, String operator, String remark) { return 0; }
            @Override public int grantInitial(long userId) { return 0; }
            @Override public List<Entry> recent(long userId, int limit) { return List.of(); }
            @Override public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
                int next = balances.getOrDefault(userId, 0) + amount;
                balances.put(userId, next);
                return next;
            }
        };
        AiPlayerConfigRepository configRepo = mock(AiPlayerConfigRepository.class);
        AiPlayerProperties props = new AiPlayerProperties();
        props.setDailyWalletQuota(0); // 禁止补币，测试余额不足直接切号

        List<UserRepository.UserRow> botRows = List.of(
                new UserRepository.UserRow(1001L, "ai_p01", "晚风拂柳", null, 0, "PLAYER", null, "ACTIVE", true,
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

        BotPersonaProvider.Persona p1 = pool.pickForTable(GameCodes.DDZZ, List.of()).orElseThrow();
        BotPersonaProvider.Persona p2 = pool.pickForTable(GameCodes.DDZZ, List.of(p1.nickname())).orElseThrow();
        assertThat(p1.nickname()).isNotEqualTo(p2.nickname());

        // 1001 无余额且无额度，触发自动切换至其他有余额的 AI 账号
        assertThat(pool.tryEnsureBotFunds(1001L, 100)).isEmpty();
        Optional<AiPlayerPoolService.BotAccount> switched = pool.switchExhaustedAccount(1001L, GameCodes.SLOT, 100);
        assertThat(switched).isPresent();
        assertThat(switched.get().userId()).isNotEqualTo(1001L);
        assertThat(pool.onlineSnapshot()).doesNotContainKey(1001L);

        // 关闭牌桌伪装开关后返回 false
        when(configRepo.get()).thenReturn(new AiPlayerConfig(
                true, false, 12, "NORMAL", Set.copyOf(AiPlayerConfig.ALL_GAMES), "admin", LocalDateTime.now()));
        assertThat(pool.isTableDisguiseEnabled(GameCodes.DDZZ)).isFalse();
    }

    @Test
    @DisplayName("AiPlayerSimulator 一轮 burst 能驱动全部 8 款游戏（含斗地主/麻将零和 AI 互打）并累计统计")
    void burstSimulatesAllEightGames() {
        AiPlayerPoolService pool = mock(AiPlayerPoolService.class);
        AiPlayerConfigRepository configRepo = mock(AiPlayerConfigRepository.class);
        AiPlayerProperties props = new AiPlayerProperties();
        GameCatalogRepository catalog = mock(GameCatalogRepository.class);

        Map<Long, Integer> balances = new HashMap<>();
        balances.put(2001L, 4000);
        balances.put(2002L, 4000);
        balances.put(2003L, 4000);
        balances.put(2004L, 4000);
        CoinLedger ledger = new CoinLedger() {
            @Override public int balanceOf(long userId) { return balances.getOrDefault(userId, 0); }
            @Override public void ensureBalance(long userId, int amount) {}
            @Override public void chargeEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {}
            @Override public void refundEntries(long tableId, int roundNo, int amount, java.util.Collection<Long> userIds) {}
            @Override public void settle(long userId, long handId, int delta) {}
            @Override public int recharge(long userId, long orderId, int coin, String remark) { return 0; }
            @Override public int adjust(long userId, int delta, String operator, String remark) { return 0; }
            @Override public int grantInitial(long userId) { return 0; }
            @Override public List<Entry> recent(long userId, int limit) { return List.of(); }
            @Override public int debit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
                int next = balances.getOrDefault(userId, 0) - amount;
                balances.put(userId, next);
                return next;
            }
            @Override public int credit(long userId, int amount, String gameCode, String bizId, String source, String remark) {
                int next = balances.getOrDefault(userId, 0) + amount;
                balances.put(userId, next);
                return next;
            }
        };

        SlotService slotService = mock(SlotService.class);
        RouletteService rouletteService = mock(RouletteService.class);
        LotteryService lotteryService = mock(LotteryService.class);
        BaccaratService baccaratService = mock(BaccaratService.class);
        BlackjackService blackjackService = mock(BlackjackService.class);
        HoldemService holdemService = mock(HoldemService.class);

        AiPlayerConfig cfg = AiPlayerConfig.defaults();
        when(configRepo.get()).thenReturn(cfg);

        List<AiPlayerPoolService.BotAccount> bots = List.of(
                new AiPlayerPoolService.BotAccount(2001L, "ai_p01", "晚风拂柳", "NORMAL", AiPlayerConfig.ALL_GAMES, true),
                new AiPlayerPoolService.BotAccount(2002L, "ai_p02", "阿杰爱打牌", "BOLD", AiPlayerConfig.ALL_GAMES, true),
                new AiPlayerPoolService.BotAccount(2003L, "ai_p03", "橘子汽水", "CONSERVATIVE", AiPlayerConfig.ALL_GAMES, true),
                new AiPlayerPoolService.BotAccount(2004L, "ai_p04", "老陈头", "NORMAL", AiPlayerConfig.ALL_GAMES, true)
        );
        when(pool.pickOnlineBot(anyString())).thenReturn(Optional.of(bots.get(0)));
        when(pool.pickOnlineBots(anyString(), anyInt())).thenReturn(bots);
        when(pool.tryEnsureBotFunds(anyLong(), anyInt())).thenReturn(OptionalInt.of(4000));

        for (String code : AiPlayerConfig.ALL_GAMES) {
            GameConfig gc = new GameConfig(code, code, "ARCADE", "/", "", true, false, 10, 1000, 100_000, 1, null);
            when(catalog.findByCode(code)).thenReturn(Optional.of(gc));
            when(catalog.requireConfig(code)).thenReturn(gc);
        }

        RouletteService.RoundView roundView = new RouletteService.RoundView(
                "1", "202612150001", "BETTING", 1000L, 60_000L, 68_000L, 76_000L, null,
                "commit", null, null, null, null, 0, 0, 0, 0);
        when(rouletteService.currentState()).thenReturn(new RouletteService.RouletteStateView(
                "roulette", "幸运轮盘", true, 10, 1000, 100_000, null,
                45, 8, 8, List.of(10, 50), List.of(0, 32, 15), System.currentTimeMillis(),
                roundView, java.util.Map.of(), List.of()));

        LotteryService.IssueView issueView = new LotteryService.IssueView(
                "1", "20261215001", "OPEN", 1000L, 60_000L, 75_000L, null,
                "", "", "", "", "commit", null,
                List.of(), null, 0, 0, 0, 0);
        when(lotteryService.config()).thenReturn(new LotteryService.LotteryConfigView(
                "lottery", "幸运双色球", true, 10, 10, 1000, 100_000,
                300, 15, System.currentTimeMillis(), List.of(), issueView));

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

        assertThat(result.executedActions()).isEqualTo(8);
        assertThat(result.byGame()).containsOnlyKeys(
                GameCodes.SLOT, GameCodes.ROULETTE, GameCodes.LOTTERY,
                GameCodes.BLACKJACK, GameCodes.BACCARAT, GameCodes.HOLDEM,
                GameCodes.DDZZ, GameCodes.MAHJONG);
        // 斗地主与麻将 AI 互打必须严格零和，总余额保持 16000 不变
        int totalBalance = balances.values().stream().mapToInt(Integer::intValue).sum();
        assertThat(totalBalance).isEqualTo(16_000);
        assertThat(simulator.simulatedRoundsByGame().get(GameCodes.DDZZ)).isEqualTo(1L);
        assertThat(simulator.simulatedRoundsByGame().get(GameCodes.MAHJONG)).isEqualTo(1L);

        verify(slotService, atLeastOnce()).spin(anyLong(), anyInt(), anyString());
        verify(baccaratService, atLeastOnce()).deal(anyLong(), anyList(), anyString());
        verify(rouletteService, atLeastOnce()).placeBet(anyLong(), anyString(), any(), anyInt(), anyString());
        verify(lotteryService, atLeastOnce()).buyTicket(anyLong(), anyList(), anyInt(), anyInt(), anyString());
        verify(blackjackService, atLeastOnce()).start(anyLong(), anyInt(), anyString());
        verify(holdemService, atLeastOnce()).start(anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("德州 AI 区分起手牌质量与公共牌公对陷阱，免费过牌绝不弃牌")
    void holdemDecisionHandlesPreflopBoardPairAndFreeCheck() {
        AiPlayerSimulator simulator = new AiPlayerSimulator(
                mock(AiPlayerPoolService.class), mock(AiPlayerConfigRepository.class), new AiPlayerProperties(),
                mock(GameCatalogRepository.class), CoinLedger.noop(),
                mock(SlotService.class), mock(RouletteService.class), mock(LotteryService.class),
                mock(BaccaratService.class), mock(BlackjackService.class), mock(HoldemService.class), null);

        // 翻前 AA 积极价值加注 2x
        HoldemService.HandView aaPreflop = holdemView("PREFLOP", List.of("SA", "HA"), List.of(), null);
        assertThat(simulator.decideHoldemAction("NORMAL", aaPreflop, 1000, 10)).isEqualTo("BET2");

        // 翻前 72o 绝不瞎加注，选择免费过牌
        HoldemService.HandView trashPreflop = holdemView("PREFLOP", List.of("S7", "H2"), List.of(), null);
        assertThat(simulator.decideHoldemAction("BOLD", trashPreflop, 1000, 0)).isEqualTo("CHECK");

        // 翻后公共牌公对 9-9，自己 7-2 根本未击中，不应被误判为强成牌去价值加注，也不应免费过牌时弃牌
        HoldemService.HandView boardPair = holdemView("TURN", List.of("S7", "C2"),
                List.of("HK", "D9", "S9", "H4"), "ONE_PAIR");
        assertThat(simulator.decideHoldemAction("NORMAL", boardPair, 1000, 0)).isEqualTo("CHECK");

        // 翻后顶两对（A-K 在 A-K-5 翻牌面）果断价值下注
        HoldemService.HandView topTwoPair = holdemView("FLOP", List.of("SA", "HK"),
                List.of("DA", "CK", "S5"), "TWO_PAIR");
        assertThat(simulator.decideHoldemAction("NORMAL", topTwoPair, 1000, 10)).isIn("BET1", "BET2");

        // 河牌高牌但可免费过牌：任意随机数都不弃牌
        HoldemService.HandView riverAir = holdemView("RIVER", List.of("S7", "C2"),
                List.of("HK", "DQ", "S9", "H4", "DJ"), "HIGH_CARD");
        for (int roll = 0; roll < 100; roll += 5) {
            assertThat(simulator.decideHoldemAction("CONSERVATIVE", riverAir, 1000, roll)).isEqualTo("CHECK");
        }
    }

    private static HoldemService.HandView holdemView(String street, List<String> hole,
                                                     List<String> board, String rank) {
        return new HoldemService.HandView(
                "701", "", "PLAYING", street, street, 50, 50, 100,
                hole, List.of("BACK", "BACK"), board,
                rank, rank, null, null, List.of(), List.of(), "", 0, -50, 950,
                true, true, true, true, "commit", null, LocalDateTime.now(), null);
    }
}
