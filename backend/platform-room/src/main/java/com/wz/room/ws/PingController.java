package com.wz.room.ws;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * 连通性探针：客户端发 /app/ping，服务端点对点回复 /user/queue/pong。
 */
@Controller
public class PingController {

    private static final int MAX_ECHO_LEN = 128;

    private final SimpMessagingTemplate messagingTemplate;

    public PingController(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/ping")
    public void ping(@Payload(required = false) PingRequest request, SimpMessageHeaderAccessor accessor) {
        Principal principal = accessor.getUser();
        if (principal == null) {
            return;
        }
        String raw = request == null || request.content() == null ? "" : request.content();
        String echo = raw.length() > MAX_ECHO_LEN ? raw.substring(0, MAX_ECHO_LEN) : raw;
        messagingTemplate.convertAndSendToUser(principal.getName(), "/queue/pong",
                new PongPayload(echo, System.currentTimeMillis()));
    }

    public record PingRequest(String content) {
    }

    public record PongPayload(String echo, long serverTime) {
    }
}
