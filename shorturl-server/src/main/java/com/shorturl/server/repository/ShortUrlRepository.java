package com.shorturl.server.repository;

import com.shorturl.server.model.ShortUrl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Repository for {@link ShortUrl} entity.
 * <p>
 * Key queries:
 * <ul>
 *   <li>{@link #findByShortCode(String)} — redirect lookup</li>
 *   <li>{@link #findByLongUrlHash(String)} — idempotency check</li>
 *   <li>{@link #updateAccessStats} — increment access counter</li>
 * </ul>
 */
@Repository
public interface ShortUrlRepository extends JpaRepository<ShortUrl, Long> {

    /**
     * Find a short URL by its short code (for redirect).
     */
    Optional<ShortUrl> findByShortCode(String shortCode);

    /**
     * Find a short URL by the MD5 hash of the long URL (for idempotency).
     */
    Optional<ShortUrl> findByLongUrlHash(String longUrlHash);

    /**
     * Atomically increment the access counter and update last access time.
     */
    @Modifying
    @Transactional
    @Query(value = "UPDATE short_url SET access_count = access_count + 1, last_access_at = :now WHERE id = :id", nativeQuery = true)
    int updateAccessStats(@Param("id") Long id, @Param("now") LocalDateTime now);
}
