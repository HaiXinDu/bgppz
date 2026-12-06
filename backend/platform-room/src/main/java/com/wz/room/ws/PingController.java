package com.wz.room.ws;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

/**
 * 连通性探针：客户端发 /app/ping，服务端广播 /topic/pong。
 * M0 用它验证 STOMP 通路，后续牌桌消息沿用同一套通道约定。
 */
@Controller
public class PingController {

    private final SimpMessagingTemplate messagingTemplate;

    public PingController(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/ping")
    public void ping(@Payload(required = false) PingRequest request, SimpMessageHeaderAccessor accessor) {
        String echo = request == null || request.content() == null ? "" : request.content();
        messagingTemplate.convertAndSend("/topic/pong",
                new PongPayload(echo, accessor.getSessionId(), System.currentTimeMillis()));
    }

    public record PingRequest(String content) {
    }

    public record PongPayload(String echo, String sessionId, long serverTime) {
    }
}
