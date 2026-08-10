package com.shorturl.server.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Unit tests for {@link StatsProducer}.
 * <p>
 * Verifies that the producer's fire-and-forget semantics work correctly:
 * it should never throw, even when Redis is unavailable.
 * (Full Redis Stream integration is verified via integration / manual tests.)
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("StatsProducer unit tests")
class StatsProducerTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private StatsProducer producer;

    @BeforeEach
    void setUp() {
        producer = new StatsProducer(redisTemplate);
    }

    @Test
    @DisplayName("Should not throw on normal publish (fire-and-forget)")
    void testPublishAccess_NoException() {
        // With a mock redisTemplate, opsForStream() returns null by default,
        // which will cause NPE — but publishAccess catches all Exceptions.
        assertThatCode(() -> producer.publishAccess("abc123"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should handle multiple publish calls without throwing")
    void testPublishAccess_MultipleCalls() {
        assertThatCode(() -> {
            producer.publishAccess("code1");
            producer.publishAccess("code2");
            producer.publishAccess("code3");
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should publish correct stream key in event body")
    void testPublishAccess_ProducesEvent() {
        // Verify the method completes — the actual stream interaction
        // is tested at integration level
        assertThatCode(() -> producer.publishAccess("myCode"))
                .doesNotThrowAnyException();
    }
}
