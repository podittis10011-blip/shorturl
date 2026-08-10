package com.shorturl.server.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Database entity for short URL mapping.
 * <p>
 * {@code id} is the globally unique ID from the Leaf service,
 * used as the primary key. {@code short_code} is the Base62-encoded
 * version of the ID. {@code long_url_hash} provides idempotency:
 * the same long URL always maps to the same short code.
 */
@Entity
@Table(name = "short_url")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShortUrl {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "short_code", length = 16, nullable = false)
    private String shortCode;

    @Column(name = "long_url", length = 2048, nullable = false)
    private String longUrl;

    @Column(name = "long_url_hash", length = 32, nullable = false)
    private String longUrlHash;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "access_count")
    private Long accessCount;

    @Column(name = "last_access_at")
    private LocalDateTime lastAccessAt;
}
