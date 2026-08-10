package com.shorturl.idgen.controller;

import com.shorturl.common.dto.IdGenResponse;
import com.shorturl.idgen.service.SegmentIdGenService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for ID generation.
 * <p>
 * Single endpoint: {@code GET /api/idgen/next?count=N}
 * <p>
 * Count is capped at 200 to prevent a single client from exhausting a segment
 * too quickly and causing frequent DB allocations.
 */
@RestController
@RequestMapping("/api/idgen")
@RequiredArgsConstructor
@Slf4j
@Validated
public class IdGenController {

    private final SegmentIdGenService service;

    /**
     * Generate globally unique IDs.
     *
     * @param count number of IDs (1–200, default 1)
     * @return ID list with count
     */
    @GetMapping("/next")
    public ResponseEntity<IdGenResponse> next(
            @RequestParam(name = "count", defaultValue = "1")
            @Min(1) @Max(200) int count) {
        log.debug("ID generation request: count={}", count);
        List<Long> ids = service.getIds(count);
        IdGenResponse response = IdGenResponse.of(ids);
        log.debug("Generated {} IDs: [{}, {}]",
                count, ids.get(0), ids.get(ids.size() - 1));
        return ResponseEntity.ok(response);
    }
}
