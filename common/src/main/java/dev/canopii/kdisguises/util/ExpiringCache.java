package dev.canopii.kdisguises.util;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A small thread-safe LRU cache with a fixed time-to-live per entry.
 *
 * @param <K> key type
 * @param <V> value type
 */
public final class ExpiringCache<K, V> {

    private record Entry<V>(V value, long expiresAt) {
    }

    /** Snapshot of a live entry, used for persisting the cache. */
    public record Snapshot<K, V>(K key, V value, long expiresAt) {
    }

    private final Clock clock;
    private volatile int maxEntries;
    private volatile long ttlMillis;
    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(16, 0.75f, true);

    public ExpiringCache(int maxEntries, Duration ttl) {
        this(maxEntries, ttl, Clock.systemUTC());
    }

    public ExpiringCache(int maxEntries, Duration ttl, Clock clock) {
        this.clock = clock;
        reconfigure(maxEntries, ttl);
    }

    /** Changes the limits; existing entries keep their original expiry but the size limit is enforced now. */
    public synchronized void reconfigure(int maxEntries, Duration ttl) {
        this.maxEntries = Math.max(0, maxEntries);
        this.ttlMillis = Math.max(0, ttl.toMillis());
        trim();
    }

    public synchronized Optional<V> get(K key) {
        Entry<V> entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAt <= clock.millis()) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.value);
    }

    public synchronized void put(K key, V value) {
        if (maxEntries == 0 || ttlMillis == 0) {
            return;
        }
        entries.put(key, new Entry<>(value, clock.millis() + ttlMillis));
        trim();
    }

    /** Inserts an entry with an explicit expiry (used when loading a persisted cache). */
    public synchronized void restore(K key, V value, long expiresAt) {
        if (expiresAt <= clock.millis() || maxEntries == 0) {
            return;
        }
        entries.put(key, new Entry<>(value, Math.min(expiresAt, clock.millis() + ttlMillis)));
        trim();
    }

    public synchronized void invalidate(K key) {
        entries.remove(key);
    }

    public synchronized void clear() {
        entries.clear();
    }

    public synchronized int size() {
        purgeExpired();
        return entries.size();
    }

    public synchronized List<Snapshot<K, V>> snapshot() {
        purgeExpired();
        List<Snapshot<K, V>> list = new ArrayList<>(entries.size());
        entries.forEach((k, e) -> list.add(new Snapshot<>(k, e.value, e.expiresAt)));
        return list;
    }

    private void purgeExpired() {
        long now = clock.millis();
        entries.values().removeIf(e -> e.expiresAt <= now);
    }

    private void trim() {
        purgeExpired();
        Iterator<Map.Entry<K, Entry<V>>> it = entries.entrySet().iterator();
        while (entries.size() > maxEntries && it.hasNext()) {
            it.next();
            it.remove();
        }
    }
}
