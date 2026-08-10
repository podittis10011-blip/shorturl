package com.shorturl.idgen;

import com.shorturl.idgen.model.SegmentAlloc;
import com.shorturl.idgen.repository.SegmentAllocRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Slice test for {@link SegmentAllocRepository}.
 * <p>
 * Uses {@code @DataJpaTest} with H2 in-memory database to verify
 * the custom SQL queries atomically work as expected.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("SegmentAllocRepository slice tests")
class SegmentAllocRepositoryTest {

    @Autowired
    private SegmentAllocRepository repository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        // Seed the test data (Flyway is disabled in test profile)
        SegmentAlloc seed = new SegmentAlloc("short_url", 0L, 10, null);
        repository.save(seed);
    }

    @Test
    @DisplayName("findByBizTag should return the correct SegmentAlloc")
    void testFindByBizTag() {
        SegmentAlloc alloc = repository.findByBizTag("short_url");

        assertThat(alloc).isNotNull();
        assertThat(alloc.getBizTag()).isEqualTo("short_url");
        assertThat(alloc.getMaxId()).isEqualTo(0L);
        assertThat(alloc.getStep()).isEqualTo(10);
    }

    @Test
    @DisplayName("findByBizTag should return null for unknown tag")
    void testFindByBizTag_NotFound() {
        SegmentAlloc alloc = repository.findByBizTag("unknown_tag");

        assertThat(alloc).isNull();
    }

    @Test
    @DisplayName("allocateSegment should atomically increment max_id by step")
    void testAllocateSegment() {
        int rows = repository.allocateSegment("short_url");
        assertThat(rows).isEqualTo(1);

        // Native @Modifying query bypasses persistence context —
        // must clear to force re-read from DB
        entityManager.clear();

        SegmentAlloc updated = repository.findByBizTag("short_url");
        assertThat(updated.getMaxId()).isEqualTo(10L);
    }

    @Test
    @DisplayName("allocateSegment should return 0 rows for unknown tag")
    void testAllocateSegment_UnknownTag() {
        int rows = repository.allocateSegment("nonexistent");

        assertThat(rows).isEqualTo(0);
    }

    @Test
    @DisplayName("Multiple allocateSegment calls should produce monotonic max_id")
    void testAllocateSegment_MultipleCalls() {
        repository.allocateSegment("short_url"); // max_id: 0 → 10
        repository.allocateSegment("short_url"); // max_id: 10 → 20
        repository.allocateSegment("short_url"); // max_id: 20 → 30

        // Clear persistence context to see native updates
        entityManager.clear();

        SegmentAlloc alloc = repository.findByBizTag("short_url");
        assertThat(alloc.getMaxId()).isEqualTo(30L);
    }
}
