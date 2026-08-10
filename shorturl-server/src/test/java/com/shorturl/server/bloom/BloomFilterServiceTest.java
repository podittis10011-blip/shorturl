package com.shorturl.server.bloom;

import com.shorturl.server.model.ShortUrl;
import com.shorturl.server.repository.ShortUrlRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link BloomFilterService}.
 * <p>
 * Mocks Redisson RBloomFilter and ShortUrlRepository to test
 * bloom filter logic in isolation.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("BloomFilterService unit tests")
class BloomFilterServiceTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private ShortUrlRepository repository;

    @Mock
    private RBloomFilter<String> rBloomFilter;

    private BloomFilterService service;

    @BeforeEach
    void setUp() {
        // Don't call init() — manually inject the RBloomFilter to avoid
        // @PostConstruct complexities. init() is tested separately.
        service = new BloomFilterService(redissonClient, repository);
        ReflectionTestUtils.setField(service, "expectedElements", 1000000L);
        ReflectionTestUtils.setField(service, "falsePositiveRate", 0.01);
        // Inject the mock bloom filter directly into the private field
        ReflectionTestUtils.setField(service, "bloomFilter", rBloomFilter);
    }

    // ─────────────────────────── mightContain tests ───────────────────────────

    @Test
    @DisplayName("mightContain should return true when bloom filter contains the code")
    void testMightContain_True() {
        when(rBloomFilter.contains("abc")).thenReturn(true);
        assertThat(service.mightContain("abc")).isTrue();
    }

    @Test
    @DisplayName("mightContain should return false when bloom filter does not contain the code")
    void testMightContain_False() {
        when(rBloomFilter.contains("xyz")).thenReturn(false);
        assertThat(service.mightContain("xyz")).isFalse();
    }

    @Test
    @DisplayName("mightContain should return true (fail-open) on Redis exception")
    void testMightContain_FailOpen() {
        when(rBloomFilter.contains(anyString()))
                .thenThrow(new RuntimeException("Redis unavailable"));
        // Fail-open: allow request through to cache/DB
        assertThat(service.mightContain("abc")).isTrue();
    }

    // ─────────────────────────── add tests ───────────────────────────

    @Test
    @DisplayName("add should delegate to RBloomFilter.add")
    void testAdd_Success() {
        service.add("newCode");
        verify(rBloomFilter).add("newCode");
    }

    @Test
    @DisplayName("add should not throw on Redis exception")
    void testAdd_FailSilent() {
        doThrow(new RuntimeException("Redis unavailable"))
                .when(rBloomFilter).add(anyString());
        // Should not throw — exception swallowed silently
        service.add("newCode");
    }

    // ─────────────────────────── init tests ───────────────────────────

    @Test
    @DisplayName("init should reuse existing bloom filter in Redis")
    void testInit_ReusesExisting() {
        // Need a fresh service without the manually injected rBloomFilter
        BloomFilterService freshService = new BloomFilterService(redissonClient, repository);
        ReflectionTestUtils.setField(freshService, "expectedElements", 1000000L);
        ReflectionTestUtils.setField(freshService, "falsePositiveRate", 0.01);

        doReturn(rBloomFilter).when(redissonClient).getBloomFilter("shorturl:bloom");
        when(rBloomFilter.isExists()).thenReturn(true);

        freshService.init();

        verify(rBloomFilter, never()).tryInit(anyLong(), anyDouble());
        verify(repository, never()).findAll();
    }

    @Test
    @DisplayName("init should create and populate bloom filter from DB when not exists")
    void testInit_CreatesAndPopulates() {
        BloomFilterService freshService = new BloomFilterService(redissonClient, repository);
        ReflectionTestUtils.setField(freshService, "expectedElements", 1000000L);
        ReflectionTestUtils.setField(freshService, "falsePositiveRate", 0.01);

        doReturn(rBloomFilter).when(redissonClient).getBloomFilter("shorturl:bloom");
        when(rBloomFilter.isExists()).thenReturn(false);
        when(rBloomFilter.tryInit(1000000L, 0.01)).thenReturn(true);
        ShortUrl entity = ShortUrl.builder()
                .id(1L).shortCode("abc").longUrl("https://example.com")
                .longUrlHash("hash").accessCount(0L).build();
        when(repository.findAll(PageRequest.of(0, 1000)))
                .thenReturn(new PageImpl<>(List.of(entity), PageRequest.of(0, 1000), 1));

        freshService.init();

        verify(rBloomFilter).tryInit(1000000L, 0.01);
        verify(rBloomFilter).add("abc");
    }

    @Test
    @DisplayName("init should handle DB population errors gracefully")
    void testInit_DbErrorGraceful() {
        BloomFilterService freshService = new BloomFilterService(redissonClient, repository);
        ReflectionTestUtils.setField(freshService, "expectedElements", 1000000L);
        ReflectionTestUtils.setField(freshService, "falsePositiveRate", 0.01);

        doReturn(rBloomFilter).when(redissonClient).getBloomFilter("shorturl:bloom");
        when(rBloomFilter.isExists()).thenReturn(false);
        when(rBloomFilter.tryInit(1000000L, 0.01)).thenReturn(true);
        when(repository.findAll(PageRequest.of(0, 1000)))
                .thenThrow(new RuntimeException("DB unavailable"));

        // Should not throw — continues with empty bloom filter
        freshService.init();

        verify(rBloomFilter).tryInit(1000000L, 0.01);
    }
}
