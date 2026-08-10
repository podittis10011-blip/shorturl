# ADR-003: 为什么用 Redis 布隆过滤器防缓存穿透？

## 状态

✅ 已采纳 (2026-08-10)

## 上下文

缓存穿透是指请求不存在的短码时，查询直接穿透缓存打到 MySQL。恶意攻击者可以构造大量随机短码，使 MySQL 过载。

三种常见防穿透方案：

| 方案 | 原理 | 内存占用 | 缺点 |
|------|------|---------|------|
| 空值缓存 | 对不存在的 key 也缓存（值=null, TTL=1min） | O(攻击量) | 内存被无效 key 占满 |
| 布隆过滤器 | 用位图判断 key 是否可能存在 | O(n) 固定大小 | 有假阳性（≈1%） |
| IP 限流 | 限制单 IP 请求频率 | 无存储 | 误杀 NAT 后的正常用户 |

## 决策

**选择 Redis 布隆过滤器（Redisson RBloomFilter），配合 fail-open 降级策略。**

## 理由

1. **内存效率极高。** 100 万条短码，1% 假阳性率，仅需约 1.2MB 内存。对比空值缓存方案，如果攻击者构造 100 万个不存在的 key，空值方案需要缓存 100 万条，浪费大量 Redis 内存。
2. **Redisson 托管，运维简单。** `RBloomFilter` 数据存储在 Redis 中，多实例共享一份。重启后可以从 Redis 恢复，不需要重新创建。
3. **Fail-open 策略安全。** 当 Redis 不可用时，`mightContain()` 返回 `true`（允许通过），不会阻塞正常请求。布隆过滤器是优化层，不是安全层。
4. **1% 假阳性可接受。** 最多 1% 的不存在短码会穿透到缓存/DB。缓存层还有空值保护（TTL 后自然淘汰），DB 有唯一索引保护。

## 实现

```java
// 启动时
init() {
    bloomFilter = redissonClient.getBloomFilter("shorturl:bloom");
    if (!bloomFilter.isExists()) {
        bloomFilter.tryInit(1_000_000, 0.01);  // 预期100万元素, 1%假阳
        // 分页从 DB 加载已有短码（每页1000条，防 OOM）
    }
}

// 缩短时
add(shortCode) → bloomFilter.add(shortCode)    // 新增短码立即加入

// 重定向时
mightContain(shortCode) → bloomFilter.contains(shortCode)  // fail-open
```

## 后果

- **优点**: 内存效率高、分布式共享、重启可恢复、异常降级安全
- **缺点**: 无法删除元素（布隆过滤器特性），假阳性率在数据量增长后可能上升
- **缓解**: 定期重建布隆过滤器（从 DB 全量同步），或使用可扩容的布隆过滤器
