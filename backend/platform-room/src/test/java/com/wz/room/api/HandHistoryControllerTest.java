package com.wz.room.api;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class HandHistoryControllerTest {
    @Test
    void identifiesBotsInTheSameHandOnly() {
        try (var source = new SingleConnectionDataSource("jdbc:h2:mem:handHistory;MODE=MySQL", true)) {
            var db = new JdbcTemplate(source);
            db.execute("""
                    CREATE TABLE game_hand (id BIGINT PRIMARY KEY, table_id BIGINT, game_mode VARCHAR(24),
                    base_score INT, multiplier INT, landlord_seat INT, started_at TIMESTAMP,
                    ended_at TIMESTAMP, status VARCHAR(16))
                    """);
            db.execute("CREATE TABLE game_session (hand_id BIGINT, user_id BIGINT, seat_no INT, won INT, final_score INT)");
            db.update("""
                    INSERT INTO game_hand VALUES
                    (1, 55, 'CLASSIC', 1, 3, 0, NULL, NULL, 'SETTLE'),
                    (2, 55, 'NO_SHUFFLE', 1, 3, 0, NULL, NULL, 'SETTLE')
                    """);
            db.update("""
                    INSERT INTO game_session VALUES
                    (1, 42, 0, 0, -6), (1, -2, 1, 1, 3), (1, -3, 2, 1, 3),
                    (2, 42, 0, 1, 6), (2, 43, 1, 0, -3), (2, 44, 2, 0, -3)
                    """);
            var request = new MockHttpServletRequest();
            request.setAttribute("userId", 42L);
            var rows = new HandHistoryController(db).recent(30, request).data();
            assertThat(rows).extracting(HandHistoryController.HandHistoryView::practice)
                    .containsExactly(false, true);
        }
    }
}
