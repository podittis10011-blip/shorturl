package com.shorturl.server;

import com.shorturl.common.dto.ShortenResponse;
import com.shorturl.server.controller.UrlController;
import com.shorturl.server.exception.GlobalExceptionHandler;
import com.shorturl.server.service.UrlService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Slice test for {@link UrlController}.
 * <p>
 * Uses {@code @WebMvcTest} to load only the web layer, with
 * {@link UrlService} mocked. Validates HTTP status codes,
 * response body, and Location headers.
 */
@WebMvcTest(UrlController.class)
@Import(GlobalExceptionHandler.class)
@DisplayName("UrlController slice tests")
class UrlControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UrlService urlService;

    // ─────────────────────────── POST /api/shorten ───────────────────────

    @Test
    @DisplayName("POST /api/shorten — valid URL returns 200")
    void testShorten_ValidUrl() throws Exception {
        when(urlService.shorten("https://example.com"))
                .thenReturn(new ShortenResponse("http://localhost:8080/1", "https://example.com"));

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortUrl").value("http://localhost:8080/1"))
                .andExpect(jsonPath("$.originalUrl").value("https://example.com"));
    }

    @Test
    @DisplayName("POST /api/shorten — blank URL returns 400")
    void testShorten_BlankUrl() throws Exception {
        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/shorten — missing body returns 400")
    void testShorten_MissingBody() throws Exception {
        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    // ─────────────────────────── GET /{shortCode} ────────────────────────

    @Test
    @DisplayName("GET /{shortCode} — found returns 302 with Location header")
    void testRedirect_Found() throws Exception {
        when(urlService.resolve("abc")).thenReturn("https://example.com");

        mockMvc.perform(get("/abc"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com"));
    }

    @Test
    @DisplayName("GET /{shortCode} — not found returns 404")
    void testRedirect_NotFound() throws Exception {
        when(urlService.resolve("notfound"))
                .thenThrow(new com.shorturl.common.exception.ShortCodeNotFoundException("notfound"));

        mockMvc.perform(get("/notfound"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40002));
    }
}
