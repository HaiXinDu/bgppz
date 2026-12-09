package com.wz.roulette;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
public class RouletteBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(RouletteBroadcaster.class);
    public static final String TOPIC_STATE = "/topic/roulette/state";

    private final SimpMessagingTemplate messagingTemplate;

    public RouletteBroadcaster() {
        this.messagingTemplate = null;
    }

    @Autowired
    public RouletteBroadcaster(ObjectProvider<SimpMessagingTemplate> templateProvider) {
        this.messagingTemplate = templateProvider.getIfAvailable();
    }

    public void broadcastState(RouletteService.RouletteStateView state) {
        if (messagingTemplate == null || state == null) {
            return;
        }
        try {
            messagingTemplate.convertAndSend(TOPIC_STATE, state);
        } catch (RuntimeException e) {
            log.warn("广播轮盘状态失败: {}", e.getMessage());
        }
    }
}
