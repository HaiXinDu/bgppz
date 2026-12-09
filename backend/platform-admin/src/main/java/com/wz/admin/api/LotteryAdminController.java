package com.wz.admin.api;

import com.wz.admin.repo.PolicyRepository;
import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.lottery.LotteryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 运营后台双色球期号与开奖管理接口。
 */
@RestController
@RequestMapping("/api/admin/lottery")
public class LotteryAdminController {

    private final LotteryService lotteryService;
    private final PolicyRepository policyRepository;

    public LotteryAdminController(LotteryService lotteryService, PolicyRepository policyRepository) {
        this.lotteryService = lotteryService;
        this.policyRepository = policyRepository;
    }

    @GetMapping("/issues")
    @RequirePermission(RbacPermissions.STATS_READ)
    public ApiResult<List<LotteryService.IssueView>> issues(@RequestParam(defaultValue = "15") int limit) {
        return ApiResult.ok(lotteryService.recentAllForAdmin(limit));
    }

    @PostMapping("/issues/{issueNo}/draw-now")
    @RequirePermission(RbacPermissions.SYSTEM_CONFIG)
    public ApiResult<LotteryService.IssueView> drawNow(@PathVariable("issueNo") String issueNo,
                                                       HttpServletRequest request) {
        LotteryService.IssueView settled = lotteryService.drawNow(issueNo);
        policyRepository.auditUser(0L, actorName(request), "LOTTERY_DRAW_NOW", issueNo);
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
