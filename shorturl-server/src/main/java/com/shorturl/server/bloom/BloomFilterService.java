package com.shorturl.server.bloom;

import com.shorturl.server.repository.ShortUrlRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Bloom filter service for cache-penetration prevention.
 * <p>
 * Uses Redisson {@link RBloomFilter} (Redis-backed) to quickly reject
 * requests for non-existent short codes before they hit the cache or DB.
 *
 * <h3>Design</h3>
 * <ul>
 *   <li>On startup: populate bloom filter from DB (all existing short codes)</li>
 *   <li>On shorten: add new short code to bloom filter</li>
 *   <li>On resolve: check bloom filter first — if absent, return 404 immediately</li>
 *   <li>False positive rate: ~1% (acceptable — DB will still catch it)</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BloomFilterService {

    private final RedissonClient redissonClient;
    private final ShortUrlRepository repository;

    @Value("${bloom.expected-elements:1000000}")
    private long expectedElements;

    @Value("${bloom.false-positive-rate:0.01}")
    private double falsePositiveRate;

    private static final String BLOOM_KEY = "shorturl:bloom";

    private RBloomFilter<String> bloomFilter;

    /**
     * Initialize the bloom filter on startup.
     * If the filter already exists in Redis, reuse it; otherwise create and populate.
     */
    @PostConstruct
    void init() {
        this.bloomFilter = redissonClient.getBloomFilter(BLOOM_KEY);

        if (bloomFilter.isExists()) {
            log.info("Bloom filter '{}' already exists in Redis, reusing", BLOOM_KEY);
            return;
        }

        // Try to initialize — returns false if another instance initialized it first
        boolean created = bloomFilter.tryInit(expectedElements, falsePositiveRate);
        if (!created) {
            log.info("Bloom filter already initialized by another instance");
            return;
        }

        log.info("Bloom filter '{}' created (expected={}, fpp={}), populating from DB...",
                BLOOM_KEY, expectedElements, falsePositiveRate);

        // Populate from existing database records (paginated to avoid OOM)
        long count = 0;
        try {
            int pageSize = 1000;
            int pageNum = 0;
            var page = repository.findAll(PageRequest.of(pageNum, pageSize));
            while (true) {
                for (var entity : page.getContent()) {
                    bloomFilter.add(entity.getShortCode());
                    count++;
                }
                if (!page.hasNext()) {
                    break;
                }
                page = repository.findAll(page.nextPageable());
            }
        } catch (Exception e) {
            log.warn("Failed to populate bloom filter from DB: {}", e.getMessage());
        }
        log.info("Bloom filter populated with {} existing short codes", count);
    }

    /**
     * Check if a short code might exist.
     *
     * @param shortCode the short code to check
     * @return true if the short code <b>might</b> exist (or the filter is unavailable);
     *         false if it <b>definitely</b> does not exist
     */
    public boolean mightContain(String shortCode) {
        try {
            return bloomFilter.contains(shortCode);
        } catch (Exception e) {
            log.warn("Bloom filter check failed, allowing through: {}", e.getMessage());
            return true; // Fail-open: allow the request to proceed to cache/DB
        }
    }

    /**
     * Add a short code to the bloom filter (called after shortening).
     */
    public void add(String shortCode) {
        try {
            bloomFilter.add(shortCode);
        } catch (Exception e) {
            log.warn("Failed to add {} to bloom filter: {}", shortCode, e.getMessage());
        }
    }
}
