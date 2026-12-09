package com.wz.slot;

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
@RequestMapping("/api/slot")
public class SlotController {

    private final SlotService slotService;

    public SlotController(SlotService slotService) {
        this.slotService = slotService;
    }

    @GetMapping("/config")
    public ApiResult<SlotService.SlotConfigView> config() {
        return ApiResult.ok(slotService.config());
    }

    @PostMapping("/spin")
    public ApiResult<SlotService.SlotSpinResponse> spin(@RequestBody SpinRequest request,
                                                        HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.betAmount() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定下注金额");
        }
        return ApiResult.ok(slotService.spin(userId, request.betAmount(), request.clientReqId()));
    }

    @GetMapping("/history")
    public ApiResult<List<SlotService.SlotSpinResponse>> history(
            @RequestParam(defaultValue = "20") int limit,
            HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(slotService.history(userId, limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    public record SpinRequest(Integer betAmount, String clientReqId) {
    }
}
