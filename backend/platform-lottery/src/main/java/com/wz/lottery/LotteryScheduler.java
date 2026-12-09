package com.wz.lottery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时检查双色球期号截止与开奖结算。
 */
@Component
public class LotteryScheduler {

    private static final Logger log = LoggerFactory.getLogger(LotteryScheduler.class);

    private final LotteryService lotteryService;
    private final boolean enabled;

    public LotteryService lotteryService() {
        return lotteryService;
    }

    public LotteryScheduler(LotteryService lotteryService,
                            @Value("${platform.lottery.scheduler-enabled:true}") boolean enabled) {
        this.lotteryService = lotteryService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelay = 2000)
    public void tick() {
        if (!enabled) {
            return;
        }
        try {
            lotteryService.tick();
        } catch (RuntimeException e) {
            log.warn("双色球调度执行异常: {}", e.getMessage());
        }
    }
}
