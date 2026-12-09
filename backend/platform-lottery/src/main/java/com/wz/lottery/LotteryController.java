package com.wz.lottery;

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
@RequestMapping("/api/lottery")
public class LotteryController {

    private final LotteryService lotteryService;

    public LotteryController(LotteryService lotteryService) {
        this.lotteryService = lotteryService;
    }

    @GetMapping("/config")
    public ApiResult<LotteryService.LotteryConfigView> config() {
        return ApiResult.ok(lotteryService.config());
    }

    @GetMapping("/issues")
    public ApiResult<List<LotteryService.IssueView>> issues(@RequestParam(defaultValue = "12") int limit) {
        return ApiResult.ok(lotteryService.recentSettled(limit));
    }

    @PostMapping("/tickets")
    public ApiResult<LotteryService.TicketView> buy(@RequestBody BuyRequest request, HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        int multiple = request.multiple() == null ? 1 : request.multiple();
        return ApiResult.ok(lotteryService.buyTicket(
                userId, request.redBalls(), request.blueBall(), multiple, request.clientReqId()));
    }

    @GetMapping("/tickets")
    public ApiResult<List<LotteryService.TicketView>> myTickets(
            @RequestParam(defaultValue = "20") int limit,
            HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(lotteryService.myTickets(userId, limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    public record BuyRequest(List<Integer> redBalls, Integer blueBall, Integer multiple, String clientReqId) {
    }
}
