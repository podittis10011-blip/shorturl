package com.shorturl.common.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * ID generation response from idgen service.
 */
public record IdGenResponse(
        List<Long> ids,
        int count
) {
    public static IdGenResponse of(List<Long> ids) {
        return new IdGenResponse(ids, ids.size());
    }
}
