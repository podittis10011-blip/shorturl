# ADR-001: 为什么用 Leaf 号段模式而不是雪花算法？

## 状态

✅ 已采纳 (2026-08-10)

## 上下文

短链接服务需要一个全局唯一的 ID 生成器。有两个主流方案：

| 方案 | 原理 | 优点 | 缺点 |
|------|------|------|------|
| Snowflake | 机器时钟 + 机器 ID + 自增序列 | 无 DB 依赖，纯内存生成 | 依赖时钟，回拨导致 ID 重复 |
| Leaf 号段 | 批量从 DB 取 ID 区间，内存发放 | 不依赖时钟、天然无冲突 | 需要 DB 分配号段 |

## 决策

**选择 Leaf 号段模式。**

## 理由

1. **容器化环境下时钟回拨风险高。** Docker/K8s 中容器重启、宿主机 NTP 同步、休眠恢复都可能导致时钟回拨。Snowflake 虽然有保护机制（等待、抛异常），但会增加复杂度。
2. **号段模式天然无冲突。** 号段通过 `UPDATE leaf_alloc SET max_id = max_id + step WHERE biz_tag = ?` 原子分配，DB 保证唯一性。内存发放用 `AtomicLong` CAS，无线程间协作开销。
3. **性能足够。** 号段大小 1000，每 1000 次 ID 请求才访问 DB 一次。双缓冲（current + buffer）让 DB 访问完全异步，不阻塞请求。
4. **适合学习展示。** Leaf 号段涉及 DB 原子操作、双缓冲、异步预取、CAS、ReentrantLock、volatile 防并发重复——这些全是面试高频考点。

## 实现细节

```
双缓冲架构:
  Segment A: [0, 1000)  ← current (AtomicLong CAS 发放)
  Segment B: [1000, 2000) ← buffer (备用)
  
  current 耗尽 → ReentrantLock 保护切换 → buffer 变 current
  → @Async 异步预取新 buffer
```

详见：`shorturl-idgen/src/main/java/com/shorturl/idgen/service/SegmentIdGenService.java`

## 后果

- **优点**: ID 单调递增、无时钟依赖、高性能（号段耗尽才访问 DB）
- **代价**: 号段耗尽时需要从 DB 加载，内存中 ID 不连续（段内连续，跨号段不连续）
- **限制**: 适用于分布式环境，单机部署无优势
