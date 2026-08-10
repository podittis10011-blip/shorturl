package com.shorturl.idgen.service;

import com.shorturl.common.enums.ErrorCode;
import com.shorturl.common.exception.IdGenException;
import com.shorturl.common.exception.ShortUrlException;
import com.shorturl.idgen.model.SegmentAlloc;
import com.shorturl.idgen.repository.SegmentAllocRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Leaf segment ID generator — the core distributed ID algorithm.
 *
 * <h3>Algorithm</h3>
 * <ol>
 *   <li><b>Double-buffer</b>: Two segments — {@code current} (actively handing out IDs)
 *       and {@code buffer} (standby). When current is exhausted, switch to buffer instantly.</li>
 *   <li><b>Async prefetch</b>: After switching, a background thread loads the next segment
 *       from the database so it's ready before the new current runs out.</li>
 *   <li><b>Atomic cursor</b>: Within a segment, IDs are handed out via
 *       {@link AtomicLong#getAndIncrement()} — lock-free, high throughput.</li>
 *   <li><b>DB allocation</b>: {@code UPDATE leaf_alloc SET max_id = max_id + step WHERE biz_tag = ?}
 *       is atomic — guarantees no overlapping ranges across multiple service instances.</li>
 * </ol>
 *
 * <h3>Thread safety</h3>
 * <ul>
 *   <li>{@link ReentrantLock} protects segment switching (rare event)</li>
 *   <li>{@link AtomicLong} for cursor within a segment (hot path, lock-free)</li>
 *   <li>{@code volatile boolean} prevents duplicate prefetch</li>
 * </ul>
 *
 * @see <a href="https://tech.meituan.com/2017/04/21/mt-leaf.html">Meituan Leaf</a>
 */
@Service
@Slf4j
public class SegmentIdGenService {

    private final SegmentAllocRepository repository;
    private final ThreadPoolTaskExecutor executor;
    private final ReentrantLock lock = new ReentrantLock();

    @Value("${segment.step:1000}")
    private int segmentStep;

    private static final String BIZ_TAG = "short_url";

    /** Current segment — actively handing out IDs. */
    private volatile Segment current;

    /** Buffer segment — standby, loaded asynchronously. */
    private volatile Segment buffer;

    /** Guard to prevent concurrent prefetch. */
    private volatile boolean prefetching;

    public SegmentIdGenService(SegmentAllocRepository repository,
                               @Qualifier("idGenExecutor") ThreadPoolTaskExecutor executor) {
        this.repository = repository;
        this.executor = executor;
    }

    /**
     * Initialize on startup: load the first two segments synchronously.
     * This ensures the service is ready to serve immediately after startup.
     */
    @PostConstruct
    public void init() {
        log.info("Initializing Leaf segment ID generator (step={})...", segmentStep);
        this.current = loadSegmentFromDb();
        this.buffer = loadSegmentFromDb();
        log.info("Initialized: current=[{}, {}), buffer=[{}, {})",
                current.start, current.end, buffer.start, buffer.end);
    }

    // ────────────────────────────────────── Public API ──────────────────────────────────────

    /**
     * Get a single globally unique ID.
     *
     * @return a unique positive long ID
     * @throws IdGenException if both current and buffer segments are exhausted
     */
    public long getId() {
        while (true) {
            long id = current.nextId();
            if (id != -1) {
                return id;
            }
            // Current segment exhausted — switch to buffer
            switchToBuffer();
        }
    }

    /**
     * Get a batch of globally unique IDs.
     *
     * @param count number of IDs to generate (1–200)
     * @return list of unique IDs
     */
    public List<Long> getIds(int count) {
        List<Long> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(getId());
        }
        return ids;
    }

    // ─────────────────────────────────── Segment switching ──────────────────────────────────

    /**
     * Switch to the buffer segment and trigger async prefetch.
     * Only one thread performs the switch; others spin-wait on {@link #getId()}.
     */
    private void switchToBuffer() {
        lock.lock();
        try {
            // Double-check: another thread may have already switched
            if (!current.isExhausted()) {
                return;
            }
            if (buffer == null) {
                // Buffer not ready yet — must load synchronously as last resort
                log.warn("Buffer not ready, loading segment synchronously");
                this.current = loadSegmentFromDb();
                triggerAsyncPrefetch();
                return;
            }
            log.info("Switching to buffer segment: [{}, {})", buffer.start, buffer.end);
            this.current = this.buffer;
            this.buffer = null;
            triggerAsyncPrefetch();
        } finally {
            lock.unlock();
        }
    }

    // ─────────────────────────────────── Segment loading ────────────────────────────────────

    /**
     * Load a new ID segment from the database.
     * <p>
     * The atomic UPDATE increments {@code max_id} by {@code step}, and we then
     * read back the new value. The segment covers {@code (newMax - step, newMax]}.
     */
    /**
     * Load a new ID segment from the database.
     * <p>
     * {@code synchronized} prevents concurrent DB calls from the async prefetch
     * thread and the synchronous fallback path in {@link #switchToBuffer()}.
     */
    private synchronized Segment loadSegmentFromDb() {
        int rows = repository.allocateSegment(BIZ_TAG);
        if (rows != 1) {
            throw new ShortUrlException(ErrorCode.ID_GEN_FAILED,
                    "Segment allocation failed: biz_tag='" + BIZ_TAG + "' not found in leaf_alloc table");
        }

        SegmentAlloc alloc = repository.findByBizTag(BIZ_TAG);
        if (alloc == null) {
            throw new ShortUrlException(ErrorCode.ID_GEN_FAILED,
                    "Segment allocation failed: cannot read back after update for biz_tag='" + BIZ_TAG + "'");
        }

        long newMax = alloc.getMaxId();
        int step = alloc.getStep();
        long start = newMax - step;
        long end = newMax;

        log.debug("Loaded segment from DB: [{}, {})", start, end);
        return new Segment(start, end);
    }

    /**
     * Trigger async prefetch of the next buffer segment.
     * The {@code prefetching} flag prevents duplicate prefetch tasks.
     */
    private void triggerAsyncPrefetch() {
        if (prefetching) {
            return;
        }
        prefetching = true;
        CompletableFuture.runAsync(() -> {
            try {
                this.buffer = loadSegmentFromDb();
                log.debug("Async prefetch completed: [{}, {})", buffer.start, buffer.end);
            } catch (Exception e) {
                log.error("Async prefetch failed", e);
                throw new IdGenException("Failed to prefetch ID segment: " + e.getMessage());
            } finally {
                prefetching = false;
            }
        }, executor);
    }

    // ─────────────────────────────────────── Segment ────────────────────────────────────────

    /**
     * A contiguous range of IDs: [{@code start}, {@code end}).
     * {@link AtomicLong} cursor provides lock-free ID handout within the segment.
     */
    static class Segment {
        /** First ID in this segment (inclusive). */
        final long start;
        /** First ID NOT in this segment (exclusive). */
        final long end;
        /** Current handout position. */
        final AtomicLong cursor;

        Segment(long start, long end) {
            this.start = start;
            this.end = end;
            this.cursor = new AtomicLong(start);
        }

        /**
         * Get the next ID from this segment.
         *
         * @return next ID, or -1 if the segment is exhausted
         */
        long nextId() {
            long id = cursor.getAndIncrement();
            return id < end ? id : -1;
        }

        boolean isExhausted() {
            return cursor.get() >= end;
        }
    }
}
