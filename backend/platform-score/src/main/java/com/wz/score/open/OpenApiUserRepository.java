package com.wz.score.open;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class OpenApiUserRepository {

    private final JdbcTemplate jdbcTemplate;

    public OpenApiUserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<OpenUser> findByUsername(String username) {
        return jdbcTemplate.query(
                "SELECT id, username, nickname, coin_balance FROM app_user WHERE username = ?",
                OpenApiUserRepository::mapUser, username).stream().findFirst();
    }

    public Optional<OpenUser> findById(long id) {
        return jdbcTemplate.query(
                "SELECT id, username, nickname, coin_balance FROM app_user WHERE id = ?",
                OpenApiUserRepository::mapUser, id).stream().findFirst();
    }

    private static OpenUser mapUser(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OpenUser(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("nickname"),
                rs.getInt("coin_balance"));
    }

    public record OpenUser(long id, String username, String nickname, int coin) {
    }
}
