package com.shorturl.common.exception;

import com.shorturl.common.enums.ErrorCode;

/**
 * Exception thrown when rate limit is exceeded.
 */
public class RateLimitExceededException extends ShortUrlException {

    public RateLimitExceededException() {
        super(ErrorCode.RATE_LIMIT_EXCEEDED);
    }
}
