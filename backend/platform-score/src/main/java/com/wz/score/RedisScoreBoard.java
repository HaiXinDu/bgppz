package com.wz.score;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class RedisScoreBoard implements ScoreBoard {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Duration DAILY_TTL = Duration.ofDays(3);

    private final StringRedisTemplate redisTemplate;

    public RedisScoreBoard(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void addScore(String gameCode, long userId, int delta) {
        String member = String.valueOf(userId);
        redisTemplate.opsForZSet().incrementScore(totalKey(gameCode), member, delta);
        String daily = dailyKey(gameCode);
        redisTemplate.opsForZSet().incrementScore(daily, member, delta);
        redisTemplate.expire(daily, DAILY_TTL);
    }

    @Override
    public void setScore(String gameCode, long userId, int score) {
        redisTemplate.opsForZSet().add(totalKey(gameCode), String.valueOf(userId), score);
    }

    @Override
    public List<Entry> top(String gameCode, int limit) {
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisTemplate.opsForZSet().reverseRangeWithScores(totalKey(gameCode), 0, limit - 1L);
        List<Entry> entries = new ArrayList<>();
        if (tuples == null) {
            return entries;
        }
        long rank = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() == null || tuple.getScore() == null) {
                continue;
            }
            entries.add(new Entry(Long.parseLong(tuple.getValue()), null, tuple.getScore(), rank++));
        }
        return entries;
    }

    @Override
    public Long rank(String gameCode, long userId) {
        Long rank = redisTemplate.opsForZSet().reverseRank(totalKey(gameCode), String.valueOf(userId));
        return rank == null ? null : rank + 1;
    }

    public List<Entry> dailyTop(String gameCode, int limit) {
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisTemplate.opsForZSet().reverseRangeWithScores(dailyKey(gameCode), 0, limit - 1L);
        List<Entry> entries = new ArrayList<>();
        if (tuples == null) {
            return entries;
        }
        long rank = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() == null || tuple.getScore() == null) {
                continue;
            }
            entries.add(new Entry(Long.parseLong(tuple.getValue()), null, tuple.getScore(), rank++));
        }
        return entries;
    }

    private String totalKey(String gameCode) {
        return "lb:" + gameCode + ":total";
    }

    private String dailyKey(String gameCode) {
        return "lb:" + gameCode + ":day:" + LocalDate.now().format(DAY);
    }
}
