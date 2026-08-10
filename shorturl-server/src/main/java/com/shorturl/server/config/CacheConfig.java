package com.shorturl.server.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Application configuration: async thread pool, cache beans, Redis.
 */
@Configuration
@EnableAsync
public class CacheConfig {

    /**
     * Dedicated thread pool for single-flight async DB lookups and stats updates.
     */
    @Bean("serverTaskExecutor")
    public Executor serverTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("server-async-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }

    /**
     * Caffeine L1 local cache instance.
     * <p>
     * Uses fixed {@code expireAfterWrite} TTL. Per-entry jitter is not applied
     * because L1 is per-instance local memory — entries are created at different
     * times across the cache's lifetime, so simultaneous expiry is unlikely.
     * Avalanche prevention is handled at the L2 (Redis) level via
     * {@link com.shorturl.server.cache.CompositeCache#jitter}.
     */
    @Bean
    public Cache<String, String> caffeineCache(
            @Value("${cache.l1.max-size:10000}") int maxSize,
            @Value("${cache.l1.ttl-minutes:10}") int ttlMinutes) {
        return Caffeine.newBuilder()
                .maximumSize(maxSize)
                .expireAfterWrite(Duration.ofMinutes(ttlMinutes))
                .recordStats()
                .build();
    }

    /**
     * StringRedisTemplate for L2 cache operations.
     * Spring Boot auto-configures RedisConnectionFactory.
     */
    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }
}
