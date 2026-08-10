-- ============================================================
-- V1: Leaf segment allocation table for distributed ID generation
-- ============================================================
-- Each row represents a business tag's ID allocation watermark.
-- The atomic UPDATE "max_id = max_id + step" guarantees no two
-- service instances ever receive overlapping ID ranges.
-- ============================================================

CREATE TABLE IF NOT EXISTS leaf_alloc (
    biz_tag     VARCHAR(32)  NOT NULL COMMENT '业务标识，如 short_url',
    max_id      BIGINT       NOT NULL DEFAULT 0 COMMENT '当前已分配的最大ID (inclusive)',
    step        INT          NOT NULL DEFAULT 1000 COMMENT '每次分配的号段步长',
    update_time DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Leaf分布式ID号段分配表';

-- Seed the default business tag
INSERT INTO leaf_alloc (biz_tag, max_id, step) VALUES ('short_url', 0, 1000)
ON DUPLICATE KEY UPDATE biz_tag = biz_tag;
