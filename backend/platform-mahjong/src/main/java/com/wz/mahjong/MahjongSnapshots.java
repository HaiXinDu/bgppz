package com.wz.mahjong;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/** Private server-side state, including concealed hands. Never use this codec for player views. */
@Component
public class MahjongSnapshots {
    private static final Logger log = LoggerFactory.getLogger(MahjongSnapshots.class);
    private static final ObjectMapper CODEC = JsonMapper.builder().findAndAddModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .visibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
            .visibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY).build();

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final int limit;

    public MahjongSnapshots(JdbcTemplate jdbc, PlatformTransactionManager tm,
                            @Value("${platform.mahjong.max-restore:100}") int limit) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(tm);
        this.limit = Math.max(0, limit);
    }

    static String encode(MahjongTable table) {
        try {
            return CODEC.writeValueAsString(table);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("麻将快照写入失败", ex);
        }
    }

    static MahjongTable decode(String json) throws JsonProcessingException {
        MahjongTable table = CODEC.readValue(json, MahjongTable.class);
        if (table.seats().size() != 4 || table.roomCode() == null ||
                ("PLAYING".equals(table.status()) && table.game() == null)) {
            throw new IllegalArgumentException("麻将牌桌状态不完整");
        }
        return table;
    }

    void save(MahjongTable table) {
        jdbc.update("""
                INSERT INTO mahjong_table_snapshot(table_id, state_json, updated_at) VALUES(?, ?, ?)
                ON DUPLICATE KEY UPDATE state_json = VALUES(state_json), updated_at = VALUES(updated_at)
                """, table.id(), encode(table), new Timestamp(table.lastActiveAtMs()));
    }

    void settle(MahjongTable table, Runnable apply) {
        transactions.executeWithoutResult(tx -> {
            apply.run();
            save(table);
        });
    }

    void delete(long id) {
        jdbc.update("DELETE FROM mahjong_table_snapshot WHERE table_id = ?", id);
    }

    List<MahjongTable> restore(long cutoff) {
        jdbc.update("DELETE FROM mahjong_table_snapshot WHERE updated_at < ?", new Timestamp(cutoff));
        List<MahjongTable> tables = new ArrayList<>();
        jdbc.query("""
                SELECT table_id, state_json FROM mahjong_table_snapshot ORDER BY updated_at DESC LIMIT ?
                """, rs -> {
            long id = rs.getLong(1);
            try {
                MahjongTable table = decode(rs.getString(2));
                if (table.id() != id) throw new IllegalArgumentException("桌号不匹配");
                tables.add(table);
            } catch (JsonProcessingException | RuntimeException ex) {
                log.warn("跳过损坏的麻将快照 tableId={}", id);
            }
        }, limit);
        return tables;
    }
}
