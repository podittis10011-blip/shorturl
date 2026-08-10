package com.shorturl.idgen;

import com.shorturl.idgen.repository.SegmentAllocRepository;
import com.shorturl.idgen.model.SegmentAlloc;
import com.shorturl.idgen.service.SegmentIdGenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link SegmentIdGenService} — the core Leaf algorithm.
 * <p>
 * Uses Mockito to simulate the database layer so we can test
 * segment switching, prefetch, and concurrency in isolation.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SegmentIdGenService unit tests")
class SegmentIdGenServiceTest {

    @Mock
    private SegmentAllocRepository repository;

    private SegmentIdGenService service;

    /** Atomic counter to simulate DB's auto-increment behavior (thread-safe). */
    private final java.util.concurrent.atomic.AtomicLong simulatedMaxId = new java.util.concurrent.atomic.AtomicLong(0);

    @BeforeEach
    void setUp() {
        // Set up a real ThreadPoolTaskExecutor for async prefetch tests
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();

        service = new SegmentIdGenService(repository, executor);
        // Use a small step for testing
        ReflectionTestUtils.setField(service, "segmentStep", 10);
        simulatedMaxId.set(0);

        // Mock: allocateSegment atomically increments max_id and returns
        // the NEW value so findByBizTag can return the correct per-call value.
        // We use a AtomicLong to ensure thread safety in concurrent tests.
        when(repository.allocateSegment(anyString())).thenAnswer(inv -> {
            simulatedMaxId.addAndGet(10);
            return 1;
        });

        // Mock: findByBizTag returns the current simulated state.
        // NOTE: Because loadSegmentFromDb() is synchronized, each caller
        // sees the value that ITS allocateSegment set, so this is safe.
        when(repository.findByBizTag(anyString())).thenAnswer(inv ->
                new SegmentAlloc("short_url", simulatedMaxId.get(), 10, null));
    }

    @Test
    @DisplayName("Should return sequential IDs starting from 0")
    void testGetId_ReturnsSequentialIds() {
        service.init();

        assertThat(service.getId()).isEqualTo(0L);
        assertThat(service.getId()).isEqualTo(1L);
        assertThat(service.getId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("Should return correct number of IDs in batch")
    void testGetIds_ReturnsCorrectCount() {
        service.init();

        List<Long> ids = service.getIds(5);

        assertThat(ids).hasSize(5);
        assertThat(ids).containsExactly(0L, 1L, 2L, 3L, 4L);
    }

    @Test
    @DisplayName("Should switch to buffer segment when current is exhausted")
    void testGetId_CrossSegment() {
        service.init();

        // Exhaust first segment (10 IDs: 0-9), then buffer (10 IDs: 10-19)
        for (int i = 0; i < 25; i++) {
            long id = service.getId();
            assertThat(id).isEqualTo((long) i);
        }

        // The first two segments (0-9, 10-19) should be exhausted,
        // and async prefetch should have loaded more.
        // Verify that allocateSegment was called more than 2 times (at least 3 segments loaded)
        verify(repository, atLeast(3)).allocateSegment(anyString());
    }

    @Test
    @DisplayName("Should generate unique IDs under concurrent access")
    void testConcurrentGetId_NoDuplicate() throws Exception {
        service.init();

        int threads = 10;
        int idsPerThread = 100;
        Set<Long> allIds = ConcurrentHashMap.newKeySet();
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (int t = 0; t < threads; t++) {
            futures.add(CompletableFuture.runAsync(() -> {
                for (int i = 0; i < idsPerThread; i++) {
                    long id = service.getId();
                    synchronized (allIds) {
                        assertThat(allIds.add(id))
                                .as("Duplicate ID detected: " + id)
                                .isTrue();
                    }
                }
            }));
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        assertThat(allIds).hasSize(threads * idsPerThread);
    }

    @Test
    @DisplayName("Should throw IdGenException when allocation fails")
    void testInit_ThrowsWhenAllocationFails() {
        reset(repository);
        when(repository.allocateSegment(anyString())).thenReturn(0); // 0 rows affected

        assertThatThrownBy(() -> service.init())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("not found");
    }
}
