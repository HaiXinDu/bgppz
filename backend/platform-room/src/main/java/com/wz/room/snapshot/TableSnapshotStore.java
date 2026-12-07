package com.wz.room.snapshot;

import java.util.List;
import java.util.Optional;

public interface TableSnapshotStore {

    void save(TableSnapshot snapshot);

    Optional<TableSnapshot> find(long tableId);

    List<TableSnapshot> loadAll();

    void delete(long tableId);

    default boolean isPersistent() {
        return true;
    }

    static TableSnapshotStore noop() {
        return new TableSnapshotStore() {
            @Override
            public void save(TableSnapshot snapshot) {
            }

            @Override
            public Optional<TableSnapshot> find(long tableId) {
                return Optional.empty();
            }

            @Override
            public List<TableSnapshot> loadAll() {
                return List.of();
            }

            @Override
            public void delete(long tableId) {
            }

            @Override
            public boolean isPersistent() {
                return false;
            }
        };
    }
}
