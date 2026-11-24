package xland.mcmod.enchlevellangpatch.impl;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import org.jetbrains.annotations.UnknownNullability;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.IntFunction;

/**
 * A fixed-capacity, thread-safe FIFO cache for {@code int} keys.
 *
 * <p>The cache is split into two levels:</p>
 * <ul>
 *     <li>a small thread-local front cache, accessed without locking. Most
 *     calls come from the Minecraft render thread, so this is the common
 *     path;</li>
 *     <li>a shared cache divided into independently locked segments. It is
 *     only consulted on a local miss, which keeps lock contention (and lock
 *     traffic) low while still sharing results between threads.</li>
 * </ul>
 *
 * <p>Both levels evict in insertion order (FIFO). A cache hit never moves an
 * entry, so no bookkeeping is needed on the hot path.</p>
 *
 * <p>{@link #computeIfAbsent(int, IntFunction)} is the only exposed
 * operation. The mapping function is invoked outside all locks; if several
 * threads miss the same key concurrently, it may be invoked more than once.
 * It must not return {@code null}.</p>
 */
final class NumResultCacheMap {
    private static final int CAPACITY = 32767;

    // Thread-local cache
    private static final int LOCAL_CAPACITY = 64;

    // Global segmented cache
    private static final int SEGMENTS = 16;
    private static final int SEGMENT_MASK = SEGMENTS - 1;

    private final ThreadLocal<FifoCache> localCache = ThreadLocal.withInitial(() -> new FifoCache(LOCAL_CAPACITY));

    private final Segment[] segments = new Segment[SEGMENTS];

    NumResultCacheMap() {
        int baseCapacity = CAPACITY / SEGMENTS;
        int remainder = CAPACITY % SEGMENTS;

        for (int i = 0; i < SEGMENTS; i++) {
            segments[i] = new Segment(baseCapacity + (i < remainder ? 1 : 0));
        }
    }

    public String computeIfAbsent(int k, IntFunction<? extends String> mappingFunction) {
        // 1. Thread-local cache lookup (lock-free).
        FifoCache local = localCache.get();

        String value = local.get(k);
        if (value != null) {
            return value;
        }

        // 2. Shared cache lookup. Only one of the 16 segments is locked.
        Segment segment = segments[spread(k) & SEGMENT_MASK];

        value = segment.get(k);
        if (value == null) {
            // 3. Cache miss: compute outside the lock.
            String computed = Objects.requireNonNull(mappingFunction.apply(k), "mappingFunction returned null");
            value = segment.putIfAbsent(k, computed);
        }

        // 4. Populate the thread-local cache.
        local.put(k, value);

        return value;
    }

    private static int spread(int k) {
        return k ^ (k >>> 16);
    }

    /**
     * A plain, non-synchronized insertion-ordered map. Ordinary {@code put}
     * appends a new key at the end and never reorders existing keys, so
     * {@code removeFirst()} always evicts the oldest insertion (FIFO).
     */
    private static final class FifoCache {
        private final int capacity;
        private final Int2ObjectLinkedOpenHashMap<@UnknownNullability String> map;

        FifoCache(int capacity) {
            this.capacity = capacity;
            this.map = new Int2ObjectLinkedOpenHashMap<>(capacity);
        }

        @UnknownNullability
        String get(int k) {
            return map.get(k);
        }

        /**
         * Adds or refreshes an entry. This is normally called for a key that
         * just missed, but checking for an existing key keeps a re-entrant
         * mapping function from evicting an unrelated entry.
         */
        void put(int k, String value) {
            if (map.containsKey(k)) {
                // Preserve the original insertion position: FIFO never moves
                // an entry on access.
                map.put(k, value);
                return;
            }

            if (map.size() >= capacity) {
                map.removeFirst();
            }

            map.put(k, value);
        }

        String putIfAbsent(int k, String value) {
            // Double-check: another thread may have inserted it while this
            // thread was computing the value outside the lock.
            String existing = map.get(k);
            if (existing != null) {
                return existing;
            }

            if (map.size() >= capacity) {
                map.removeFirst();
            }

            map.put(k, value);

            return value;
        }
    }

    private static final class Segment {
        private final FifoCache cache;

        Segment(int capacity) {
            this.cache = new FifoCache(capacity);
        }

        synchronized @Nullable String get(int k) {
            return cache.get(k);
        }

        synchronized String putIfAbsent(int k, String value) {
            return cache.putIfAbsent(k, value);
        }
    }
}
