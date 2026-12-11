package com.wz.score.recharge;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 站内手工充值入口：档位与协议、提交申请、查看自己的申请进度。
 * 该路径由 AuthFilter 统一要求登录，回调除外。
 */
@RestController
@RequestMapping("/api/recharge")
public class RechargeApplicationController {

    private final RechargeApplicationService applicationService;

    public RechargeApplicationController(RechargeApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @GetMapping("/manual/config")
    public ApiResult<RechargeApplicationService.ManualConfig> config() {
        return ApiResult.ok(applicationService.config());
    }

    @PostMapping("/applications")
    public ApiResult<RechargeApplicationService.ApplyResult> apply(
            @RequestBody(required = false) ApplyCommand command,
            @RequestAttribute(value = "userId", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        if (command == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择充值档位");
        }
        return ApiResult.ok(applicationService.apply(userId, command.packageCode(),
                command.customAmountFen(), command.agreed(), command.remark()));
    }

    @GetMapping("/applications")
    public ApiResult<List<RechargeApplicationService.ApplicationView>> myApplications(
            @RequestAttribute(value = "userId", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return ApiResult.ok(applicationService.myApplications(userId));
    }

    public record ApplyCommand(String packageCode, Integer customAmountFen, boolean agreed,
                               String remark) {
    }
}
