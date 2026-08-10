package com.shorturl.common.exception;

import com.shorturl.common.enums.ErrorCode;

/**
 * Exception thrown when ID generation fails.
 */
public class IdGenException extends ShortUrlException {

    public IdGenException(String detail) {
        super(ErrorCode.ID_GEN_FAILED, detail);
    }

    public IdGenException(Throwable cause) {
        super(ErrorCode.ID_GEN_FAILED, cause);
    }
}
