package com.shorturl.server.cache;

import com.github.benmanes.caffeine.cache.Cache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link CompositeCache}.
 * <p>
 * Mocks Caffeine (L1) and Redis (L2) to test the two-level cache logic,
 * including TTL jitter and Redis degradation.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CompositeCache unit tests")
class CompositeCacheTest {

    @Mock
    private Cache<String, String> caffeine;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private CompositeCache cacheService;

    private static final int L1_TTL_MINUTES = 10;
    private static final int L2_TTL_HOURS = 1;

    @BeforeEach
    void setUp() {
        lenient().when(redis.opsForValue()).thenReturn(valueOps);
        cacheService = new CompositeCache(caffeine, redis, L1_TTL_MINUTES, L2_TTL_HOURS);
    }

    // ─────────────────────────── get tests ───────────────────────────

    @Test
    @DisplayName("Should return value from L1 cache hit")
    void testGet_L1Hit() {
        when(caffeine.getIfPresent("abc")).thenReturn("https://example.com");

        String result = cacheService.get("abc");

        assertThat(result).isEqualTo("https://example.com");
        verify(redis, never()).opsForValue(); // L2 never touched
    }

    @Test
    @DisplayName("Should return value from L2 and backfill L1 on L1 miss")
    void testGet_L2Hit_BackfillsL1() {
        when(caffeine.getIfPresent("abc")).thenReturn(null);
        when(valueOps.get("shorturl:cache:abc")).thenReturn("https://example.com");

        String result = cacheService.get("abc");

        assertThat(result).isEqualTo("https://example.com");
        verify(caffeine).put("abc", "https://example.com"); // backfill L1
    }

    @Test
    @DisplayName("Should return null when both L1 and L2 miss")
    void testGet_CacheMiss() {
        when(caffeine.getIfPresent("xyz")).thenReturn(null);
        when(valueOps.get("shorturl:cache:xyz")).thenReturn(null);

        String result = cacheService.get("xyz");

        assertThat(result).isNull();
    }

    @Test
    @DisplayName("Should skip L2 and return null when Redis throws exception")
    void testGet_RedisDegradation() {
        when(caffeine.getIfPresent("abc")).thenReturn(null);
        when(valueOps.get("shorturl:cache:abc"))
                .thenThrow(new RuntimeException("Redis connection refused"));

        String result = cacheService.get("abc");

        assertThat(result).isNull(); // Degrade gracefully, don't throw
    }

    // ─────────────────────────── put tests ───────────────────────────

    @Test
    @DisplayName("Should write to both L1 and L2 on put")
    void testPut_WriteThrough() {
        cacheService.put("abc", "https://example.com");

        verify(caffeine).put("abc", "https://example.com");
        verify(valueOps).set(eq("shorturl:cache:abc"), eq("https://example.com"), any(Duration.class));
    }

    @Test
    @DisplayName("Should still write to L1 even if Redis put throws")
    void testPut_RedisDegradation() {
        doThrow(new RuntimeException("Redis connection refused"))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));

        cacheService.put("abc", "https://example.com");

        verify(caffeine).put("abc", "https://example.com"); // L1 still written
    }

    // ─────────────────────────── evict tests ───────────────────────────

    @Test
    @DisplayName("Should evict from both L1 and L2")
    void testEvict() {
        cacheService.evict("abc");

        verify(caffeine).invalidate("abc");
        verify(redis).delete("shorturl:cache:abc");
    }

    // ─────────────────────────── jitter tests ───────────────────────────

    @Test
    @DisplayName("jitter should return duration within ±10% of base")
    void testJitter_Range() {
        Duration base = Duration.ofHours(1);
        long baseSeconds = base.getSeconds(); // 3600
        long jitterRange = (long) (baseSeconds * 0.1); // 360

        // Run multiple times to verify the range (probabilistic)
        for (int i = 0; i < 100; i++) {
            Duration result = CompositeCache.jitter(base, 0.1);
            long resultSeconds = result.getSeconds();

            assertThat(resultSeconds)
                    .as("Jittered value should be within ±10%% of base")
                    .isBetween(baseSeconds - jitterRange, baseSeconds + jitterRange);
        }
    }

    @Test
    @DisplayName("jitter should never return less than 1 second")
    void testJitter_MinimumOneSecond() {
        Duration base = Duration.ofSeconds(5); // Small base

        for (int i = 0; i < 50; i++) {
            Duration result = CompositeCache.jitter(base, 0.1);
            assertThat(result.getSeconds()).isGreaterThanOrEqualTo(1);
        }
    }
}
