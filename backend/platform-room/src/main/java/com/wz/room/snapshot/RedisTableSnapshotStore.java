package com.wz.room.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 快照存 Redis。写失败只记日志，绝不影响对局。
 */
@Repository
public class RedisTableSnapshotStore implements TableSnapshotStore {

    private static final Logger log = LoggerFactory.getLogger(RedisTableSnapshotStore.class);
    private static final String INDEX_KEY = "wz:table:index";
    private static final String KEY_PREFIX = "wz:table:snapshot:";
    private static final Duration SNAPSHOT_TTL = Duration.ofHours(25);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RedisTableSnapshotStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void save(TableSnapshot snapshot) {
        try {
            redisTemplate.opsForValue().set(key(snapshot.tableId()),
                    objectMapper.writeValueAsString(snapshot), SNAPSHOT_TTL);
            redisTemplate.opsForSet().add(INDEX_KEY, String.valueOf(snapshot.tableId()));
        } catch (Exception e) {
            log.warn("保存牌桌快照失败 table={}: {}", snapshot.tableId(), e.getMessage());
        }
    }

    @Override
    public java.util.Optional<TableSnapshot> find(long tableId) {
        try {
            String json = redisTemplate.opsForValue().get(key(tableId));
            if (json == null || json.isBlank()) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of(objectMapper.readValue(json, TableSnapshot.class));
        } catch (Exception e) {
            log.warn("读取牌桌快照失败 table={}: {}", tableId, e.getMessage());
            return java.util.Optional.empty();
        }
    }

    @Override
    public List<TableSnapshot> loadAll() {
        List<TableSnapshot> snapshots = new ArrayList<>();
        try {
            Set<String> ids = redisTemplate.opsForSet().members(INDEX_KEY);
            if (ids == null || ids.isEmpty()) {
                return snapshots;
            }
            List<String> idList = new ArrayList<>(ids);
            List<String> keys = new ArrayList<>(idList.size());
            for (String id : idList) {
                keys.add(KEY_PREFIX + id);
            }
            List<String> values = redisTemplate.opsForValue().multiGet(keys);
            if (values == null) {
                return snapshots;
            }
            List<String> stale = null;
            for (int i = 0; i < idList.size() && i < values.size(); i++) {
                String json = values.get(i);
                if (json == null || json.isBlank()) {
                    if (stale == null) {
                        stale = new ArrayList<>();
                    }
                    stale.add(idList.get(i));
                    continue;
                }
                snapshots.add(objectMapper.readValue(json, TableSnapshot.class));
            }
            if (stale != null && !stale.isEmpty()) {
                redisTemplate.opsForSet().remove(INDEX_KEY, stale.toArray());
            }
        } catch (Exception e) {
            log.warn("加载牌桌快照失败: {}", e.getMessage());
        }
        return snapshots;
    }

    @Override
    public void delete(long tableId) {
        try {
            redisTemplate.delete(key(tableId));
            redisTemplate.opsForSet().remove(INDEX_KEY, String.valueOf(tableId));
        } catch (Exception e) {
            log.warn("删除牌桌快照失败 table={}: {}", tableId, e.getMessage());
        }
    }

    private String key(long tableId) {
        return KEY_PREFIX + tableId;
    }
}
