package com.wz.boot;

import com.wz.auth.repo.UserRepository;
import com.wz.bot.AiPlayerConfig;
import com.wz.bot.AiPlayerConfigRepository;
import com.wz.bot.AiPlayerPoolService;
import com.wz.bot.AiPlayerSimulator;
import com.wz.common.bot.BotPersonaProvider;
import com.wz.score.CoinService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "platform.ai-players.scheduler-enabled=false")
class AiPlayerFlowTest {

    @Autowired
    private AiPlayerPoolService poolService;

    @Autowired
    private AiPlayerConfigRepository configRepository;

    @Autowired
    private AiPlayerSimulator simulator;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CoinService coinService;

    @Test
    @DisplayName("AI 玩家池自动初始化真实感账号，不可登录，可为牌桌提供伪装身份并模拟游玩多款游戏")
    void aiPlayerPoolAndBurstSimulationFlow() {
        poolService.ensureInitialized();
        List<AiPlayerPoolService.BotAccount> bots = poolService.allBots();
        assertThat(bots.size()).isGreaterThanOrEqualTo(32);

        // AI 账号均标记 is_bot=1 且没有密码哈希，无法被人类登录
        AiPlayerPoolService.BotAccount sample = bots.get(0);
        UserRepository.UserRow row = userRepository.findById(sample.userId()).orElseThrow();
        assertThat(row.bot()).isTrue();
        assertThat(row.passwordHash()).isNull();
        assertThat(row.nickname()).doesNotContain("机器人");
        assertThat(coinService.balanceOf(sample.userId())).isGreaterThan(0);

        // 确保配置开启并同步在线队列
        AiPlayerConfig before = configRepository.get();
        AiPlayerConfig saved = configRepository.save(
                true, true, 12, "NORMAL", Set.copyOf(AiPlayerConfig.ALL_GAMES), "test");
        try {
            poolService.syncOnlineRoster(saved);
            assertThat(poolService.onlineSnapshot().size()).isGreaterThanOrEqualTo(10);

            // 为斗地主 / 麻将牌桌挑选不重复的伪装玩家身份
            assertThat(poolService.isTableDisguiseEnabled("ddzz")).isTrue();
            assertThat(poolService.isTableDisguiseEnabled("mahjong")).isTrue();
            BotPersonaProvider.Persona p1 = poolService.pickForTable("ddzz", List.of()).orElseThrow();
            BotPersonaProvider.Persona p2 = poolService.pickForTable("ddzz", List.of(p1.nickname())).orElseThrow();
            assertThat(p1.nickname()).isNotEqualTo(p2.nickname());

            // 触发一轮跨游戏模拟（老虎机/轮盘/双色球/21点/百家乐/德州扑克）
            AiPlayerSimulator.BurstResult burst = simulator.runBurst();
            assertThat(burst.status()).isEqualTo("DONE");
            assertThat(burst.executedActions()).isGreaterThanOrEqualTo(4);
            assertThat(burst.skippedByGame()).doesNotContainValue("ERROR");
            assertThat(poolService.pendingHandsSnapshot()).isEmpty();
            var assignments = poolService.onlineSnapshot();
            assertThat(simulator.botActivitiesSnapshot()).hasSize(burst.executedActions())
                    .allSatisfy((id, activity) -> {
                        assertThat(assignments.get(id).gameCode()).isEqualTo(activity.lastGame());
                        assertThat(activity.roundsPlayed()).isOne();
                    });
            assertThat(simulator.simulatedRoundsByGame().values().stream().mapToLong(Long::longValue).sum())
                    .isGreaterThanOrEqualTo(4L);
        } finally {
            configRepository.save(
                    before.enabled(),
                    before.disguiseTables(),
                    before.targetOnline(),
                    before.activityLevel(),
                    before.enabledGames(),
                    before.updatedBy());
        }
    }
}
