package com.shorturl.server.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Redis Streams producer — publishes access events for async processing.
 * <p>
 * Instead of writing access stats directly to the database (which would
 * slow down the redirect), we push events to a Redis Stream. A separate
 * consumer ({@link StatsConsumerService}) reads them in batches and
 * updates the database.
 */
@Service
@Slf4j
public class StatsProducer {

    private final StringRedisTemplate redisTemplate;

    private static final String STREAM_KEY = "shorturl:stats:access";

    public StatsProducer(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Publish an access event to the Redis Stream.
     * <p>
     * This is fire-and-forget — the producer doesn't wait for
     * the event to be consumed.
     *
     * @param shortCode the short code that was accessed
     */
    public void publishAccess(String shortCode) {
        try {
            Map<String, String> body = Map.of(
                    "shortCode", shortCode,
                    "timestamp", String.valueOf(System.currentTimeMillis())
            );

            // XADD shorturl:stats:access * shortCode <code> timestamp <ts>
            ObjectRecord<String, Map<String, String>> record = StreamRecords
                    .newRecord()
                    .ofObject(body)
                    .withStreamKey(STREAM_KEY);

            redisTemplate.opsForStream().add(record);
            log.debug("Access event published to stream for: {}", shortCode);
        } catch (Exception e) {
            log.warn("Failed to publish access event for {}: {}", shortCode, e.getMessage());
        }
    }
}
