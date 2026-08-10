package com.shorturl.common.exception;

import com.shorturl.common.enums.ErrorCode;

/**
 * Exception thrown when the provided URL fails validation.
 */
public class InvalidUrlException extends ShortUrlException {

    public InvalidUrlException(String url) {
        super(ErrorCode.INVALID_URL, "Invalid URL: " + url);
    }
}
