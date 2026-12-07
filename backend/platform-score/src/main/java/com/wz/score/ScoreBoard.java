package com.wz.score;

import java.util.List;

/**
 * 积分榜出口。实现为 Redis ZSET，避免每次查榜都打到数据库。
 */
public interface ScoreBoard {

    void addScore(String gameCode, long userId, int delta);

    default void setScore(String gameCode, long userId, int score) {
    }

    List<Entry> top(String gameCode, int limit);

    Long rank(String gameCode, long userId);

    record Entry(long userId, String nickname, double score, long rank) {
    }

    static ScoreBoard noop() {
        return new ScoreBoard() {
            @Override
            public void addScore(String gameCode, long userId, int delta) {
            }

            @Override
            public List<Entry> top(String gameCode, int limit) {
                return List.of();
            }

            @Override
            public Long rank(String gameCode, long userId) {
                return null;
            }
        };
    }
}
