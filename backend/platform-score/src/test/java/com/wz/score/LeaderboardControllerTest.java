package com.wz.score;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LeaderboardControllerTest {
    @Test
    void redisTimeoutDegradesPersonalAndPublicRankings() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForZSet()).thenThrow(new QueryTimeoutException("Redis timeout"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new LeaderboardController(new RedisScoreBoard(redis), mock(JdbcTemplate.class))).build();

        mvc.perform(get("/api/leaderboard/me").requestAttr("userId", 42L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userId").value(42))
                .andExpect(jsonPath("$.data.rank").value(-1));

        for (String period : new String[]{"total", "daily"}) {
            mvc.perform(get("/api/leaderboard").param("gameCode", "ddzz").param("period", period))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data").isEmpty());
        }
    }
}
