package com.wz.room.snapshot;

import com.wz.room.service.TableService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/**
 * 启动时把 Redis 里的牌桌快照还原，但只恢复最近、数量受限的快照，
 * 避免长期运行后旧桌不断被恢复并持续跑超时定时器。
 */
@Component
public class TableRecovery {

    private static final Logger log = LoggerFactory.getLogger(TableRecovery.class);

    private final TableSnapshotStore snapshotStore;
    private final TableService tableService;

    @Value("${platform.room.snapshot.max-restore:100}")
    private int maxRestore;

    @Value("${platform.room.snapshot.max-age-hours:24}")
    private long maxAgeHours;

    public TableRecovery(TableSnapshotStore snapshotStore, TableService tableService) {
        this.snapshotStore = snapshotStore;
        this.tableService = tableService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void restoreAll() {
        long now = System.currentTimeMillis();
        List<TableSnapshot> snapshots = snapshotStore.loadAll().stream()
                .sorted(Comparator.comparingLong(TableSnapshot::savedAt).reversed())
                .toList();
        int restored = 0;
        int discarded = 0;
        int limit = Math.max(0, maxRestore);
        for (TableSnapshot snapshot : snapshots) {
            if (!recoverable(snapshot, now) || restored >= limit) {
                snapshotStore.delete(snapshot.tableId());
                discarded++;
                continue;
            }
            try {
                tableService.restore(snapshot);
                restored++;
            } catch (Exception e) {
                snapshotStore.delete(snapshot.tableId());
                discarded++;
                log.warn("恢复牌桌失败并丢弃快照 table={}: {}", snapshot.tableId(), e.getMessage());
            }
        }
        if (restored > 0 || discarded > 0) {
            log.info("启动恢复完成，恢复 {} 桌，丢弃 {} 桌", restored, discarded);
        }
    }

    /**
     * 每小时清一次过期快照，避免长期运行后 Redis 里积累整年的旧桌。
     */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 3_600_000)
    public void cleanupStale() {
        long now = System.currentTimeMillis();
        int removed = 0;
        for (TableSnapshot snapshot : snapshotStore.loadAll()) {
            if (!recoverable(snapshot, now)) {
                snapshotStore.delete(snapshot.tableId());
                removed++;
            }
        }
        if (removed > 0) {
            log.info("清理过期牌桌快照 {} 桌", removed);
        }
    }

    private boolean recoverable(TableSnapshot snapshot, long now) {
        if (snapshot.savedAt() <= 0) {
            return false;
        }
        long maxAgeMillis = Math.max(1, maxAgeHours) * 3_600_000L;
        return now - snapshot.savedAt() <= maxAgeMillis;
    }
}
