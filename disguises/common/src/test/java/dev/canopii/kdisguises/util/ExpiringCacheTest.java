package dev.canopii.kdisguises.util;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpiringCacheTest {

    private static final class MutableClock extends Clock {
        long millis = 1_000;

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }

    @Test
    void entriesExpireAfterTtl() {
        MutableClock clock = new MutableClock();
        ExpiringCache<String, String> cache = new ExpiringCache<>(10, Duration.ofSeconds(5), clock);
        cache.put("a", "1");
        clock.millis += 4_999;
        assertEquals("1", cache.get("a").orElseThrow());
        clock.millis += 1;
        assertTrue(cache.get("a").isEmpty());
    }

    @Test
    void leastRecentlyUsedIsEvicted() {
        ExpiringCache<String, Integer> cache = new ExpiringCache<>(2, Duration.ofMinutes(1), new MutableClock());
        cache.put("a", 1);
        cache.put("b", 2);
        cache.get("a");
        cache.put("c", 3);
        assertTrue(cache.get("b").isEmpty());
        assertEquals(1, cache.get("a").orElseThrow());
        assertEquals(3, cache.get("c").orElseThrow());
    }

    @Test
    void restoreRespectsExpiryAndDisabledCache() {
        MutableClock clock = new MutableClock();
        ExpiringCache<String, Integer> cache = new ExpiringCache<>(5, Duration.ofMinutes(1), clock);
        cache.restore("old", 1, clock.millis - 1);
        cache.restore("new", 2, clock.millis + 10_000);
        assertTrue(cache.get("old").isEmpty());
        assertEquals(2, cache.get("new").orElseThrow());
        assertEquals(1, cache.snapshot().size());

        ExpiringCache<String, Integer> disabled = new ExpiringCache<>(0, Duration.ofMinutes(1), clock);
        disabled.put("x", 1);
        assertTrue(disabled.get("x").isEmpty());
    }

    @Test
    void reconfigureShrinksCache() {
        ExpiringCache<Integer, Integer> cache = new ExpiringCache<>(10, Duration.ofMinutes(1), new MutableClock());
        for (int i = 0; i < 10; i++) {
            cache.put(i, i);
        }
        cache.reconfigure(3, Duration.ofMinutes(1));
        assertEquals(3, cache.size());
        assertTrue(cache.get(9).isPresent());
    }
}
