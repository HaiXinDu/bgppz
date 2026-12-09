package com.wz.roulette;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/roulette")
public class RouletteController {

    private final RouletteService rouletteService;

    public RouletteController(RouletteService rouletteService) {
        this.rouletteService = rouletteService;
    }

    @GetMapping("/state")
    public ApiResult<RouletteService.RouletteStateView> state() {
        return ApiResult.ok(rouletteService.currentState());
    }

    @GetMapping("/history")
    public ApiResult<List<RouletteService.RoundView>> history(@RequestParam(defaultValue = "20") int limit) {
        return ApiResult.ok(rouletteService.recentSettled(limit));
    }

    @PostMapping("/bets")
    public ApiResult<RouletteService.PlaceBetResult> placeBet(@RequestBody PlaceBetRequest request,
                                                              HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.betAmount() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定下注区域与金额");
        }
        return ApiResult.ok(rouletteService.placeBet(
                userId, request.betType(), request.betNumber(), request.betAmount(), request.clientReqId()));
    }

    @PostMapping("/bets/batch")
    public ApiResult<RouletteService.BatchBetResult> placeBatch(@RequestBody BatchRequest request,
                                                                HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.items() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定续押内容");
        }
        return ApiResult.ok(rouletteService.placeBetBatch(userId, request.items()));
    }

    @GetMapping("/bets")
    public ApiResult<List<RouletteService.BetView>> myBets(@RequestParam(defaultValue = "30") int limit,
                                                           HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(rouletteService.myBets(userId, limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    public record PlaceBetRequest(String betType, Integer betNumber, Integer betAmount, String clientReqId) {
    }

    public record BatchRequest(List<RouletteService.BetCommand> items) {
    }
}
