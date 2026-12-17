package com.wz.mahjong;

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
@RequestMapping("/api/mahjong")
public class MahjongController {

    private final MahjongService mahjongService;

    public MahjongController(MahjongService mahjongService) {
        this.mahjongService = mahjongService;
    }

    @GetMapping("/config")
    public ApiResult<MahjongService.MahjongConfigView> config() {
        return ApiResult.ok(mahjongService.config());
    }

    @GetMapping("/tables")
    public ApiResult<List<MahjongService.WaitingTableSummary>> waitingTables() {
        return ApiResult.ok(mahjongService.waitingTables());
    }

    @GetMapping("/tables/active")
    public ApiResult<MahjongService.MahjongTableView> activeTable(HttpServletRequest http) {
        long userId = requireUserId(http);
        return ApiResult.ok(mahjongService.findActiveTableForUser(userId));
    }

    @PostMapping("/quick-join")
    public ApiResult<MahjongService.MahjongTableView> quickJoin(@RequestBody(required = false) BaseScoreRequest req,
                                                                HttpServletRequest http) {
        long userId = requireUserId(http);
        int base = req == null || req.baseScore() == null ? 1 : req.baseScore();
        return ApiResult.ok(mahjongService.quickJoin(userId, nickname(http), base));
    }

    @PostMapping("/friend-room")
    public ApiResult<MahjongService.MahjongTableView> friendRoom(@RequestBody(required = false) BaseScoreRequest req,
                                                                 HttpServletRequest http) {
        long userId = requireUserId(http);
        int base = req == null || req.baseScore() == null ? 1 : req.baseScore();
        return ApiResult.ok(mahjongService.createFriendRoom(userId, nickname(http), base));
    }

    @PostMapping("/join-by-code")
    public ApiResult<MahjongService.MahjongTableView> joinByCode(@RequestBody JoinByCodeRequest req,
                                                                 HttpServletRequest http) {
        long userId = requireUserId(http);
        if (req == null || req.roomCode() == null || req.roomCode().isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请输入 6 位房号");
        }
        return ApiResult.ok(mahjongService.joinByCode(userId, nickname(http), req.roomCode()));
    }

    @PostMapping("/practice")
    public ApiResult<MahjongService.MahjongTableView> practice(@RequestBody(required = false) PracticeRequest req,
                                                               HttpServletRequest http) {
        long userId = requireUserId(http);
        int base = req == null || req.baseScore() == null ? 1 : req.baseScore();
        String level = req == null ? null : req.level();
        return ApiResult.ok(mahjongService.startPractice(userId, nickname(http), base, level));
    }

    @GetMapping("/tables/{tableId}")
    public ApiResult<MahjongService.MahjongTableView> tableView(@PathVariable("tableId") long tableId,
                                                                HttpServletRequest http) {
        return ApiResult.ok(mahjongService.tableView(tableId, requireUserId(http)));
    }

    @PostMapping("/tables/{tableId}/fill-bots")
    public ApiResult<MahjongService.MahjongTableView> fillBots(@PathVariable("tableId") long tableId,
                                                               HttpServletRequest http) {
        return ApiResult.ok(mahjongService.fillBotsAndStart(tableId, requireUserId(http)));
    }

    @PostMapping("/tables/{tableId}/ready")
    public ApiResult<MahjongService.MahjongTableView> ready(@PathVariable("tableId") long tableId,
                                                            HttpServletRequest http) {
        return ApiResult.ok(mahjongService.readyForNextRound(tableId, requireUserId(http)));
    }

    @PostMapping("/tables/{tableId}/leave")
    public ApiResult<Void> leave(@PathVariable("tableId") long tableId, HttpServletRequest http) {
        mahjongService.leave(tableId, requireUserId(http));
        return ApiResult.ok();
    }

    @PostMapping("/tables/{tableId}/discard")
    public ApiResult<MahjongService.MahjongTableView> discard(@PathVariable("tableId") long tableId,
                                                              @RequestBody TileRequest req,
                                                              HttpServletRequest http) {
        if (req == null || req.tile() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定要打出的牌");
        }
        return ApiResult.ok(mahjongService.discard(tableId, requireUserId(http), req.tile()));
    }

    @PostMapping("/tables/{tableId}/zimo")
    public ApiResult<MahjongService.MahjongTableView> zimo(@PathVariable("tableId") long tableId,
                                                           HttpServletRequest http) {
        return ApiResult.ok(mahjongService.zimo(tableId, requireUserId(http)));
    }

    @PostMapping("/tables/{tableId}/kong")
    public ApiResult<MahjongService.MahjongTableView> kong(@PathVariable("tableId") long tableId,
                                                           @RequestBody TileRequest req,
                                                           HttpServletRequest http) {
        if (req == null || req.tile() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定要杠的牌");
        }
        return ApiResult.ok(mahjongService.kong(tableId, requireUserId(http), req.tile()));
    }

    @PostMapping("/tables/{tableId}/claim")
    public ApiResult<MahjongService.MahjongTableView> claim(@PathVariable("tableId") long tableId,
                                                            @RequestBody ClaimRequest req,
                                                            HttpServletRequest http) {
        if (req == null || req.action() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请指定响应动作");
        }
        return ApiResult.ok(mahjongService.claim(tableId, requireUserId(http), req.action()));
    }

    @GetMapping("/history")
    public ApiResult<List<MahjongRepository.MahjongPlayerRecord>> history(
            @RequestParam(defaultValue = "30") int limit,
            HttpServletRequest http) {
        return ApiResult.ok(mahjongService.myHistory(requireUserId(http), limit));
    }

    private long requireUserId(HttpServletRequest request) {
        Object value = request.getAttribute("userId");
        if (value instanceof Long id) {
            return id;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }

    private String nickname(HttpServletRequest request) {
        Object value = request.getAttribute("nickname");
        return value == null ? null : String.valueOf(value);
    }

    public record BaseScoreRequest(Integer baseScore) {
    }

    public record PracticeRequest(Integer baseScore, String level) {
        public PracticeRequest(Integer baseScore) {
            this(baseScore, null);
        }
    }

    public record JoinByCodeRequest(String roomCode) {
    }

    public record TileRequest(String tile) {
    }

    public record ClaimRequest(String action) {
    }
}
