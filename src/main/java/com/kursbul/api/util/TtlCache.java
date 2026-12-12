package com.kursbul.api.util;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A small in-memory cache: entries expire after a fixed time and the size is bounded (the least recently used entry goes
 * first). One instance only, nothing is shared between instances, a restart empties it. No library.
 */
public final class TtlCache<K, V> {

    private record Entry<V>(V value, long expiresAtMillis) {
    }

    private final Map<K, Entry<V>> map;
    private final long ttlMillis;
    private final Clock clock;

    public TtlCache(int maxEntries, Duration ttl, Clock clock) {
        this.ttlMillis = ttl.toMillis();
        this.clock = clock;
        this.map = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, Entry<V>> eldest) {
                return size() > maxEntries;
            }
        };
    }

    public synchronized Optional<V> get(K key) {
        Entry<V> e = map.get(key);
        if (e == null) {
            return Optional.empty();
        }
        if (clock.millis() >= e.expiresAtMillis()) {
            map.remove(key);
            return Optional.empty();
        }
        return Optional.of(e.value());
    }

    /** Removes the entry and returns it unless it has expired: for values that may be used only once. */
    public synchronized Optional<V> take(K key) {
        Entry<V> e = map.remove(key);
        return e == null || clock.millis() >= e.expiresAtMillis() ? Optional.empty() : Optional.of(e.value());
    }

    public synchronized void put(K key, V value) {
        map.put(key, new Entry<>(value, clock.millis() + ttlMillis));
    }

    public synchronized int size() {
        return map.size();
    }
}
