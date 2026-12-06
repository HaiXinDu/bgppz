package com.wz.room.ws;

import com.wz.room.service.TableService;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * 每秒推进一次超时检测；断线时标记离线，连续超时后由 AI 托管。
 */
@Component
public class HandTicker {

    private final TableService tableService;

    public HandTicker(TableService tableService) {
        this.tableService = tableService;
    }

    @Scheduled(fixedDelay = 1000)
    public void tick() {
        tableService.tick(System.currentTimeMillis());
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        tableService.disconnect(event.getSessionId());
    }
}
