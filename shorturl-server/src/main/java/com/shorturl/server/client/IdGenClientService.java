package com.shorturl.server.client;

import com.shorturl.common.dto.IdGenResponse;
import com.shorturl.common.enums.ErrorCode;
import com.shorturl.common.exception.ShortUrlException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Client for the shorturl-idgen service.
 * <p>
 * Uses Spring 6 {@link RestClient} (successor to RestTemplate) to call
 * {@code GET /api/idgen/next?count=1} on the ID generation service.
 * <p>
 * Includes simple retry logic: up to 3 attempts with exponential backoff
 * if the idgen service is temporarily unavailable.
 */
@Service
@Slf4j
public class IdGenClientService {

    private final RestClient restClient;
    private final String baseUrl;

    private static final int MAX_RETRIES = 3;
    private static final long INITIAL_BACKOFF_MS = 100;

    public IdGenClientService(RestClient.Builder builder,
                              @Value("${idgen.service.url}") String baseUrl) {
        this.baseUrl = baseUrl;
        this.restClient = builder
                .baseUrl(baseUrl)
                .build();
    }

    /**
     * Fetch a single globally unique ID from the idgen service.
     *
     * @return a unique positive long ID
     * @throws ShortUrlException if the idgen service is unavailable after retries
     */
    public long nextId() {
        Exception lastException = null;

        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            try {
                //实际发送HTTP请求
                IdGenResponse response = restClient.get()
                        .uri("/api/idgen/next?count=1")
                        .retrieve()
                        .onStatus(status -> !status.is2xxSuccessful(), (req, resp) -> {
                            throw new ShortUrlException(ErrorCode.ID_GEN_SERVICE_UNAVAILABLE,
                                    "ID generation service returned HTTP " + resp.getStatusCode());
                        })
                        .body(IdGenResponse.class);

                if (response != null && response.ids() != null && !response.ids().isEmpty()) {
                    long id = response.ids().get(0);
                    log.debug("Obtained ID from idgen: {}", id);
                    return id;
                }

                throw new ShortUrlException(ErrorCode.ID_GEN_SERVICE_UNAVAILABLE,
                        "ID generation service returned empty response");
            } catch (ShortUrlException e) {
                throw e; // Don't retry on our own exceptions
            } catch (Exception e) {
                lastException = e;
                if (attempt < MAX_RETRIES - 1) {
                    long backoff = INITIAL_BACKOFF_MS * (1L << attempt);
                    log.warn("ID generation failed (attempt {}/{}), retrying in {}ms: {}",
                            attempt + 1, MAX_RETRIES, backoff, e.getMessage());
                    try {
                        Thread.sleep(backoff);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new ShortUrlException(ErrorCode.ID_GEN_SERVICE_UNAVAILABLE,
                                "Interrupted while waiting to retry ID generation");
                    }
                }
            }
        }

        log.error("ID generation failed after {} attempts", MAX_RETRIES, lastException);
        throw new ShortUrlException(ErrorCode.ID_GEN_SERVICE_UNAVAILABLE,
                "ID generation service unavailable at " + baseUrl + " after " + MAX_RETRIES + " attempts");
    }
}
