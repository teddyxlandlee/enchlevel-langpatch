package xland.mcmod.enchlevellangpatch.impl;

import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import org.jetbrains.annotations.UnknownNullability;

import java.util.Objects;
import java.util.function.IntFunction;

final class NumResultCacheMap {
    private static final int CAPACITY = 32767;

    // Thread-local cache
    private static final int LOCAL_CAPACITY = 64;

    // Global segmented cache
    private static final int SEGMENTS = 16;
    private static final int SEGMENT_MASK = SEGMENTS - 1;

    private final ThreadLocal<Int2ObjectArrayMap<String>> localCache = ThreadLocal.withInitial(
            () -> new Int2ObjectArrayMap<>(LOCAL_CAPACITY)
    );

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
        Int2ObjectArrayMap<@UnknownNullability String> local = localCache.get();

        String value = local.get(k);
        if (value != null) {
            return value;
        }

        // 2. Global cache lookup.
        Segment segment = segments[(k ^ (k >>> 16)) & SEGMENT_MASK];

        value = segment.get(k);
        if (value == null) {
            // 3. Cache miss: compute outside the lock.
            String computed = Objects.requireNonNull(mappingFunction.apply(k));
            value = segment.putIfAbsent(k, computed);
        }

        // 4. Populate thread-local cache.
        if (local.size() >= LOCAL_CAPACITY) {
            int eldest = local.keySet().iterator().nextInt();
            local.remove(eldest);
        }

        local.put(k, value);

        return value;
    }

    private static final class Segment {
        private final int capacity;

        private final Int2ObjectLinkedOpenHashMap<@UnknownNullability String> map = new Int2ObjectLinkedOpenHashMap<>(16);

        Segment(int capacity) {
            this.capacity = capacity;
        }

        synchronized @UnknownNullability String get(int k) {
            return map.getAndMoveToLast(k);
        }

        synchronized String putIfAbsent(int k, String value) {
            // Double-check: another thread may have inserted it.
            String existing = map.getAndMoveToLast(k);

            if (existing != null) {
                return existing;
            }

            // Evict the least recently accessed entry in this segment.
            if (map.size() >= capacity) {
                map.removeFirst();
            }

            map.putAndMoveToLast(k, value);

            return value;
        }
    }
}