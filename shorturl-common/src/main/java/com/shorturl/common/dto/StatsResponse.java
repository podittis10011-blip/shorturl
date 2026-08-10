package com.shorturl.common.dto;

import java.time.LocalDateTime;

/**
 * Short URL statistics response.
 */
public record StatsResponse(
        String shortCode,
        String longUrl,
        long pv,
        long uv,
        long uip,
        LocalDateTime lastAccessAt
) {}
