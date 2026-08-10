package com.shorturl.server.controller;

import com.shorturl.common.dto.StatsResponse;
import com.shorturl.common.exception.ShortCodeNotFoundException;
import com.shorturl.common.util.Base62Encoder;
import com.shorturl.server.model.ShortUrl;
import com.shorturl.server.repository.ShortUrlRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for short URL statistics.
 *
 * <h3>Endpoints</h3>
 * <ul>
 *   <li>{@code GET /api/stats/{shortCode}} — view access statistics for a short URL</li>
 * </ul>
 */
@RestController
@RequiredArgsConstructor
@Slf4j
public class StatsController {

    private final ShortUrlRepository repository;

    /**
     * Get access statistics for a short URL.
     * <p>
     * Note: UV (unique visitors) and UIP (unique IPs) currently return 0
     * because they require additional tracking infrastructure (Redis HyperLogLog
     * or a separate access log table). These fields are reserved for future use.
     *
     * @param shortCode the Base62 short code
     * @return statistics including PV, UV, UIP, and last access time
     */
    @GetMapping("/api/stats/{shortCode}")
    public StatsResponse stats(@PathVariable String shortCode) {
        log.info("Stats request: {}", shortCode);

        if (!Base62Encoder.isValid(shortCode)) {
            throw new ShortCodeNotFoundException(shortCode);
        }

        ShortUrl entity = repository.findByShortCode(shortCode)
                .orElseThrow(() -> new ShortCodeNotFoundException(shortCode));

        return new StatsResponse(
                entity.getShortCode(),
                entity.getLongUrl(),
                entity.getAccessCount() != null ? entity.getAccessCount() : 0L,
                0L,   // UV: reserved for Redis HyperLogLog tracking
                0L,   // UIP: reserved for Redis HyperLogLog tracking
                entity.getLastAccessAt()
        );
    }
}
