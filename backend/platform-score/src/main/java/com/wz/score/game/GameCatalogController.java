package com.wz.score.game;

import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.score.CoinLedger;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class GameCatalogController {

    private final GameCatalogRepository gameCatalogRepository;
    private final CoinLedger coinLedger;

    public GameCatalogController(GameCatalogRepository gameCatalogRepository, CoinLedger coinLedger) {
        this.gameCatalogRepository = gameCatalogRepository;
        this.coinLedger = coinLedger;
    }

    @GetMapping("/games")
    public ApiResult<List<GameConfig>> games() {
        return ApiResult.ok(gameCatalogRepository.findAll());
    }

    @GetMapping("/wallet/ledger")
    public ApiResult<Map<String, Object>> ledger(
            @RequestParam(required = false) String gameCode,
            @RequestParam(defaultValue = "40") int limit,
            HttpServletRequest request) {
        long userId = requireUserId(request);
        int safeLimit = Math.max(1, Math.min(limit, 100));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("balance", coinLedger.balanceOf(userId));
        body.put("items", coinLedger.recent(userId, gameCode, safeLimit));
        return ApiResult.ok(body);
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }
}
