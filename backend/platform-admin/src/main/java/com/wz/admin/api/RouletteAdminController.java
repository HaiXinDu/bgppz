package com.wz.admin.api;

import com.wz.admin.repo.PolicyRepository;
import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.roulette.RouletteService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 运营后台幸运轮盘局次监控与手动开奖结算接口。
 */
@RestController
@RequestMapping("/api/admin/roulette")
public class RouletteAdminController {

    private final RouletteService rouletteService;
    private final PolicyRepository policyRepository;

    public RouletteAdminController(RouletteService rouletteService, PolicyRepository policyRepository) {
        this.rouletteService = rouletteService;
        this.policyRepository = policyRepository;
    }

    @GetMapping("/rounds")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<List<RouletteService.RoundView>> rounds(@RequestParam(defaultValue = "15") int limit) {
        return ApiResult.ok(rouletteService.recentAllForAdmin(limit));
    }

    @PostMapping("/round/settle-now")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<RouletteService.RoundView> settleNow(HttpServletRequest request) {
        RouletteService.RoundView settled = rouletteService.settleCurrentNow();
        policyRepository.auditUser(0L, actorName(request), "ROULETTE_SETTLE_NOW", settled.roundNo());
        return ApiResult.ok(settled);
    }

    private String actorName(HttpServletRequest request) {
        Object value = request.getAttribute("nickname");
        Object idValue = request.getAttribute("userId");
        String name = value == null ? "unknown" : String.valueOf(value);
        String actor = idValue instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }
}
