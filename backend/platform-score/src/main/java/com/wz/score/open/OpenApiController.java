package com.wz.score.open;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 第三方平台开放充值接口。请求使用 appId + HMAC 签名，不需要站内登录态。
 * 门户充值页不调用这些接口，互不影响。
 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenApiController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final OpenApiService openApiService;
    private final OpenApiAuthService authService;

    public OpenApiController(OpenApiService openApiService, OpenApiAuthService authService) {
        this.openApiService = openApiService;
        this.authService = authService;
    }

    @GetMapping("/packages")
    public ApiResult<List<OpenApiService.PackageView>> packages(
            HttpServletRequest request,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        authService.verify(request, "", partnerId, timestamp, nonce, signature);
        return ApiResult.ok(openApiService.packages());
    }

    @GetMapping("/custom-config")
    public ApiResult<OpenApiService.CustomConfig> customConfig(
            HttpServletRequest request,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        authService.verify(request, "", partnerId, timestamp, nonce, signature);
        return ApiResult.ok(openApiService.customConfig());
    }

    @PostMapping("/users/bind")
    public ApiResult<OpenApiService.BindResult> bind(
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        String appId = authService.verify(request, rawBody, partnerId, timestamp, nonce, signature);
        return ApiResult.ok(openApiService.bind(appId, parse(rawBody, OpenApiService.BindCommand.class)));
    }

    @GetMapping("/users/balance")
    public ApiResult<OpenApiService.BalanceResult> balance(
            @RequestParam(value = "externalUserId", required = false) String externalUserId,
            HttpServletRequest request,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        String appId = authService.verify(request, "", partnerId, timestamp, nonce, signature);
        return ApiResult.ok(openApiService.balance(appId, externalUserId));
    }

    @PostMapping("/recharge/deliver")
    public ApiResult<OpenApiService.DeliverResult> deliver(
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        String appId = authService.verify(request, rawBody, partnerId, timestamp, nonce, signature);
        return ApiResult.ok(openApiService.deliver(appId,
                parse(rawBody, OpenApiService.DeliverCommand.class)));
    }

    @GetMapping("/recharge/orders/{partnerOrderNo}")
    public ApiResult<OpenApiService.OrderView> order(
            @PathVariable("partnerOrderNo") String partnerOrderNo,
            HttpServletRequest request,
            @RequestHeader(value = "X-Partner-Id", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        String appId = authService.verify(request, "", partnerId, timestamp, nonce, signature);
        return ApiResult.ok(openApiService.order(appId, partnerOrderNo));
    }

    private static <T> T parse(String rawBody, Class<T> type) {
        if (rawBody == null || rawBody.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        try {
            return JSON.readValue(rawBody, type);
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不是合法 JSON");
        }
    }
}
