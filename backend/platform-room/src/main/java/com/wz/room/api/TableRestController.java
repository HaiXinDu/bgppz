package com.wz.room.api;

import com.wz.ai.bot.BotLevel;
import com.wz.common.api.ApiResult;
import com.wz.common.api.ErrorCode;
import com.wz.common.exception.BizException;
import com.wz.ddzz.hand.GameMode;
import com.wz.room.cluster.TableLock;
import com.wz.room.model.Table;
import com.wz.room.model.TableView;
import com.wz.room.service.TableService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tables")
public class TableRestController {

    private final TableService tableService;
    private final TableLock tableLock;

    public TableRestController(TableService tableService, TableLock tableLock) {
        this.tableService = tableService;
        this.tableLock = tableLock;
    }

    @PostMapping
    public ApiResult<TableView> create(@RequestParam(defaultValue = "1") int baseScore,
                                       @RequestParam(required = false) String gameMode) {
        GameMode mode = GameMode.parse(gameMode);
        Table table = tableService.createTable(baseScore(baseScore), mode);
        return ApiResult.ok(tableService.view(table.id()));
    }

    /**
     * 快速匹配：优先加入等待中的匹配桌，没有就新建一张。
     */
    @PostMapping("/quick-join")
    public ApiResult<JoinResponse> quickJoin(@RequestBody(required = false) QuickJoinRequest request,
                                             HttpServletRequest http) {
        long userId = requireUserId(http);
        int baseScore = baseScore(request == null ? null : request.baseScore());
        GameMode mode = GameMode.parse(request == null ? null : request.gameMode());
        for (int attempt = 0; attempt < 5; attempt++) {
            long tableId = tableService.matchTableId(baseScore, mode);
            try {
                TableService.JoinResult result = tableLock.withLock(tableId, () ->
                        tableService.join(tableId, userId, nickname(http), null));
                return ApiResult.ok(JoinResponse.of(result));
            } catch (BizException ex) {
                ErrorCode code = ex.getErrorCode();
                boolean retryable = code == ErrorCode.TABLE_FULL
                        || code == ErrorCode.ILLEGAL_STATE
                        || code == ErrorCode.NOT_FOUND;
                if (!retryable || attempt == 4) {
                    throw ex;
                }
            }
        }
        throw new BizException(ErrorCode.TABLE_FULL);
    }

    /**
     * 房号加入：先按房号找到牌桌，再在桌锁内入座。
     */
    @PostMapping("/join-by-code")
    public ApiResult<JoinResponse> joinByCode(@RequestBody JoinByCodeRequest request, HttpServletRequest http) {
        long userId = requireUserId(http);
        if (request == null || request.roomCode() == null || request.roomCode().isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请输入房号");
        }
        long tableId = tableService.tableIdByCode(request.roomCode());
        TableService.JoinResult result = tableLock.withLock(tableId, () ->
                tableService.join(tableId, userId, nickname(http), null));
        return ApiResult.ok(JoinResponse.of(result));
    }

    /**
     * 人机练习：新建不参与匹配的牌桌，补两个机器人。
     */
    @PostMapping("/practice")
    public ApiResult<JoinResponse> practice(@RequestBody(required = false) PracticeRequest request,
                                            HttpServletRequest http) {
        long userId = requireUserId(http);
        int baseScore = baseScore(request == null ? null : request.baseScore());
        GameMode mode = GameMode.parse(request == null ? null : request.gameMode());
        String requested = request == null || request.level() == null || request.level().isBlank()
                ? "HARD" : request.level().trim().toUpperCase();
        BotLevel level = switch (requested) {
            case "EASY" -> BotLevel.EASY;
            case "NORMAL" -> BotLevel.NORMAL;
            default -> BotLevel.HARD;
        };
        TableService.JoinResult result = tableService.startPractice(
                userId, nickname(http), baseScore, level, mode);
        return ApiResult.ok(JoinResponse.of(result));
    }

    /**
     * 好友房：建桌即入座，返回房号供分享；不进入快速匹配池。
     */
    @PostMapping("/friend-room")
    public ApiResult<JoinResponse> friendRoom(@RequestBody(required = false) QuickJoinRequest request,
                                              HttpServletRequest http) {
        long userId = requireUserId(http);
        int baseScore = baseScore(request == null ? null : request.baseScore());
        GameMode mode = GameMode.parse(request == null ? null : request.gameMode());
        TableService.JoinResult result = tableService.createFriendRoom(
                userId, nickname(http), baseScore, mode);
        return ApiResult.ok(JoinResponse.of(result));
    }

    @GetMapping
    public ApiResult<List<Map<String, Object>>> list() {
        List<Map<String, Object>> tables = tableService.tables().stream()
                .map(table -> Map.<String, Object>of(
                        "tableId", table.id(),
                        "roomCode", table.roomCode(),
                        "baseScore", table.baseScore(),
                        "gameMode", table.gameMode().name(),
                        "status", table.status().name(),
                        "matchable", table.matchable(),
                        "seated", table.occupiedCount(),
                        "humans", table.humanCount(),
                        "waitingSince", table.waitingSince()))
                .toList();
        return ApiResult.ok(tables);
    }

    @GetMapping("/{tableId}")
    public ApiResult<TableView> view(@PathVariable("tableId") long tableId) {
        return ApiResult.ok(tableService.view(tableId));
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

    private int baseScore(Integer requested) {
        return requested == null ? 1 : requested;
    }

    public record QuickJoinRequest(Integer baseScore, String gameMode) {
        public QuickJoinRequest(Integer baseScore) {
            this(baseScore, null);
        }
    }

    public record JoinByCodeRequest(String roomCode) {
    }

    public record PracticeRequest(Integer baseScore, String level, String gameMode) {
        public PracticeRequest(Integer baseScore, String level) {
            this(baseScore, level, null);
        }
    }

    public record JoinResponse(long tableId, String roomCode, int seat, String gameMode) {

        public JoinResponse(long tableId, String roomCode, int seat) {
            this(tableId, roomCode, seat, GameMode.CLASSIC.name());
        }

        static JoinResponse of(TableService.JoinResult result) {
            TableView view = result.view();
            return new JoinResponse(view.tableId(), view.roomCode(), result.seat(), view.gameMode());
        }
    }
}
