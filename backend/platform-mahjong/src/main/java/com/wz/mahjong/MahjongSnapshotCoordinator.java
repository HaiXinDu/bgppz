package com.wz.mahjong;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.util.Map;
import java.util.function.Supplier;

/**
 * 麻将牌桌快照持久化与恢复协作者：
 * 严格保证「推送前写 mahjong_table_snapshot」「结算与战绩/快照同事务，失败回滚内存牌桌」。
 */
final class MahjongSnapshotCoordinator {

    private final Supplier<MahjongSnapshots> snapshotsSupplier;

    MahjongSnapshotCoordinator(Supplier<MahjongSnapshots> snapshotsSupplier) {
        this.snapshotsSupplier = snapshotsSupplier;
    }

    void recover(Map<Long, MahjongTable> tables, Map<String, Long> roomCodeIndex, long cutoffMs) {
        MahjongSnapshots snapshots = snapshotsSupplier.get();
        if (snapshots == null) {
            return;
        }
        for (MahjongTable table : snapshots.restore(cutoffMs)) {
            if (roomCodeIndex.putIfAbsent(table.roomCode(), table.id()) == null) {
                tables.put(table.id(), table);
            }
        }
    }

    void saveBeforeBroadcast(MahjongTable table, Runnable broadcast) {
        MahjongSnapshots snapshots = snapshotsSupplier.get();
        if (snapshots != null) {
            snapshots.save(table);
        }
        broadcast.run();
    }

    void settleAtomicallyAndBroadcast(MahjongTable table,
                                      Map<Long, MahjongTable> tables,
                                      Runnable settleMatch,
                                      Runnable broadcast) {
        MahjongSnapshots snapshots = snapshotsSupplier.get();
        if (snapshots != null) {
            String before = MahjongSnapshots.encode(table);
            try {
                snapshots.settle(table, settleMatch);
            } catch (RuntimeException failure) {
                try {
                    tables.replace(table.id(), table, MahjongSnapshots.decode(before));
                } catch (JsonProcessingException ex) {
                    failure.addSuppressed(ex);
                }
                throw failure;
            }
            broadcast.run();
            return;
        }
        settleMatch.run();
        broadcast.run();
    }

    void delete(long tableId) {
        MahjongSnapshots snapshots = snapshotsSupplier.get();
        if (snapshots != null) {
            snapshots.delete(tableId);
        }
    }
}
