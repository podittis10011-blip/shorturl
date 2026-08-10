package com.shorturl.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Short URL main server — shorten, redirect, cache, rate limit, stats.
 * <p>
 * Runs on port 8080 (configurable via {@code SERVER_PORT}).
 * Depends on shorturl-idgen (port 9090) for unique ID generation.
 */
@SpringBootApplication
public class ShortUrlServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShortUrlServerApplication.class, args);
    }
}
