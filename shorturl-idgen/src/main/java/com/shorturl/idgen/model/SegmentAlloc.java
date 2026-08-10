package com.shorturl.idgen.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Database entity for Leaf segment allocation table.
 * <p>
 * Each row represents one business tag's ID allocation state.
 * The {@code max_id} is the HIGHEST ID that has been handed out
 * (inclusive upper bound). New segments start at {@code max_id + 1}.
 */
@Entity
@Table(name = "leaf_alloc")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class SegmentAlloc {

    @Id
    @Column(name = "biz_tag", length = 32, nullable = false)
    private String bizTag;

    @Column(name = "max_id", nullable = false)
    private Long maxId;

    @Column(name = "step", nullable = false)
    private Integer step;

    @Column(name = "update_time")
    private LocalDateTime updateTime;
}
