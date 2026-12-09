package com.wz.blackjack;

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
@RequestMapping("/api/blackjack")
public class BlackjackController {

    private final BlackjackService blackjackService;

    public BlackjackController(BlackjackService blackjackService) {
        this.blackjackService = blackjackService;
    }

    @GetMapping("/config")
    public ApiResult<BlackjackService.BlackjackConfigView> config() {
        return ApiResult.ok(blackjackService.config());
    }

    @GetMapping("/active")
    public ApiResult<BlackjackService.HandView> active(HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(blackjackService.activeHand(userId).orElse(null));
    }

    @PostMapping("/start")
    public ApiResult<BlackjackService.HandView> start(@RequestBody StartRequest request,
                                                      HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.betAmount() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定下注金额");
        }
        return ApiResult.ok(blackjackService.start(userId, request.betAmount(), request.clientReqId()));
    }

    @PostMapping("/{handId}/hit")
    public ApiResult<BlackjackService.HandView> hit(@PathVariable long handId, HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(blackjackService.hit(userId, handId));
    }

    @PostMapping("/{handId}/stand")
    public ApiResult<BlackjackService.HandView> stand(@PathVariable long handId, HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(blackjackService.stand(userId, handId));
    }

    @PostMapping("/{handId}/double")
    public ApiResult<BlackjackService.HandView> doubleDown(@PathVariable long handId, HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(blackjackService.doubleDown(userId, handId));
    }

    @GetMapping("/history")
    public ApiResult<List<BlackjackService.HandView>> history(
            @RequestParam(defaultValue = "20") int limit,
            HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(blackjackService.history(userId, limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    public record StartRequest(Integer betAmount, String clientReqId) {
    }
}
