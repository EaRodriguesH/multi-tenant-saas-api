package com.earhickenbick.saas.core.plan;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TenantRateLimiter {

    private final Clock clock;
    private final Duration window;
    private final int maxTrackedTenants;
    private final ConcurrentHashMap<UUID, TenantWindow> windows = new ConcurrentHashMap<>();

    public TenantRateLimiter(Clock clock, Duration window, int maxTrackedTenants) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be positive");
        }
        if (maxTrackedTenants <= 0) {
            throw new IllegalArgumentException("maxTrackedTenants must be positive");
        }
        this.window = window;
        this.maxTrackedTenants = maxTrackedTenants;
    }

    public TenantRateLimiter(Clock clock) {
        this(clock, Duration.ofMinutes(1), 10_000);
    }

    public Decision tryConsume(UUID tenantId, int limitPerWindow) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (limitPerWindow <= 0) {
            return new Decision(false, 0, Math.max(1L, window.toSeconds()));
        }

        long nowMillis = clock.millis();
        long windowMillis = window.toMillis();

        TenantWindow state = windows.get(tenantId);
        if (state == null) {
            if (windows.size() >= maxTrackedTenants) {
                evictExpired(nowMillis, windowMillis);
                if (windows.size() >= maxTrackedTenants) {
                    evictLeastRecentlyUsed();
                }
            }
            state = windows.computeIfAbsent(tenantId, id -> new TenantWindow(nowMillis));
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
                return new Decision(false, 0, retrySeconds);
            }
            state.timestamps.addLast(nowMillis);
            int remaining = Math.max(0, limitPerWindow - state.timestamps.size());
            return new Decision(true, remaining, 0);
        }
    }

    public int trackedTenantCount() {
        return windows.size();
    }

    public void reset(UUID tenantId) {
        windows.remove(tenantId);
    }

    public void clearAll() {
        windows.clear();
    }

    private void evictExpired(long nowMillis, long windowMillis) {
        long cutoff = nowMillis - windowMillis;
        for (Map.Entry<UUID, TenantWindow> entry : windows.entrySet()) {
            TenantWindow state = entry.getValue();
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
        UUID oldestKey = null;
        TenantWindow oldestWindow = null;
        long oldestAccess = Long.MAX_VALUE;
        for (Map.Entry<UUID, TenantWindow> entry : windows.entrySet()) {
            TenantWindow candidate = entry.getValue();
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

    public record Decision(boolean allowed, int remaining, long retryAfterSeconds) {
    }

    private static final class TenantWindow {
        final Deque<Long> timestamps = new ArrayDeque<>();
        volatile long lastAccessMillis;

        TenantWindow(long nowMillis) {
            this.lastAccessMillis = nowMillis;
        }
    }
}
