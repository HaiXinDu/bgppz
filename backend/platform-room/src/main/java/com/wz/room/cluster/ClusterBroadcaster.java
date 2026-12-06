package com.wz.room.cluster;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wz.room.service.TableBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 广播桥：所有事件先发布到 Redis，再由每个实例本地投递。
 * 这样玩家连在哪个实例上都能收到牌桌消息，与动作由哪个实例处理无关。
 */
@Component
@Primary
public class ClusterBroadcaster implements TableBroadcaster {

    public static final String CHANNEL = "wz:table:events";

    private static final Logger log = LoggerFactory.getLogger(ClusterBroadcaster.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ClusterBroadcaster(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void broadcast(long tableId, Object payload) {
        publish(new ClusterEvent(tableId, 0, toJson(payload)));
    }

    @Override
    public void sendToUser(long tableId, long userId, Object payload) {
        publish(new ClusterEvent(tableId, userId, toJson(payload)));
    }

    private void publish(ClusterEvent event) {
        try {
            redisTemplate.convertAndSend(CHANNEL, objectMapper.writeValueAsString(event));
        } catch (Exception e) {
            log.warn("发布广播事件失败 table={}: {}", event.tableId(), e.getMessage());
        }
    }

    private String toJson(Object payload) {
        if (payload instanceof String text) {
            return text;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("序列化广播内容失败: {}", e.getMessage());
            return "{}";
        }
    }
}
