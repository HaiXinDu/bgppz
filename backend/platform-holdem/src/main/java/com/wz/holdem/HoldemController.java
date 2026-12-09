package com.wz.holdem;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/holdem")
public class HoldemController {

    private final HoldemService holdemService;

    public HoldemController(HoldemService holdemService) {
        this.holdemService = holdemService;
    }

    @GetMapping("/config")
    public ApiResult<HoldemService.HoldemConfigView> config() {
        return ApiResult.ok(holdemService.config());
    }

    @GetMapping("/active")
    public ApiResult<HoldemService.HandView> active(HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(holdemService.activeHand(userId).orElse(null));
    }

    @PostMapping("/start")
    public ApiResult<HoldemService.HandView> start(@RequestBody StartRequest request,
                                                   HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.anteAmount() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定盲注金额");
        }
        return ApiResult.ok(holdemService.start(userId, request.anteAmount(), request.clientReqId()));
    }

    @PostMapping("/{handId}/check")
    public ApiResult<HoldemService.HandView> check(@PathVariable long handId, HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(holdemService.check(userId, handId));
    }

    @PostMapping("/{handId}/bet")
    public ApiResult<HoldemService.HandView> bet(@PathVariable long handId,
                                                 @RequestBody(required = false) BetRequest request,
                                                 HttpServletRequest http) {
        long userId = requireUserId(http);
        int multiplier = (request == null || request.multiplier() == null) ? 1 : request.multiplier();
        return ApiResult.ok(holdemService.bet(userId, handId, multiplier));
    }

    @PostMapping("/{handId}/fold")
    public ApiResult<HoldemService.HandView> fold(@PathVariable long handId, HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(holdemService.fold(userId, handId));
    }

    @GetMapping("/history")
    public ApiResult<List<HoldemService.HandView>> history(
            @RequestParam(defaultValue = "20") int limit,
            HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(holdemService.history(userId, limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    public record StartRequest(Integer anteAmount, String clientReqId) {
    }

    public record BetRequest(Integer multiplier) {
    }
}
