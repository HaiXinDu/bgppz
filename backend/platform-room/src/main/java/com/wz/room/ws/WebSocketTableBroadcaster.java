package com.wz.room.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.room.service.TableBroadcaster;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * 本实例投递器。公开事件走 /topic/table/{id}，私密手牌走 /user/queue/hand。
 * 多实例下由 ClusterEventListener 调用 *Raw 方法，把桥接来的 JSON 原样投递。
 */
@Component
public class WebSocketTableBroadcaster implements TableBroadcaster {

    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WebSocketTableBroadcaster(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @Override
    public void broadcast(long tableId, Object payload) {
        broadcastRaw(tableId, toJson(payload));
    }

    @Override
    public void sendToUser(long tableId, long userId, Object payload) {
        sendToUserRaw(tableId, userId, toJson(payload));
    }

    public void broadcastRaw(long tableId, String payloadJson) {
        messagingTemplate.convertAndSend("/topic/table/" + tableId, payloadJson);
    }

    public void sendToUserRaw(long tableId, long userId, String payloadJson) {
        messagingTemplate.convertAndSendToUser(String.valueOf(userId), "/queue/hand", payloadJson);
    }

    private String toJson(Object payload) {
        if (payload instanceof String text) {
            return text;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            return "{}";
        }
    }
}
