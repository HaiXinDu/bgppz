package com.wz.baccarat;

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
@RequestMapping("/api/baccarat")
public class BaccaratController {

    private final BaccaratService baccaratService;

    public BaccaratController(BaccaratService baccaratService) {
        this.baccaratService = baccaratService;
    }

    @GetMapping("/config")
    public ApiResult<BaccaratService.BaccaratConfigView> config() {
        return ApiResult.ok(baccaratService.config());
    }

    @PostMapping("/deal")
    public ApiResult<BaccaratService.RoundView> deal(@RequestBody DealRequest request,
                                                     HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.bets() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定下注区域与金额");
        }
        return ApiResult.ok(baccaratService.deal(userId, request.bets(), request.clientReqId()));
    }

    @GetMapping("/history")
    public ApiResult<List<BaccaratService.RoundView>> history(
            @RequestParam(defaultValue = "30") int limit,
            HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(baccaratService.history(userId, limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    public record DealRequest(List<BaccaratService.BetInput> bets, String clientReqId) {
    }
}
