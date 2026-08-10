package com.shorturl.server.cache;

import com.github.benmanes.caffeine.cache.Cache;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Two-level composite cache: Caffeine L1 + Redis L2.
 *
 * <h3>Cache-Aside pattern</h3>
 * <ul>
 *   <li><b>Read</b>: L1 → L2 → miss</li>
 *   <li><b>Write</b>: L1 + L2 (write-through)</li>
 * </ul>
 *
 * <h3>TTL staggering (avalanche prevention)</h3>
 * <ul>
 *   <li>L1: fixed TTL via Caffeine {@code expireAfterWrite} — local
 *       per-instance cache, entries naturally expire at different times</li>
 *   <li>L2: base TTL ± 10% random jitter via {@link #jitter(Duration, double)}
 *       — prevents simultaneous expiry in the shared Redis cache</li>
 * </ul>
 */
@Component
@Slf4j
public class CompositeCache {

    private final Cache<String, String> caffeine;
    private final StringRedisTemplate redis;
    private final Duration l1Ttl;
    private final Duration l2Ttl;
    private final String redisKeyPrefix;

    private static final String REDIS_KEY_PREFIX = "shorturl:cache:";

    public CompositeCache(Cache<String, String> caffeine,
                          @Qualifier("stringRedisTemplate") StringRedisTemplate redis,
                          @Value("${cache.l1.ttl-minutes:10}") int l1TtlMinutes,
                          @Value("${cache.l2.ttl-hours:1}") int l2TtlHours) {
        this.caffeine = caffeine;
        this.redis = redis;
        this.l1Ttl = Duration.ofMinutes(l1TtlMinutes);
        this.l2Ttl = Duration.ofHours(l2TtlHours);
        this.redisKeyPrefix = REDIS_KEY_PREFIX;
    }

    /**
     * Get a value from the cache.
     * Tries L1 first, then L2, and backfills on L2 hit.
     *
     * @param shortCode the short code key
     * @return the long URL, or null if not found
     */
    public String get(String shortCode) {
        // L1: Caffeine (nanosecond-level)
        String value = caffeine.getIfPresent(shortCode);
        if (value != null) {
            log.debug("L1 cache hit: {}", shortCode);
            return value;
        }

        // L2: Redis (millisecond-level)
        try {
            value = redis.opsForValue().get(redisKey(shortCode));
            if (value != null) {
                log.debug("L2 cache hit, backfilling L1: {}", shortCode);
                caffeine.put(shortCode, value);
                return value;
            }
        } catch (Exception e) {
            log.warn("Redis unavailable, skipping L2 cache: {}", e.getMessage());
        }

        log.debug("Cache miss (both L1 and L2): {}", shortCode);
        return null;
    }

    /**
     * Put a value into both cache levels (write-through).
     *
     * @param shortCode the short code key
     * @param longUrl   the long URL value
     */
    public void put(String shortCode, String longUrl) {
        // L1: Caffeine with jittered TTL
        caffeine.put(shortCode, longUrl);

        // L2: Redis with jittered TTL
        try {
            Duration jitteredL2Ttl = jitter(l2Ttl, 0.1);
            redis.opsForValue().set(redisKey(shortCode), longUrl, jitteredL2Ttl);
            log.debug("Cache put (L1+L2): {} → {}", shortCode, longUrl);
        } catch (Exception e) {
            log.warn("Redis unavailable, L2 cache write skipped for: {}", shortCode);
        }
    }

    /**
     * Evict a key from both cache levels.
     */
    public void evict(String shortCode) {
        caffeine.invalidate(shortCode);
        try {
            redis.delete(redisKey(shortCode));
        } catch (Exception e) {
            log.warn("Redis unavailable, L2 cache evict skipped for: {}", shortCode);
        }
    }

    // ──────────────────────────── Private helpers ────────────────────────────

    private String redisKey(String shortCode) {
        return redisKeyPrefix + shortCode;
    }

    /**
     * Apply random jitter to a duration to prevent simultaneous expiry.
     *
     * @param base   base duration
     * @param factor jitter fraction (e.g. 0.2 = ±20%)
     * @return jittered duration
     */
    static Duration jitter(Duration base, double factor) {
        long baseSeconds = base.getSeconds();
        long jitterRange = (long) (baseSeconds * factor);
        long offset = ThreadLocalRandom.current().nextLong(-jitterRange, jitterRange + 1);
        return Duration.ofSeconds(Math.max(1, baseSeconds + offset));
    }
}
