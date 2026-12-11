package com.wz.admin.api;

import com.wz.admin.repo.PolicyRepository;
import com.wz.common.api.ApiResult;
import com.wz.common.rbac.RbacPermissions;
import com.wz.common.rbac.RequirePermission;
import com.wz.score.recharge.RechargeApplicationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台充值管理：查看玩家手工充值申请，人工通过后发放蛙币，或填写原因拒绝。
 */
@RestController
@RequestMapping("/api/admin/recharge")
public class RechargeAdminController {

    private final RechargeApplicationService applicationService;
    private final PolicyRepository policyRepository;

    public RechargeAdminController(RechargeApplicationService applicationService,
                                   PolicyRepository policyRepository) {
        this.applicationService = applicationService;
        this.policyRepository = policyRepository;
    }

    @GetMapping("/applications")
    @RequirePermission(RbacPermissions.RECHARGE_READ)
    public ApiResult<RechargeApplicationService.AdminPage> applications(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ApiResult.ok(applicationService.adminPage(status, keyword, limit, offset));
    }

    @PostMapping("/applications/{id}/approve")
    @RequirePermission(RbacPermissions.RECHARGE_MANAGE)
    @Transactional
    public ApiResult<RechargeApplicationService.ReviewResult> approve(
            @PathVariable("id") long id,
            @RequestBody(required = false) ApproveCommand command,
            HttpServletRequest request) {
        String remark = command == null ? null : command.remark();
        RechargeApplicationService.ReviewResult result =
                applicationService.approve(id, actorName(request), remark);
        policyRepository.auditUser(result.userId(), actorName(request), "RECHARGE_APPROVE",
                "applyNo=" + result.applyNo() + " coin=" + result.coin()
                        + " status=" + result.status() + note(remark));
        return ApiResult.ok(result);
    }

    @PostMapping("/applications/{id}/reject")
    @RequirePermission(RbacPermissions.RECHARGE_MANAGE)
    @Transactional
    public ApiResult<RechargeApplicationService.ReviewResult> reject(
            @PathVariable("id") long id,
            @RequestBody(required = false) RejectCommand command,
            HttpServletRequest request) {
        String reason = command == null ? null : command.reason();
        RechargeApplicationService.ReviewResult result =
                applicationService.reject(id, actorName(request), reason);
        policyRepository.auditUser(result.userId(), actorName(request), "RECHARGE_REJECT",
                "applyNo=" + result.applyNo() + " reason=" + (reason == null ? "" : reason.trim()));
        return ApiResult.ok(result);
    }

    private static String note(String remark) {
        return remark == null || remark.isBlank() ? "" : " remark=" + remark.trim();
    }

    private String actorName(HttpServletRequest request) {
        Object value = request.getAttribute("nickname");
        Object idValue = request.getAttribute("userId");
        String name = value == null ? "unknown" : String.valueOf(value);
        String actor = idValue instanceof Long id ? name + "#" + id : name;
        return actor.length() > 64 ? actor.substring(0, 64) : actor;
    }

    public record ApproveCommand(String remark) {
    }

    public record RejectCommand(String reason) {
    }
}
