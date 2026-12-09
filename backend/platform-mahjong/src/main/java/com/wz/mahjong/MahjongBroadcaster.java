package com.wz.mahjong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
public class MahjongBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(MahjongBroadcaster.class);
    public static final String USER_QUEUE = "/queue/mahjong";

    private final SimpMessagingTemplate messagingTemplate;

    public MahjongBroadcaster() {
        this.messagingTemplate = null;
    }

    @Autowired
    public MahjongBroadcaster(ObjectProvider<SimpMessagingTemplate> provider) {
        this.messagingTemplate = provider.getIfAvailable();
    }

    public void sendToUser(long userId, MahjongService.MahjongTableView view) {
        if (messagingTemplate == null || view == null || userId <= 0) {
            return;
        }
        try {
            messagingTemplate.convertAndSendToUser(String.valueOf(userId), USER_QUEUE, view);
        } catch (RuntimeException e) {
            log.warn("推送麻将牌桌状态失败 user={}: {}", userId, e.getMessage());
        }
    }
}
