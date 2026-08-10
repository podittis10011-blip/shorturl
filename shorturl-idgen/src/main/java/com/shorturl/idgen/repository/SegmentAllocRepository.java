package com.shorturl.idgen.repository;

import com.shorturl.idgen.model.SegmentAlloc;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repository for Leaf segment allocation.
 * <p>
 * The key operation is {@link #allocateSegment(String)} which atomically
 * increments {@code max_id} by {@code step} in a single UPDATE statement.
 * This guarantees no two service instances ever receive overlapping ID ranges.
 */
@Repository
public interface SegmentAllocRepository extends JpaRepository<SegmentAlloc, String> {

    SegmentAlloc findByBizTag(String bizTag);

    /**
     * Atomically allocate a new ID segment.
     * <p>
     * UPDATE leaf_alloc SET max_id = max_id + step WHERE biz_tag = ?
     * <p>
     * The {@code max_id} after update is the INCLUSIVE upper bound of the new segment.
     * The segment range is {@code (max_id - step, max_id]}.
     *
     * @param bizTag business tag (e.g. "short_url")
     * @return number of rows affected (1 = success, 0 = tag not found)
     */
    @Modifying
    @Transactional
    @Query(value = "UPDATE leaf_alloc SET max_id = max_id + step WHERE biz_tag = :tag", nativeQuery = true)
    int allocateSegment(@Param("tag") String bizTag);
}
