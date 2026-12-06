package com.wz.room.ws;

import com.wz.room.cluster.TableLock;
import com.wz.room.service.TableBroadcaster;
import com.wz.room.service.TableService;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.Map;

/**
 * 牌桌指令入口。身份取 CONNECT 时写入会话的 userId；
 * 每个动作都在牌桌级分布式锁内执行，保证多实例下同一桌串行处理。
 */
@Controller
public class TableController {

    private final TableService tableService;
    private final TableBroadcaster broadcaster;
    private final TableLock tableLock;

    public TableController(TableService tableService, TableBroadcaster broadcaster, TableLock tableLock) {
        this.tableService = tableService;
        this.broadcaster = broadcaster;
        this.tableLock = tableLock;
    }

    @MessageMapping("/table/join")
    public void join(@Payload JoinRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () -> {
                TableService.JoinResult result = tableService.join(
                        request.tableId(), userId, nickname(headers), headers.getSessionId());
                broadcaster.sendToUser(request.tableId(), userId,
                        new TableService.TableEvent("JOINED", Map.of("seat", result.seat())));
            });
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/ready")
    public void ready(@Payload ReadyRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.ready(request.tableId(), request.seat(), userId, request.ready()));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/bid")
    public void bid(@Payload BidRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.bid(request.tableId(), request.seat(), userId, request.score()));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/play")
    public void play(@Payload PlayRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.play(request.tableId(), request.seat(), userId, request.cards()));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/pass")
    public void pass(@Payload SeatRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.pass(request.tableId(), request.seat(), userId));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/hint")
    public void hint(@Payload SeatRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () -> {
                List<List<String>> options = tableService.hint(request.tableId(), request.seat(), userId);
                broadcaster.sendToUser(request.tableId(), userId,
                        new TableService.TableEvent("HINT", Map.of("options", options)));
            });
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/trustee")
    public void trustee(@Payload SeatRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.trustee(request.tableId(), request.seat(), userId));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/chat")
    public void chat(@Payload ChatRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.chat(request.tableId(), request.seat(), userId, request.text()));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/leave")
    public void leave(@Payload SeatRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.leave(request.tableId(), request.seat(), userId));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/cancel-trustee")
    public void cancelTrustee(@Payload SeatRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.cancelTrustee(request.tableId(), request.seat(), userId));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    @MessageMapping("/table/reconnect")
    public void reconnect(@Payload ReconnectRequest request, SimpMessageHeaderAccessor headers) {
        Long userId = userId(headers);
        if (userId == null) {
            return;
        }
        try {
            locked(request.tableId(), () ->
                    tableService.reconnect(request.tableId(), request.seat(), userId, headers.getSessionId()));
        } catch (RuntimeException e) {
            error(request.tableId(), userId, e);
        }
    }

    private void locked(long tableId, Runnable action) {
        tableLock.withLock(tableId, () -> {
            action.run();
            return null;
        });
    }

    private Long userId(SimpMessageHeaderAccessor headers) {
        Map<String, Object> attributes = headers.getSessionAttributes();
        Object value = attributes == null ? null : attributes.get("userId");
        return value instanceof Long id ? id : null;
    }

    private String nickname(SimpMessageHeaderAccessor headers) {
        Map<String, Object> attributes = headers.getSessionAttributes();
        Object value = attributes == null ? null : attributes.get("nickname");
        return value == null ? null : String.valueOf(value);
    }

    private void error(long tableId, Long userId, RuntimeException e) {
        if (userId == null) {
            return;
        }
        String message = e.getMessage() == null ? "操作失败" : e.getMessage();
        broadcaster.sendToUser(tableId, userId, TableService.TableEvent.error(message));
    }

    public record JoinRequest(long tableId) {
    }

    public record ReadyRequest(long tableId, int seat, boolean ready) {
    }

    public record BidRequest(long tableId, int seat, int score) {
    }

    public record PlayRequest(long tableId, int seat, List<String> cards) {
    }

    public record SeatRequest(long tableId, int seat) {
    }

    public record ChatRequest(long tableId, int seat, String text) {
    }

    public record ReconnectRequest(long tableId, int seat) {
    }
}
