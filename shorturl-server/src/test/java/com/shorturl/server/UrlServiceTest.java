package com.shorturl.server;

import com.shorturl.common.exception.InvalidUrlException;
import com.shorturl.common.exception.ShortCodeNotFoundException;
import com.shorturl.server.cache.CompositeCache;
import com.shorturl.server.client.IdGenClientService;
import com.shorturl.server.model.ShortUrl;
import com.shorturl.server.repository.ShortUrlRepository;
import com.shorturl.server.service.UrlService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link UrlService}.
 * <p>
 * Mocks all dependencies (repository, idGen client, cache) to test
 * the core shorten/redirect logic in isolation.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("UrlService unit tests")
class UrlServiceTest {

    @Mock
    private ShortUrlRepository repository;

    @Mock
    private IdGenClientService idGenClient;

    @Mock
    private CompositeCache cache;

    private UrlService urlService;

    private static final String BASE_URL = "http://localhost:8080";

    @BeforeEach
    void setUp() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();

        urlService = new UrlService(repository, idGenClient, cache, executor, BASE_URL);
    }

    // ─────────────────────────── Shorten tests ───────────────────────────

    @Test
    @DisplayName("Should create short URL for valid long URL")
    void testShorten_ValidUrl() {
        when(repository.findByLongUrlHash(anyString())).thenReturn(Optional.empty());
        when(idGenClient.nextId()).thenReturn(1L);

        var response = urlService.shorten("https://example.com");

        assertThat(response.shortUrl()).isEqualTo(BASE_URL + "/1");
        assertThat(response.originalUrl()).isEqualTo("https://example.com");
        verify(repository).save(any(ShortUrl.class));
        verify(cache).put(eq("1"), eq("https://example.com"));
    }

    @Test
    @DisplayName("Should return existing short code for duplicate URL (idempotency)")
    void testShorten_Idempotent() {
        ShortUrl existing = ShortUrl.builder()
                .id(42L).shortCode("G").longUrl("https://example.com")
                .longUrlHash("abc123").accessCount(0L).build();
        when(repository.findByLongUrlHash(anyString())).thenReturn(Optional.of(existing));

        var response = urlService.shorten("https://example.com");

        assertThat(response.shortUrl()).isEqualTo(BASE_URL + "/G");
        verify(idGenClient, never()).nextId(); // Should NOT call idgen
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Should reject null or blank URL")
    void testShorten_NullUrl() {
        assertThatThrownBy(() -> urlService.shorten(null))
                .isInstanceOf(InvalidUrlException.class);
    }

    @Test
    @DisplayName("Should reject invalid URL format")
    void testShorten_InvalidFormat() {
        assertThatThrownBy(() -> urlService.shorten("not-a-valid-url"))
                .isInstanceOf(InvalidUrlException.class);
    }

    @Test
    @DisplayName("Should encode ID to Base62 short code")
    void testShorten_Base62Encoding() {
        when(repository.findByLongUrlHash(anyString())).thenReturn(Optional.empty());
        when(idGenClient.nextId()).thenReturn(10L); // Base62: "a"

        var response = urlService.shorten("https://test.com");

        assertThat(response.shortUrl()).isEqualTo(BASE_URL + "/a");
    }

    // ─────────────────────────── Resolve tests ───────────────────────────

    @Test
    @DisplayName("Should resolve short code from cache")
    void testResolve_CacheHit() {
        when(cache.get("abc")).thenReturn("https://example.com");
        // recordAccessByShortCode queries DB for stats update
        ShortUrl entity = ShortUrl.builder()
                .id(1L).shortCode("abc").longUrl("https://example.com")
                .longUrlHash("hash").accessCount(0L).build();
        when(repository.findByShortCode("abc")).thenReturn(Optional.of(entity));

        String longUrl = urlService.resolve("abc");

        assertThat(longUrl).isEqualTo("https://example.com");
        // DB lookup only for access stats, not for URL resolution
        verify(repository).findByShortCode("abc");
    }

    @Test
    @DisplayName("Should resolve short code from database on cache miss")
    void testResolve_DbLookup() {
        when(cache.get("abc")).thenReturn(null);
        ShortUrl entity = ShortUrl.builder()
                .id(1L).shortCode("abc").longUrl("https://example.com")
                .longUrlHash("hash").accessCount(0L).build();
        when(repository.findByShortCode("abc")).thenReturn(Optional.of(entity));

        String longUrl = urlService.resolve("abc");

        assertThat(longUrl).isEqualTo("https://example.com");
        verify(cache).put("abc", "https://example.com");
    }

    @Test
    @DisplayName("Should throw exception for non-existent short code")
    void testResolve_NotFound() {
        when(cache.get("xyz")).thenReturn(null);
        when(repository.findByShortCode("xyz")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> urlService.resolve("xyz"))
                .isInstanceOf(ShortCodeNotFoundException.class);
    }

    @Test
    @DisplayName("Should reject invalid short code characters")
    void testResolve_InvalidCharacters() {
        assertThatThrownBy(() -> urlService.resolve("has spaces!"))
                .isInstanceOf(ShortCodeNotFoundException.class);
    }
}
