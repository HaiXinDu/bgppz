package com.wz.common.cache;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 轻量级线程安全有界 TTL 内存缓存：零外部依赖，支持读写分离的毫秒级过期与写后即时失效。
 */
public final class TtlCache<K, V> {

    private final long ttlNanos;
    private final int maxSize;
    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();

    private record Entry<V>(V value, long expiresAtNanos) {
    }

    public TtlCache(long ttlMillis, int maxSize) {
        this.ttlNanos = Math.max(0L, ttlMillis) * 1_000_000L;
        this.maxSize = Math.max(1, maxSize);
    }

    public V get(K key, Supplier<V> loader) {
        if (ttlNanos <= 0L) {
            return loader.get();
        }
        long now = System.nanoTime();
        Entry<V> existing = entries.get(key);
        if (existing != null && now < existing.expiresAtNanos) {
            return existing.value;
        }
        V loaded = loader.get();
        put(key, loaded);
        return loaded;
    }

    public void put(K key, V value) {
        if (ttlNanos <= 0L || value == null) {
            return;
        }
        long now = System.nanoTime();
        if (entries.size() >= maxSize && !entries.containsKey(key)) {
            pruneExpired(now);
            if (entries.size() >= maxSize) {
                entries.clear();
            }
        }
        entries.put(key, new Entry<>(value, now + ttlNanos));
    }

    public void invalidate(K key) {
        if (key != null) {
            entries.remove(key);
        }
    }

    public void invalidateAll() {
        entries.clear();
    }

    private void pruneExpired(long now) {
        for (Map.Entry<K, Entry<V>> e : entries.entrySet()) {
            if (now >= e.getValue().expiresAtNanos) {
                entries.remove(e.getKey(), e.getValue());
            }
        }
    }
}
