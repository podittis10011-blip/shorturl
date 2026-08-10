package com.shorturl.idgen;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * ID generation service — Leaf segment mode.
 * <p>
 * Runs on port 9090, provides {@code GET /api/idgen/next?count=N}
 * for the main shorturl-server to obtain globally unique IDs.
 */
@SpringBootApplication
@EnableAsync
public class ShortUrlIdGenApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShortUrlIdGenApplication.class, args);
    }
}
