package com.shorturl.common.exception;

import com.shorturl.common.enums.ErrorCode;
import lombok.Getter;

/**
 * Base exception for short URL application.
 * Each thrown exception carries a structured ErrorCode for the global exception handler.
 */
@Getter
public class ShortUrlException extends RuntimeException {

    private final ErrorCode errorCode;

    public ShortUrlException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public ShortUrlException(ErrorCode errorCode, String detail) {
        super(detail);
        this.errorCode = errorCode;
    }

    public ShortUrlException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.getMessage(), cause);
        this.errorCode = errorCode;
    }
}
