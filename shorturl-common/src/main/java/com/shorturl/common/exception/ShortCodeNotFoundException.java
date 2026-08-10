package com.shorturl.common.exception;

import com.shorturl.common.enums.ErrorCode;

/**
 * Exception thrown when a short code is not found in the system.
 */
public class ShortCodeNotFoundException extends ShortUrlException {

    public ShortCodeNotFoundException(String shortCode) {
        super(ErrorCode.SHORT_CODE_NOT_FOUND, "Short code not found: " + shortCode);
    }
}
