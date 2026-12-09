package com.wz.roulette;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每秒推进百人轮盘全局场次状态（BETTING -> SPINNING -> SETTLED -> 下一局）。
 */
@Component
public class RouletteScheduler {

    private static final Logger log = LoggerFactory.getLogger(RouletteScheduler.class);

    private final RouletteService rouletteService;
    private final boolean enabled;

    public RouletteScheduler(RouletteService rouletteService,
                             @Value("${platform.roulette.scheduler-enabled:true}") boolean enabled) {
        this.rouletteService = rouletteService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelay = 1000)
    public void tick() {
        if (!enabled) {
            return;
        }
        try {
            rouletteService.tick();
        } catch (RuntimeException e) {
            log.warn("轮盘调度执行异常: {}", e.getMessage());
        }
    }
}
