-- ============================================================
-- V2: Short URL mapping table
-- ============================================================
-- Stores the mapping between short codes and original URLs.
-- Uses MD5 hash for idempotency: same URL → same short code.
-- ============================================================

CREATE TABLE IF NOT EXISTS short_url (
    id             BIGINT       NOT NULL PRIMARY KEY COMMENT 'Leaf全局唯一ID',
    short_code     VARCHAR(16)  NOT NULL COMMENT 'Base62短码',
    long_url       VARCHAR(2048) NOT NULL COMMENT '原始长URL',
    long_url_hash  CHAR(32)     NOT NULL COMMENT 'MD5(longUrl), 幂等性唯一键',
    created_at     DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    access_count   BIGINT       DEFAULT 0 COMMENT '访问次数(统计用)',
    last_access_at DATETIME     COMMENT '最近访问时间',
    UNIQUE KEY uk_short_code (short_code),
    UNIQUE KEY uk_long_url_hash (long_url_hash),
    KEY idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='短链接映射表';
