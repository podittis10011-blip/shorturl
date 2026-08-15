package com.shorturl.server.controller;

import com.shorturl.common.dto.ShortenRequest;
import com.shorturl.common.dto.ShortenResponse;
import com.shorturl.server.service.UrlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * REST controller for short URL operations.
 *
 * <h3>Endpoints</h3>
 * <ul>
 *   <li>{@code POST /api/shorten} — create a short URL</li>
 *   <li>{@code GET /{shortCode}} — redirect to the original URL</li>
 * </ul>
 */
@RestController
@RequiredArgsConstructor
@Slf4j
public class UrlController {

    private final UrlService urlService;

    /**
     * Create a short URL.
     *
     * @param request the original URL to shorten
     * @return the generated short URL and original URL
     */
    @PostMapping("/api/shorten")
    public ResponseEntity<ShortenResponse> shorten(@Valid @RequestBody ShortenRequest request) {
        log.info("Shorten request: {}", request.url());
        //request已完成JSON转换和参数校验
        ShortenResponse response = urlService.shorten(request.url());
        return ResponseEntity.ok(response);
    }

    /**
     * Redirect to the original URL for a given short code.
     * <p>
     * Returns HTTP 302 Found with the Location header set to the original URL.
     *
     * @param shortCode the Base62 short code
     * @return 302 redirect, or 404 if not found
     */
    @GetMapping("/{shortCode}")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode) {
        log.info("Redirect request: {}", shortCode);
        String longUrl = urlService.resolve(shortCode);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, longUrl)
                .build();
    }
}
