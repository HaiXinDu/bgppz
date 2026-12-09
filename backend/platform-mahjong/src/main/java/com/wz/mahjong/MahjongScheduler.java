package com.wz.mahjong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 500ms 推进麻将机器人动作、超时托管出牌与响应仲裁。
 */
@Component
public class MahjongScheduler {

    private static final Logger log = LoggerFactory.getLogger(MahjongScheduler.class);

    private final MahjongService mahjongService;
    private final boolean enabled;

    public MahjongScheduler(MahjongService mahjongService,
                            @Value("${platform.mahjong.scheduler-enabled:true}") boolean enabled) {
        this.mahjongService = mahjongService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelay = 500)
    public void tick() {
        if (!enabled) {
            return;
        }
        try {
            mahjongService.tick();
        } catch (RuntimeException e) {
            log.warn("麻将调度执行异常: {}", e.getMessage());
        }
    }
}
