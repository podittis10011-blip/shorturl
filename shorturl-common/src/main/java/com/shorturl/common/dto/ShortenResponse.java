package com.shorturl.common.dto;

/**
 * Shorten URL response DTO.
 */
public record ShortenResponse(
        String shortUrl,
        String originalUrl
) {}
