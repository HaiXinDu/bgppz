package com.wz.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "platform.mail.resend-api-key=")
@AutoConfigureMockMvc
class ReplayFlowTest {

    private static final Pattern EXPRESSION = Pattern.compile("(-?\\d+)\\s*([+-])\\s*(-?\\d+)");
    private static final String SEED =
            "0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JsonNode captcha() throws Exception {
        String body = mockMvc.perform(get("/api/auth/captcha"))
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(body).get("data");
        Matcher matcher = EXPRESSION.matcher(data.get("question").asText());
        assertThat(matcher.find()).isTrue();
        int left = Integer.parseInt(matcher.group(1));
        int right = Integer.parseInt(matcher.group(3));
        int answer = "+".equals(matcher.group(2)) ? left + right : left - right;
        return objectMapper.createObjectNode()
                .put("captchaId", data.get("captchaId").asText())
                .put("captchaAnswer", answer);
    }

    private String login(String account, String password) throws Exception {
        JsonNode challenge = captcha();
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "account", account,
                                "password", password,
                                "captchaId", challenge.get("captchaId").asText(),
                                "captchaAnswer", challenge.get("captchaAnswer").asInt()))))
                .andReturn().getResponse().getContentAsString();
        JsonNode payload = objectMapper.readTree(body);
        assertThat(payload.get("code").asInt()).isZero();
        return payload.get("data").get("token").asText();
    }

    @Test
    @DisplayName("复盘接口返回座位玩家与逐步操作流水")
    void returnsActionTimeline() throws Exception {
        long tableId = 777000000000L + System.currentTimeMillis() % 1_000_000;
        long handId = 778000000000L + System.currentTimeMillis() % 1_000_000;
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        jdbcTemplate.update(
                "INSERT INTO game_hand (id, table_id, round_no, status, landlord_seat, base_score, multiplier, started_at) "
                        + "VALUES (?, ?, 1, 'SETTLE', 0, 1, 1, ?)",
                handId, tableId, now);
        for (int seat = 0; seat < 3; seat++) {
            jdbcTemplate.update(
                    "INSERT INTO game_session (id, hand_id, seat_no, user_id, deal_seed, deal_seed_commit, "
                            + "deal_swap_log, expected_winrate, is_synthetic, verify_status, started_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, NULL, 0.50000, 0, 'self_reported', ?)",
                    handId + 10 + seat, handId, seat, 880000L + seat, SEED,
                    "1111111111111111111111111111111111111111111111111111111111111111", now);
        }
        insertAction(handId, 1, 0, "BID", "", 0, 3);
        insertAction(handId, 2, 0, "SINGLE", "H5", 0, null);
        insertAction(handId, 3, 1, "PASS", "", 1, null);

        String adminToken = login("admin", "admin123456");
        String body = mockMvc.perform(get("/api/admin/hands/" + handId + "/replay")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();

        JsonNode data = objectMapper.readTree(body).get("data");
        assertThat(data.get("status").asText()).isEqualTo("SETTLE");
        assertThat(data.get("players").size()).isEqualTo(3);
        assertThat(data.get("actions").size()).isEqualTo(3);

        JsonNode bid = data.get("actions").get(0);
        assertThat(bid.get("playType").asText()).isEqualTo("BID");
        assertThat(bid.get("seatNo").asInt()).isZero();
        assertThat(bid.get("bidScore").asInt()).isEqualTo(3);
        assertThat(bid.get("source").asText()).isEqualTo("HUMAN");
        assertThat(data.get("actions").get(1).get("cards").get(0).asText()).isEqualTo("H5");
        assertThat(data.get("actions").get(2).get("isPass").asBoolean()).isTrue();
    }

    private void insertAction(long handId, int seq, int seat, String type,
                              String cards, int isPass, Integer bidScore) {
        jdbcTemplate.update(
                "INSERT INTO play_record (id, hand_id, seq, seat_no, play_type, cards, is_pass, "
                        + "bid_score, action_source, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'HUMAN', ?)",
                handId + 100 + seq, handId, seq, seat, type, cards, isPass, bidScore,
                Timestamp.valueOf(LocalDateTime.now()));
    }
}
