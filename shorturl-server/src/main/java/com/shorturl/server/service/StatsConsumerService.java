package com.shorturl.server.service;

import com.shorturl.server.repository.ShortUrlRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Redis Streams consumer — reads access events in batches and updates the database.
 * <p>
 * Runs on a fixed schedule (every 5 seconds). Each poll reads up to 100 pending
 * events from the stream and updates access counters in the database.
 * <p>
 * Consumer group: "shorturl-stats-group"
 */
@Service
@Slf4j
public class StatsConsumerService {

    private final StringRedisTemplate redisTemplate;
    private final ShortUrlRepository repository;

    private static final String STREAM_KEY = "shorturl:stats:access";
    private static final String GROUP_NAME = "shorturl-stats-group";
    private final String consumerName;

    public StatsConsumerService(StringRedisTemplate redisTemplate,
                                 ShortUrlRepository repository) {
        this.redisTemplate = redisTemplate;
        this.repository = repository;
        this.consumerName = "stats-consumer-" + resolveHostname();
        initConsumerGroup();
    }

    private static String resolveHostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return UUID.randomUUID().toString().substring(0, 8);
        }
    }

    private void initConsumerGroup() {
        try {
            redisTemplate.opsForStream().createGroup(STREAM_KEY, GROUP_NAME);
        } catch (Exception e) {
            // Stream or group already exists — this is expected on restart
            log.debug("Consumer group '{}' already exists: {}", GROUP_NAME, e.getMessage());
        }
    }

    /**
     * Poll the stream every 5 seconds and batch-update access stats.
     */
    @Scheduled(fixedDelay = 5000)
    public void consume() {
        try {
            List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream()
                    .read(Consumer.from(GROUP_NAME, consumerName),
                            StreamReadOptions.empty().count(100).block(Duration.ofSeconds(2)),
                            StreamOffset.create(STREAM_KEY, ReadOffset.lastConsumed()));

            if (records == null || records.isEmpty()) {
                return;
            }

            log.debug("Processing {} access events from stream", records.size());

            for (MapRecord<String, Object, Object> record : records) {
                processRecord(record);
            }

            // Acknowledge and delete processed messages
            for (MapRecord<String, Object, Object> record : records) {
                redisTemplate.opsForStream().acknowledge(STREAM_KEY, GROUP_NAME,
                        record.getId().getValue());
                redisTemplate.opsForStream().delete(STREAM_KEY, record.getId().getValue());
            }
        } catch (Exception e) {
            log.warn("Error consuming stats events: {}", e.getMessage());
        }
    }

    private void processRecord(MapRecord<String, Object, Object> record) {
        Map<Object, Object> body = record.getValue();
        String shortCode = String.valueOf(body.get("shortCode"));

        repository.findByShortCode(shortCode).ifPresent(entity -> {
            repository.updateAccessStats(entity.getId(), LocalDateTime.now());
            log.debug("Access stats updated for: {}", shortCode);
        });
    }
}
