package com.shorturl.common.enums;

import lombok.Getter;

/**
 * Unified error codes for the application.
 */
@Getter
public enum ErrorCode {

    // 400 — Client errors
    INVALID_ARGUMENT(40000, "Invalid argument"),
    INVALID_URL(40001, "Invalid URL format"),
    SHORT_CODE_NOT_FOUND(40002, "Short code not found"),
    URL_TOO_LONG(40003, "URL exceeds maximum length of 2048 characters"),

    // 429 — Rate limit
    RATE_LIMIT_EXCEEDED(42901, "Too many requests, please try again later"),

    // 500 — Server errors
    ID_GEN_FAILED(50001, "Failed to generate unique ID, please retry"),
    INTERNAL_ERROR(50002, "Internal server error"),
    ID_GEN_SERVICE_UNAVAILABLE(50003, "ID generation service unavailable");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
