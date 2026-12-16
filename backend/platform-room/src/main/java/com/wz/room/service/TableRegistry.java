package com.wz.room.service;

import com.wz.ai.bot.BotLevel;
import com.wz.ddzz.hand.GameMode;
import com.wz.room.model.Table;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 内存牌桌注册表。id 使用 9 位随机数而不是自增或雪花 ID：
 * 一是重启后不会与库里历史记录撞唯一键，二是低于 JS 的 2^53 安全整数上限。
 * 房号使用 6 位数字，只保证存活桌内唯一，便于口头分享与输入。
 */
@Component
public class TableRegistry {

    private static final long MIN_ID = 100_000_000L;
    private static final long MAX_ID = 900_000_000L;
    private static final int MIN_ROOM_CODE = 100_000;
    private static final int MAX_ROOM_CODE = 1_000_000;
    private static final int MAX_ACTIVE_TABLES = 500;

    private final Map<Long, Table> tables = new ConcurrentHashMap<>();
    private final Map<String, Table> byRoomCode = new ConcurrentHashMap<>();

    public synchronized Table create(int baseScore) {
        return create(baseScore, false, BotLevel.NORMAL, false, GameMode.CLASSIC);
    }

    public synchronized Table create(int baseScore, boolean matchable, BotLevel botLevel) {
        return create(baseScore, matchable, botLevel, false, GameMode.CLASSIC);
    }

    public synchronized Table create(int baseScore, boolean matchable, BotLevel botLevel, boolean practice) {
        return create(baseScore, matchable, botLevel, practice, GameMode.CLASSIC);
    }

    public synchronized Table create(int baseScore, boolean matchable, BotLevel botLevel,
                                     boolean practice, GameMode gameMode) {
        if (tables.size() >= MAX_ACTIVE_TABLES) {
            throw new com.wz.common.exception.BizException(
                    com.wz.common.api.ErrorCode.ILLEGAL_STATE, "当前在线牌桌数量已达上限，请稍后再试");
        }
        long id = nextId();
        String roomCode = nextRoomCode();
        Table table = new Table(id, roomCode, baseScore, 3, matchable, botLevel, practice, gameMode);
        tables.put(id, table);
        byRoomCode.put(roomCode.toUpperCase(), table);
        return table;
    }

    public Optional<Table> find(long tableId) {
        return Optional.ofNullable(tables.get(tableId));
    }

    public Optional<Table> findByRoomCode(String roomCode) {
        if (roomCode == null || roomCode.isBlank()) {
            return Optional.empty();
        }
        String normalized = roomCode.trim().toUpperCase();
        return Optional.ofNullable(byRoomCode.get(normalized));
    }

    public Table require(long tableId) {
        Table table = tables.get(tableId);
        if (table == null) {
            throw new com.wz.common.exception.BizException(
                    com.wz.common.api.ErrorCode.NOT_FOUND, "牌桌不存在: " + tableId);
        }
        return table;
    }

    public Collection<Table> all() {
        return tables.values();
    }

    public Optional<Table> remove(long tableId) {
        Table removed = tables.remove(tableId);
        if (removed != null && removed.roomCode() != null) {
            byRoomCode.remove(removed.roomCode().toUpperCase(), removed);
        }
        return Optional.ofNullable(removed);
    }

    public void register(Table table) {
        tables.put(table.id(), table);
        if (table.roomCode() != null) {
            byRoomCode.put(table.roomCode().toUpperCase(), table);
        }
    }

    private long nextId() {
        long id;
        do {
            id = ThreadLocalRandom.current().nextLong(MIN_ID, MAX_ID);
        } while (tables.containsKey(id));
        return id;
    }

    private String nextRoomCode() {
        while (true) {
            String code = String.valueOf(ThreadLocalRandom.current().nextInt(MIN_ROOM_CODE, MAX_ROOM_CODE));
            if (!byRoomCode.containsKey(code)) {
                return code;
            }
        }
    }
}
