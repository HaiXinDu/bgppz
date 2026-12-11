package com.wz.score.open;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public class OpenApiBindingRepository {

    private final JdbcTemplate jdbcTemplate;

    public OpenApiBindingRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<Binding> find(String appId, String externalUserId) {
        return jdbcTemplate.query(
                "SELECT id, app_id, external_user_id, user_id FROM open_user_binding "
                        + "WHERE app_id = ? AND external_user_id = ?",
                (rs, rowNum) -> new Binding(
                        rs.getLong("id"),
                        rs.getString("app_id"),
                        rs.getString("external_user_id"),
                        rs.getLong("user_id")),
                appId, externalUserId).stream().findFirst();
    }

    public void insert(long id, String appId, String externalUserId, long userId) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(
                "INSERT INTO open_user_binding (id, app_id, external_user_id, user_id, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                id, appId, externalUserId, userId, now, now);
    }

    public record Binding(long id, String appId, String externalUserId, long userId) {
    }
}
