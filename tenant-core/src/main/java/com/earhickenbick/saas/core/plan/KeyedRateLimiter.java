package com.earhickenbick.saas.core.plan;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class KeyedRateLimiter {

    private final Clock clock;
    private final Duration window;
    private final int maxTrackedKeys;
    private final ConcurrentHashMap<String, KeyWindow> windows = new ConcurrentHashMap<>();

    public KeyedRateLimiter(Clock clock, Duration window, int maxTrackedKeys) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be positive");
        }
        if (maxTrackedKeys <= 0) {
            throw new IllegalArgumentException("maxTrackedKeys must be positive");
        }
        this.window = window;
        this.maxTrackedKeys = maxTrackedKeys;
    }

    public TenantRateLimiter.Decision tryConsume(String key, int limitPerWindow) {
        Objects.requireNonNull(key, "key must not be null");
        if (limitPerWindow <= 0) {
            return new TenantRateLimiter.Decision(false, 0, Math.max(1L, window.toSeconds()));
        }

        long nowMillis = clock.millis();
        long windowMillis = window.toMillis();

        KeyWindow state = windows.get(key);
        if (state == null) {
            if (windows.size() >= maxTrackedKeys) {
                evictExpired(nowMillis, windowMillis);
                if (windows.size() >= maxTrackedKeys) {
                    evictLeastRecentlyUsed();
                }
            }
            state = windows.computeIfAbsent(key, k -> new KeyWindow(nowMillis));
        }

        synchronized (state) {
            state.lastAccessMillis = nowMillis;
            long cutoff = nowMillis - windowMillis;
            while (!state.timestamps.isEmpty() && state.timestamps.peekFirst() <= cutoff) {
                state.timestamps.pollFirst();
            }
            if (state.timestamps.size() >= limitPerWindow) {
                long oldest = state.timestamps.peekFirst();
                long retryMillis = Math.max(1_000L, (oldest + windowMillis) - nowMillis);
                long retrySeconds = (retryMillis + 999L) / 1_000L;
                return new TenantRateLimiter.Decision(false, 0, retrySeconds);
            }
            state.timestamps.addLast(nowMillis);
            int remaining = Math.max(0, limitPerWindow - state.timestamps.size());
            return new TenantRateLimiter.Decision(true, remaining, 0);
        }
    }

    public void clearAll() {
        windows.clear();
    }

    private void evictExpired(long nowMillis, long windowMillis) {
        long cutoff = nowMillis - windowMillis;
        for (Map.Entry<String, KeyWindow> entry : windows.entrySet()) {
            KeyWindow state = entry.getValue();
            synchronized (state) {
                while (!state.timestamps.isEmpty() && state.timestamps.peekFirst() <= cutoff) {
                    state.timestamps.pollFirst();
                }
                if (state.timestamps.isEmpty()) {
                    windows.remove(entry.getKey(), state);
                }
            }
        }
    }

    private void evictLeastRecentlyUsed() {
        String oldestKey = null;
        KeyWindow oldestWindow = null;
        long oldestAccess = Long.MAX_VALUE;
        for (Map.Entry<String, KeyWindow> entry : windows.entrySet()) {
            KeyWindow candidate = entry.getValue();
            long accessed = candidate.lastAccessMillis;
            if (accessed < oldestAccess) {
                oldestAccess = accessed;
                oldestKey = entry.getKey();
                oldestWindow = candidate;
            }
        }
        if (oldestKey != null) {
            windows.remove(oldestKey, oldestWindow);
        }
    }

    private static final class KeyWindow {
        final Deque<Long> timestamps = new ArrayDeque<>();
        volatile long lastAccessMillis;

        KeyWindow(long nowMillis) {
            this.lastAccessMillis = nowMillis;
        }
    }
}
