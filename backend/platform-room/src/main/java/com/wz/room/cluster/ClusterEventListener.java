package com.wz.room.cluster;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.room.ws.WebSocketTableBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 订阅广播桥，把事件投递给本实例上的连接。
 * 本实例没有对应会话时 Spring 会自动忽略，因此无需判断归属。
 */
@Component
public class ClusterEventListener implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(ClusterEventListener.class);

    private final WebSocketTableBroadcaster localBroadcaster;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ClusterEventListener(WebSocketTableBroadcaster localBroadcaster) {
        this.localBroadcaster = localBroadcaster;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            ClusterEvent event = objectMapper.readValue(body, ClusterEvent.class);
            if (event.userId() == 0) {
                localBroadcaster.broadcastRaw(event.tableId(), event.payloadJson());
            } else {
                localBroadcaster.sendToUserRaw(event.tableId(), event.userId(), event.payloadJson());
            }
        } catch (Exception e) {
            log.warn("处理广播事件失败: {}", e.getMessage());
        }
    }
}
