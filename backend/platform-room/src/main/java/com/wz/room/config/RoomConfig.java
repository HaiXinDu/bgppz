package com.wz.room.config;

import com.wz.ai.winrate.WinRateTable;
import com.wz.ai.winrate.WinRateTableLoader;
import com.wz.deal.DealPipeline;
import com.wz.deal.policy.KillSwitch;
import com.wz.room.service.DealPolicyProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
    public MutableKillSwitch killSwitch(@Value("${platform.deal.kill-switch:false}") boolean enabled) {
        return new MutableKillSwitch(enabled);
    }

    @Bean
    public DealPolicyProvider dealPolicyProvider() {
        return DealPolicyProvider.empty();
    }

    /**
     * 可控开关：默认来自配置，运行期可通过后台接口一键切换。
     */
    public static final class MutableKillSwitch implements KillSwitch {

        private volatile boolean enabled;

        public MutableKillSwitch(boolean enabled) {
            this.enabled = enabled;
        }

        @Override
        public boolean enabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
