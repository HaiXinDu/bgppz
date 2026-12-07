package com.wz.room.config;

import com.wz.ai.winrate.WinRateTable;
import com.wz.ai.winrate.WinRateTableLoader;
import com.wz.deal.DealPipeline;
import com.wz.deal.policy.KillSwitch;
import com.wz.room.service.DealPolicyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class RoomConfig {

    @Bean
    public WinRateTable winRateTable() {
        return WinRateTableLoader.fromClasspath();
    }

    @Bean
    public DealPipeline dealPipeline(WinRateTable winRateTable) {
        return new DealPipeline(winRateTable);
    }

    @Bean
    public MutableKillSwitch killSwitch(@Value("${platform.deal.kill-switch:true}") boolean enabled,
                                        ObjectProvider<StringRedisTemplate> redisProvider) {
        return new MutableKillSwitch(enabled, redisProvider.getIfAvailable());
    }

    @Bean
    public DealPolicyProvider dealPolicyProvider() {
        return DealPolicyProvider.empty();
    }

    /**
     * 可控发牌总开关：支持 Redis 持久化与多实例同步，Redis 不可用时回退本地内存态。
     */
    public static final class MutableKillSwitch implements KillSwitch {

        private static final Logger log = LoggerFactory.getLogger(MutableKillSwitch.class);
        private static final String KEY = "wz:deal:policy:enabled";

        private final StringRedisTemplate redisTemplate;
        private volatile boolean enabled;

        public MutableKillSwitch(boolean enabled) {
            this(enabled, null);
        }

        public MutableKillSwitch(boolean enabled, StringRedisTemplate redisTemplate) {
            this.enabled = enabled;
            this.redisTemplate = redisTemplate;
        }

        @Override
        public boolean enabled() {
            if (redisTemplate != null) {
                try {
                    String value = redisTemplate.opsForValue().get(KEY);
                    if (value != null) {
                        boolean remote = Boolean.parseBoolean(value);
                        this.enabled = remote;
                        return remote;
                    }
                } catch (RuntimeException e) {
                    log.debug("读取发牌开关失败，使用本地缓存: {}", e.getMessage());
                }
            }
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
            if (redisTemplate != null) {
                try {
                    redisTemplate.opsForValue().set(KEY, String.valueOf(enabled));
                } catch (RuntimeException e) {
                    log.warn("持久化发牌开关到 Redis 失败: {}", e.getMessage());
                }
            }
        }
    }
}
