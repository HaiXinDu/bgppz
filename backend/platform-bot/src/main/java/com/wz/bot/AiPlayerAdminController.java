package com.wz.bot;

import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.score.CoinLedger;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运营后台 AI 模拟玩家管理接口：
 * 总开关、牌桌伪装开关、在线人数与活跃度、分游戏开关、立即模拟、补币与自定义 AI 角色。
 */
@RestController
@RequestMapping("/api/admin/bots")
public class AiPlayerAdminController {

    private final AiPlayerConfigRepository configRepository;
    private final AiPlayerPoolService poolService;
    private final AiPlayerSimulator simulator;
    private final CoinLedger coinLedger;

    public AiPlayerAdminController(AiPlayerConfigRepository configRepository,
                                   AiPlayerPoolService poolService,
                                   AiPlayerSimulator simulator,
                                   CoinLedger coinLedger) {
        this.configRepository = configRepository;
        this.poolService = poolService;
        this.simulator = simulator;
        this.coinLedger = coinLedger;
    }

    @GetMapping("/status")
    @RequirePermission(RbacPermissions.SYSTEM_INFO)
    public ApiResult<Map<String, Object>> status() {
        AiPlayerConfig config = configRepository.get();
        List<AiPlayerPoolService.BotAccount> bots = poolService.allBots();
        Map<Long, AiPlayerPoolService.OnlineAssignment> online = poolService.onlineSnapshot();
        Map<Long, String> pending = poolService.pendingHandsSnapshot();
        Map<Long, AiPlayerSimulator.BotActivity> activities = simulator.botActivitiesSnapshot();
        Map<String, Long> roundsByGame = simulator.simulatedRoundsByGame();

        Map<String, Integer> onlineByGame = new LinkedHashMap<>();
        for (String game : AiPlayerConfig.ALL_GAMES) {
            onlineByGame.put(game, 0);
        }
        for (AiPlayerPoolService.OnlineAssignment a : online.values()) {
            onlineByGame.merge(a.gameCode(), 1, Integer::sum);
        }

        List<Map<String, Object>> rosterViews = new ArrayList<>(bots.size());
        int activeCount = 0;
        for (AiPlayerPoolService.BotAccount bot : bots) {
            if (bot.active()) {
                activeCount++;
            }
            AiPlayerPoolService.OnlineAssignment assignment = online.get(bot.userId());
            AiPlayerSimulator.BotActivity act = activities.get(bot.userId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", String.valueOf(bot.userId()));
            row.put("username", bot.username());
            row.put("nickname", bot.nickname());
            row.put("style", bot.style());
            row.put("preferredGames", bot.preferredGames());
            row.put("active", bot.active());
            row.put("online", assignment != null);
            row.put("currentGame", assignment == null ? null : assignment.gameCode());
            row.put("pendingGame", pending.get(bot.userId()));
            row.put("coin", coinLedger.balanceOf(bot.userId()));
            row.put("roundsPlayed", act == null ? 0L : act.roundsPlayed());
            row.put("lastGame", act == null ? null : act.lastGame());
            row.put("lastActionAt", act == null ? null : act.lastActionAt());
            rosterViews.add(row);
        }

        Map<String, Object> configView = new LinkedHashMap<>();
        configView.put("enabled", config.enabled());
        configView.put("disguiseTables", config.disguiseTables());
        configView.put("targetOnline", config.targetOnline());
        configView.put("activityLevel", config.activityLevel());
        configView.put("enabledGames", new ArrayList<>(config.enabledGames()));
        configView.put("updatedBy", config.updatedBy());
        configView.put("updatedAt", config.updatedAt());

        long totalRounds = roundsByGame.values().stream().mapToLong(Long::longValue).sum();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("config", configView);
        body.put("schedulerEnabled", simulator.schedulerEnabled());
        body.put("totalBots", bots.size());
        body.put("activeBots", activeCount);
        body.put("onlineBots", online.size());
        body.put("pendingHands", poolService.pendingHandCount());
        body.put("totalSimulatedRounds", totalRounds);
        body.put("onlineByGame", onlineByGame);
        body.put("roundsByGame", roundsByGame);
        body.put("bots", rosterViews);
        return ApiResult.ok(body);
    }

    @PutMapping("/config")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<Map<String, Object>> updateConfig(@RequestBody UpdateConfigCommand command,
                                                       HttpServletRequest request) {
        AiPlayerConfig current = configRepository.get();
        boolean enabled = command.enabled() != null ? command.enabled() : current.enabled();
        boolean disguiseTables = command.disguiseTables() != null ? command.disguiseTables() : current.disguiseTables();
        int targetOnline = command.targetOnline() != null ? command.targetOnline() : current.targetOnline();
        String activityLevel = command.activityLevel() != null ? command.activityLevel() : current.activityLevel();
        Set<String> enabledGames = command.enabledGames() != null
                ? new LinkedHashSet<>(command.enabledGames())
                : current.enabledGames();

        AiPlayerConfig saved = configRepository.save(
                enabled, disguiseTables, targetOnline, activityLevel, enabledGames, actorName(request));
        simulator.syncRoster(saved);
        return status();
    }

    @PostMapping("/burst")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<AiPlayerSimulator.BurstResult> burst() {
        return ApiResult.ok(simulator.runBurst());
    }

    @PostMapping("/rebalance")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<Map<String, Object>> rebalance() {
        AiPlayerConfig config = configRepository.get();
        int toppedUp = poolService.rebalanceAndTopup(simulator.playableConfig(config));
        simulator.refreshPresence(false);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("toppedUp", toppedUp);
        body.put("onlineBots", poolService.onlineSnapshot().size());
        return ApiResult.ok(body);
    }

    @PostMapping("/personas")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<Map<String, Object>> addPersona(@RequestBody AddPersonaCommand command) {
        AiPlayerPoolService.BotAccount created = poolService.addCustomBot(
                command.nickname(), command.style(), command.preferredGames());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", String.valueOf(created.userId()));
        body.put("username", created.username());
        body.put("nickname", created.nickname());
        body.put("style", created.style());
        body.put("preferredGames", created.preferredGames());
        body.put("coin", coinLedger.balanceOf(created.userId()));
        return ApiResult.ok(body);
    }

    @PostMapping("/personas/{id}/active")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<Void> togglePersona(@PathVariable("id") long id,
                                         @RequestParam boolean active) {
        poolService.toggleBotActive(id, active);
        simulator.syncRoster(configRepository.get());
        return ApiResult.ok();
    }

    private String actorName(HttpServletRequest request) {
        Object name = request.getAttribute("nickname");
        Object id = request.getAttribute("userId");
        String label = (name == null ? "admin" : String.valueOf(name))
                + (id instanceof Long uid ? "#" + uid : "");
        return label.length() > 64 ? label.substring(0, 64) : label;
    }

    public record UpdateConfigCommand(
            Boolean enabled,
            Boolean disguiseTables,
            Integer targetOnline,
            String activityLevel,
            List<String> enabledGames
    ) {
    }

    public record AddPersonaCommand(
            String nickname,
            String style,
            List<String> preferredGames
    ) {
    }
}
