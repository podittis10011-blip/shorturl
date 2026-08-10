package com.shorturl.idgen;

import com.shorturl.idgen.controller.IdGenController;
import com.shorturl.idgen.exception.GlobalExceptionHandler;
import com.shorturl.idgen.service.SegmentIdGenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test for {@link IdGenController}.
 * <p>
 * Uses {@code @WebMvcTest} to load only the web layer, with
 * {@link SegmentIdGenService} mocked.
 */
@WebMvcTest(IdGenController.class)
@Import(GlobalExceptionHandler.class)
@DisplayName("IdGenController slice tests")
class IdGenControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SegmentIdGenService service;

    @Test
    @DisplayName("GET /api/idgen/next — default count=1")
    void testNext_DefaultCount() throws Exception {
        when(service.getIds(1)).thenReturn(List.of(42L));

        mockMvc.perform(get("/api/idgen/next"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ids", hasSize(1)))
                .andExpect(jsonPath("$.ids[0]").value(42))
                .andExpect(jsonPath("$.count").value(1));
    }

    @Test
    @DisplayName("GET /api/idgen/next?count=5 — batch request")
    void testNext_WithCount() throws Exception {
        when(service.getIds(5)).thenReturn(List.of(10L, 11L, 12L, 13L, 14L));

        mockMvc.perform(get("/api/idgen/next?count=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ids", hasSize(5)))
                .andExpect(jsonPath("$.ids[0]").value(10))
                .andExpect(jsonPath("$.ids[4]").value(14))
                .andExpect(jsonPath("$.count").value(5));
    }

    @Test
    @DisplayName("GET /api/idgen/next?count=0 — validation error")
    void testNext_CountTooSmall() throws Exception {
        mockMvc.perform(get("/api/idgen/next?count=0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/idgen/next?count=201 — exceeds max")
    void testNext_CountExceedsMax() throws Exception {
        mockMvc.perform(get("/api/idgen/next?count=201"))
                .andExpect(status().isBadRequest());
    }
}
