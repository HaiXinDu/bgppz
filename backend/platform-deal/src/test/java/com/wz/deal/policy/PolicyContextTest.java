package com.wz.deal.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PolicyContextTest {

    @Test
    @DisplayName("策略上下文复制计数 map，避免调用方修改运行态")
    void copiesHitMaps() {
        Map<Long, Integer> recent = new HashMap<>();
        recent.put(1L, 2);
        PolicyContext context = new PolicyContext(3, recent, Map.of(1L, 1));

        recent.put(1L, 99);

        assertThat(context.recentHits(1L)).isEqualTo(2);
        assertThat(context.todayHits(1L)).isEqualTo(1);
    }

    @Test
    @DisplayName("负数对局数被拒绝")
    void rejectsNegativeGames() {
        assertThatThrownBy(() -> PolicyContext.of(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("totalGames");
    }
}
