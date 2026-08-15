package com.shorturl.server.service;

import com.shorturl.common.dto.ShortenResponse;
import com.shorturl.common.exception.InvalidUrlException;
import com.shorturl.common.exception.ShortCodeNotFoundException;
import com.shorturl.common.util.Base62Encoder;
import com.shorturl.server.bloom.BloomFilterService;
import com.shorturl.server.cache.CompositeCache;
import com.shorturl.server.client.IdGenClientService;
import com.shorturl.server.model.ShortUrl;
import com.shorturl.server.repository.ShortUrlRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import org.springframework.util.DigestUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Core business logic for URL shortening and redirect resolution.
 *
 * <h3>Shorten flow</h3>
 * <ol>
 *   <li>Validate URL format</li>
 *   <li>MD5 hash → check idempotency (same URL → same short code)</li>
 *   <li>Fetch unique ID from idgen service</li>
 *   <li>Base62 encode → short code</li>
 *   <li>Persist to DB</li>
 *   <li>Add to bloom filter</li>
 *   <li>Write to L1 + L2 cache</li>
 * </ol>
 *
 * <h3>Redirect / resolve flow</h3>
 * <ol>
 *   <li>Validate short code format</li>
 *   <li>Check bloom filter → reject if definitely absent</li>
 *   <li>Try L1 → L2 → DB (via CompositeCache)</li>
 *   <li>Single-flight: merge concurrent requests for the same short code</li>
 *   <li>Backfill cache on DB hit</li>
 *   <li>Publish access event to Redis Streams for async stats</li>
 * </ol>
 */
@Service
@Slf4j
public class UrlService {

    private final ShortUrlRepository repository;
    private final IdGenClientService idGenClient;
    private final CompositeCache cache;
    private final BloomFilterService bloomFilter;
    private final StatsProducer statsProducer;
    private final Executor executor;
    private final String baseUrl;

    /**
     * Tracks in-flight DB lookups for the single-flight pattern.
     * Key: shortCode, Value: future that will resolve to the long URL (or null).
     */
    private final ConcurrentHashMap<String, CompletableFuture<String>> loadingFutures = new ConcurrentHashMap<>();

    public UrlService(ShortUrlRepository repository,
                      IdGenClientService idGenClient,
                      CompositeCache cache,
                      BloomFilterService bloomFilter,
                      StatsProducer statsProducer,
                      @Qualifier("serverTaskExecutor") Executor executor,
                      @Value("${shorturl.base-url}") String baseUrl) {
        this.repository = repository;
        this.idGenClient = idGenClient;
        this.cache = cache;
        this.bloomFilter = bloomFilter;
        this.statsProducer = statsProducer;
        this.executor = executor;
        this.baseUrl = baseUrl;
    }

    // ───────────────────────────────── Shorten ─────────────────────────────────

    /**
     * Create a short URL for the given long URL.
     * <p>
     * Idempotent: calling this method twice with the same URL returns the same short code.
     *
     * @param longUrl the original long URL
     * @return response containing the short URL and original URL
     * @throws InvalidUrlException if the URL format is invalid
     */
    public ShortenResponse shorten(String longUrl) {
        // 1. Validate URL format
        //进入业务层
        validateUrl(longUrl);

        // 2. Check idempotency: does this URL already have a short code?
        String hash = md5Hex(longUrl);
        var existing = repository.findByLongUrlHash(hash);
        if (existing.isPresent()) {
            log.info("Idempotent hit: URL already shortened as {}", existing.get().getShortCode());
            return toResponse(existing.get());
        }

        // 3. Get unique ID from idgen service
        //调用IDGen
        long id = idGenClient.nextId();

        // 4. Encode to short code
        String shortCode = Base62Encoder.encode(id);

        // 5. Save to database
        ShortUrl entity = ShortUrl.builder()
                .id(id)
                .shortCode(shortCode)
                .longUrl(longUrl)
                .longUrlHash(hash)
                .createdAt(LocalDateTime.now())
                .accessCount(0L)
                .build();

        try {
            //保存MySQL
            repository.save(entity);
        } catch (DataIntegrityViolationException e) {
            // Race condition: another thread created this URL between our check and insert
            log.info("Race condition on insert, re-querying for URL hash: {}", hash);
            //MD5幂等查询
            ShortUrl duplicate = repository.findByLongUrlHash(hash)
                    .orElseThrow(() -> new IllegalStateException("Hash disappeared after unique constraint violation"));
            return toResponse(duplicate);
        }

        // 6. Add to bloom filter (so it's recognized as existing immediately)
        //更新布隆过滤器
        bloomFilter.add(shortCode);

        // 7. Write through to cache (both L1 and L2)
        //写入L1和L2
        cache.put(shortCode, longUrl);

        log.info("Shortened: {} → {} (ID: {})", longUrl, shortCode, id);
        return toResponse(entity);
    }

    // ───────────────────────────────── Redirect ────────────────────────────────

    /**
     * Resolve a short code to its original long URL.
     * <p>
     * Uses bloom filter → composite cache (L1 → L2 → DB) with single-flight
     * protection to prevent cache stampede.
     *
     * @param shortCode the Base62 short code
     * @return the original long URL
     * @throws ShortCodeNotFoundException if the short code doesn't exist
     */
    public String resolve(String shortCode) {
        // 1. Validate short code format
        if (!Base62Encoder.isValid(shortCode)) {
            throw new ShortCodeNotFoundException(shortCode);
        }

        // 2. Bloom filter check — reject if definitely not present
        if (!bloomFilter.mightContain(shortCode)) {
            log.debug("Bloom filter rejected: {}", shortCode);
            throw new ShortCodeNotFoundException(shortCode);
        }

        // 3. Try cache first (L1 → L2)
        String cached = cache.get(shortCode);
        if (cached != null) {
            statsProducer.publishAccess(shortCode);
            return cached;
        }

        // 4. Single-flight: merge concurrent requests
        CompletableFuture<String> future;
        boolean isLoader = false;

        future = loadingFutures.get(shortCode);
        if (future == null) {
            CompletableFuture<String> newFuture = new CompletableFuture<>();
            future = loadingFutures.putIfAbsent(shortCode, newFuture);
            if (future == null) {
                future = newFuture;
                isLoader = true;
            }
        }

        if (isLoader) {
            // This thread is responsible for loading from DB
            try {
                String longUrl = loadFromDb(shortCode);
                if (longUrl != null) {
                    cache.put(shortCode, longUrl);
                    statsProducer.publishAccess(shortCode);
                }
                future.complete(longUrl);
            } catch (Exception e) {
                future.completeExceptionally(e);
            } finally {
                loadingFutures.remove(shortCode);
            }
        }

        // 5. All threads wait on the same future
        try {
            String longUrl = future.get(5, TimeUnit.SECONDS);
            if (longUrl == null) {
                throw new ShortCodeNotFoundException(shortCode);
            }
            return longUrl;
        } catch (TimeoutException e) {
            loadingFutures.remove(shortCode);
            throw new ShortCodeNotFoundException(shortCode);
        } catch (Exception e) {
            if (e.getCause() instanceof ShortCodeNotFoundException) {
                throw (ShortCodeNotFoundException) e.getCause();
            }
            throw new ShortCodeNotFoundException(shortCode);
        }
    }

    // ─────────────────────────────── Private helpers ────────────────────────────

    /**
     * Load the long URL from the database by short code.
     */
    private String loadFromDb(String shortCode) {
        return repository.findByShortCode(shortCode)
                .map(ShortUrl::getLongUrl)
                .orElse(null);
    }

    /**
     * Validate that the given string is a well-formed absolute URL.
     */
    private void validateUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new InvalidUrlException(url);
        }
        try {
            URI uri = new URI(url);
            if (!uri.isAbsolute()) {
                throw new InvalidUrlException(url);
            }
        } catch (URISyntaxException e) {
            throw new InvalidUrlException(url);
        }
    }

    /**
     * Compute the MD5 hex digest of a string.
     */
    private String md5Hex(String input) {
        return DigestUtils.md5DigestAsHex(input.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Build a ShortenResponse from an entity.
     */
    private ShortenResponse toResponse(ShortUrl entity) {
        return new ShortenResponse(baseUrl + "/" + entity.getShortCode(), entity.getLongUrl());
    }
}
