package com.wz.score.recharge;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/recharge")
public class RechargeController {

    private final RechargeService rechargeService;

    public RechargeController(RechargeService rechargeService) {
        this.rechargeService = rechargeService;
    }

    @GetMapping("/packages")
    public ApiResult<List<RechargeService.PackageView>> packages() {
        return ApiResult.ok(rechargeService.packages());
    }

    @PostMapping("/orders")
    public ApiResult<RechargeService.CreateOrderResult> create(
            @RequestBody(required = false) CreateOrderRequest request,
            @RequestAttribute(value = "userId", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        if (request == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择充值档位");
        }
        return ApiResult.ok(rechargeService.createOrder(userId, request.packageCode()));
    }

    @GetMapping("/orders")
    public ApiResult<List<RechargeService.OrderView>> orders(
            @RequestAttribute(value = "userId", required = false) Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return ApiResult.ok(rechargeService.myOrders(userId));
    }

    /**
     * 平台回调不走登录态，使用合作方签名头验签；失败返回 400，让平台按重试策略重投。
     */
    @PostMapping("/callback")
    public ResponseEntity<Map<String, Object>> callback(
            @RequestBody(required = false) String body,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        try {
            rechargeService.handleCallback(body, partnerId, timestamp, nonce, signature);
            return ResponseEntity.ok(Map.of("code", 0, "message", "ok"));
        } catch (BizException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "code", e.getErrorCode().code(), "message", e.getMessage()));
        }
    }

    public record CreateOrderRequest(String packageCode) {
    }
}
