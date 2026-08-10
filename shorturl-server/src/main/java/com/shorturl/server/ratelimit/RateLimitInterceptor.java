package com.shorturl.server.ratelimit;

import com.shorturl.common.exception.RateLimitExceededException;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;

/**
 * Rate limiting interceptor using Bucket4j with Redis backend.
 * <p>
 * Each IP address gets a token bucket. Buckets are shared across all
 * server instances via Redis, so the limit is truly distributed.
 *
 * <h3>Algorithm</h3>
 * Token bucket: refills at a fixed rate. If the bucket is empty,
 * the request is rejected with HTTP 429.
 */
@Component
@Slf4j
public class RateLimitInterceptor implements HandlerInterceptor, DisposableBean {

    private final ProxyManager<String> proxyManager;
    private final BucketConfiguration bucketConfiguration;
    private final RedisClient redisClient;
    private final StatefulRedisConnection<String, byte[]> connection;

    public RateLimitInterceptor(
            @Value("${spring.data.redis.host:localhost}") String redisHost,
            @Value("${spring.data.redis.port:6379}") int redisPort,
            @Value("${rate-limit.capacity:20}") long capacity,
            @Value("${rate-limit.refill-tokens:10}") long refillTokens,
            @Value("${rate-limit.refill-seconds:60}") long refillSeconds) {

        this.redisClient = RedisClient.create("redis://" + redisHost + ":" + redisPort);
        this.connection = redisClient.connect(
                RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));

        this.proxyManager = LettuceBasedProxyManager.builderFor(connection)
                .withExpirationStrategy(
                        ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(
                                Duration.ofSeconds(refillSeconds * 2)))
                .build();

        this.bucketConfiguration = BucketConfiguration.builder()
                .addLimit(limit -> limit.capacity(capacity)
                        .refillGreedy(refillTokens, Duration.ofSeconds(refillSeconds)))
                .build();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) {
        String clientIp = getClientIp(request);
        Bucket bucket = proxyManager.builder().build(clientIp, () -> bucketConfiguration);

        if (bucket.tryConsume(1)) {
            long remaining = bucket.getAvailableTokens();
            response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
            return true;
        }

        log.warn("Rate limit exceeded for IP: {}", clientIp);
        throw new RateLimitExceededException();
    }

    @Override
    public void destroy() {
        log.info("Shutting down rate limiter Redis connection");
        try {
            connection.close();
        } catch (Exception e) {
            log.warn("Error closing Lettuce connection: {}", e.getMessage());
        }
        try {
            redisClient.shutdown();
        } catch (Exception e) {
            log.warn("Error shutting down Redis client: {}", e.getMessage());
        }
    }

    /**
     * Extract the real client IP, accounting for reverse proxies.
     */
    private String getClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isBlank()) {
            return xRealIp.trim();
        }
        return request.getRemoteAddr();
    }
}
