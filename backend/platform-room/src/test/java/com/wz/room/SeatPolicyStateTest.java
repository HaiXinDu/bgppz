package com.wz.room;

import com.wz.room.model.Seat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SeatPolicyStateTest {

    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    @Test
    @DisplayName("策略命中统计遵循调用方指定的冷却窗口")
    void recentHitsRespectConfiguredWindow() {
        Seat seat = new Seat(0);
        seat.recordPolicy(10L);
        seat.recordPolicy(-1L);
        seat.recordPolicy(10L);

        assertThat(seat.recentHits(10L, 1)).isEqualTo(1);
        assertThat(seat.recentHits(10L, 2)).isEqualTo(1);
        assertThat(seat.recentHits(10L, 3)).isEqualTo(2);
        assertThat(seat.recentHits(10L, 0)).isZero();
    }

    @Test
    @DisplayName("恢复旧自然日快照时清理每日命中计数")
    void restoresAndRotatesDailyQuota() {
        Seat seat = new Seat(0);
        String yesterday = LocalDate.now(BEIJING).minusDays(1).toString();

        seat.restorePolicyState(List.of(10L), Map.of(10L, 3), yesterday);

        assertThat(seat.todayHits(10L)).isZero();
        assertThat(seat.policyHitDate()).isEqualTo(LocalDate.now(BEIJING).toString());
        assertThat(seat.recentPolicyIds()).containsExactly(10L);
    }

    @Test
    @DisplayName("座位清空时不将旧用户配额带给后续玩家")
    void vacatingSeatClearsPolicyHistory() {
        Seat seat = new Seat(0);
        seat.recordPolicy(10L);
        seat.vacate();

        assertThat(seat.recentHits(10L, 20)).isZero();
        assertThat(seat.todayHits(10L)).isZero();
    }

    @Test
    @DisplayName("快照恢复保留当天策略命中计数")
    void restoresCurrentDayQuota() {
        Seat seat = new Seat(0);
        String today = LocalDate.now(BEIJING).toString();

        seat.restorePolicyState(List.of(), Map.of(10L, 2), today);

        assertThat(seat.todayHits(10L)).isEqualTo(2);
        assertThat(seat.policyHitDate()).isEqualTo(today);
    }
}
