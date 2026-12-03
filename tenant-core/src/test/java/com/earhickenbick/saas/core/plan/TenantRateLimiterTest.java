package com.earhickenbick.saas.core.plan;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class TenantRateLimiterTest {

    @Test
    void shouldAllowUpToPlanLimitThenBlockUntilWindowExpires() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-03T12:00:00Z"));
        TenantRateLimiter limiter = new TenantRateLimiter(clock, Duration.ofSeconds(60), 100);
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();

        assertThat(limiter.tryConsume(tenantA, 2).allowed()).isTrue();
        assertThat(limiter.tryConsume(tenantA, 2).allowed()).isTrue();
        TenantRateLimiter.Decision blocked = limiter.tryConsume(tenantA, 2);
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isBetween(1L, 60L);

        // Tenant B must remain unaffected by Tenant A's exhaustion
        assertThat(limiter.tryConsume(tenantB, 2).allowed()).isTrue();

        clock.advance(Duration.ofSeconds(61));
        assertThat(limiter.tryConsume(tenantA, 2).allowed()).isTrue();
    }

    @Test
    void shouldEvictLeastRecentlyUsedWhenMaxTrackedTenantsReached() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-03T12:00:00Z"));
        TenantRateLimiter limiter = new TenantRateLimiter(clock, Duration.ofSeconds(60), 2);
        UUID tenant1 = UUID.randomUUID();
        UUID tenant2 = UUID.randomUUID();
        UUID tenant3 = UUID.randomUUID();

        assertThat(limiter.tryConsume(tenant1, 5).allowed()).isTrue();
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.tryConsume(tenant2, 5).allowed()).isTrue();
        clock.advance(Duration.ofSeconds(1));

        // New legitimate tenant must not be denied when map is full; LRU (tenant1) is evicted
        assertThat(limiter.tryConsume(tenant3, 5).allowed()).isTrue();
        assertThat(limiter.trackedTenantCount()).isLessThanOrEqualTo(2);
    }

    @Test
    void shouldEnforceLimitUnderConcurrentRequests() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);
        TenantRateLimiter limiter = new TenantRateLimiter(clock, Duration.ofMinutes(1), 100);
        UUID tenantId = UUID.randomUUID();

        int threads = 20;
        int limit = 7;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger allowed = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    if (limiter.tryConsume(tenantId, limit).allowed()) {
                        allowed.incrementAndGet();
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        go.countDown();
        done.await();
        pool.shutdownNow();

        assertThat(allowed.get()).isEqualTo(limit);
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant start) {
            this.current = start;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
