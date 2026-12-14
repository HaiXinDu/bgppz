package com.wz.admin.api;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.admin.repo.PolicyRepository;
import com.wz.score.game.GameCatalogRepository;
import com.wz.score.game.GameConfig;
import com.wz.score.game.GameFinanceStat;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多游戏统一管理后台接口：查看各游戏开放状态、限额与流水统计，配置上下架与下注/赔付上限。
 */
@RestController
@RequestMapping("/api/admin/games")
public class GameAdminController {

    private final GameCatalogRepository gameCatalogRepository;
    private final PolicyRepository policyRepository;

    public GameAdminController(GameCatalogRepository gameCatalogRepository, PolicyRepository policyRepository) {
        this.gameCatalogRepository = gameCatalogRepository;
        this.policyRepository = policyRepository;
    }

    @GetMapping
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<List<Map<String, Object>>> list() {
        List<GameConfig> configs = gameCatalogRepository.findAll();
        Map<String, GameFinanceStat> statsMap = gameCatalogRepository.financeStats();
        List<Map<String, Object>> items = new ArrayList<>(configs.size());
        for (GameConfig cfg : configs) {
            GameFinanceStat stat = statsMap.getOrDefault(cfg.gameCode(), GameFinanceStat.empty(cfg.gameCode()));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("gameCode", cfg.gameCode());
            row.put("name", cfg.name());
            row.put("category", cfg.category());
            row.put("routePath", cfg.routePath());
            row.put("description", cfg.description());
            row.put("enabled", cfg.enabled());
            row.put("comingSoon", cfg.comingSoon());
            row.put("minBet", cfg.minBet());
            row.put("maxBet", cfg.maxBet());
            row.put("maxPayout", cfg.maxPayout());
            row.put("sortNo", cfg.sortNo());
            row.put("rounds", stat.rounds());
            row.put("uniquePlayers", stat.uniquePlayers());
            row.put("totalBet", stat.totalBet());
            row.put("totalPayout", stat.totalPayout());
            row.put("houseNet", stat.houseNet());
            row.put("actualRtp", stat.actualRtp());
            items.add(row);
        }
        return ApiResult.ok(items);
    }

    @PutMapping("/{gameCode}")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<GameConfig> update(@PathVariable("gameCode") String gameCode,
                                        @RequestBody UpdateGameCommand command,
                                        HttpServletRequest request) {
        GameConfig current = gameCatalogRepository.findByCode(gameCode)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "游戏不存在"));
        if (command == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        boolean enabled = command.enabled() != null ? command.enabled() : current.enabled();
        int minBet = command.minBet() != null ? command.minBet() : current.minBet();
        int maxBet = command.maxBet() != null ? command.maxBet() : current.maxBet();
        int maxPayout = command.maxPayout() != null ? command.maxPayout() : current.maxPayout();

        if (minBet < 1 || maxBet < minBet || maxBet > 1_000_000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "下注额度范围不合法（1 <= minBet <= maxBet <= 1000000）");
        }
        if ("ddzz".equals(gameCode) && maxPayout < maxBet * 2) {
            throw new BizException(ErrorCode.BAD_REQUEST, "斗地主单局赔付上限至少为最高底分的两倍");
        }
        if (maxPayout < maxBet || maxPayout > 10_000_000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "单局最高赔付需在 maxBet ~ 10000000 之间");
        }

        gameCatalogRepository.updateConfig(current.gameCode(), enabled, minBet, maxBet, maxPayout);
        policyRepository.auditUser(0L, actorName(request), "GAME_CONFIG",
                current.gameCode() + ": enabled=" + enabled + ", minBet=" + minBet
                        + ", maxBet=" + maxBet + ", maxPayout=" + maxPayout);
        return ApiResult.ok(gameCatalogRepository.findByCode(current.gameCode()).orElseThrow());
    }

    private String actorName(HttpServletRequest request) {
        Object value = request.getAttribute("nickname");
        Object idValue = request.getAttribute("userId");
        String name = value == null ? "unknown" : String.valueOf(value);
        String actor = idValue instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }

    public record UpdateGameCommand(Boolean enabled, Integer minBet, Integer maxBet, Integer maxPayout) {
    }
}
