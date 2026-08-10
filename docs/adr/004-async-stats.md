# ADR-004: 为什么用 Redis Streams 做异步统计而不是 Kafka？

## 状态

✅ 已采纳 (2026-08-10)

## 上下文

每次重定向都需要更新访问统计（PV + 更新时间）。如果同步更新 MySQL：

1. 重定向路径变长（多一次 DB 写操作）
2. 热点短码高并发更新可能造成 DB 行锁竞争

需要将统计更新从主链路异步解耦。

## 决策

**采用 Redis Streams 生产者-消费者模式，定期批量消费并写入 MySQL。**

## 理由

1. **减少中间件依赖。** 项目已部署 Redis（缓存 + 限流 + 分布式锁），复用 Redis Streams 做轻量级消息队列，无需额外部署 Kafka/RabbitMQ。对于简历项目的规模，够用就是最好的选择。
2. **生产者轻量。** 重定向路径只需 XADD 一条消息（key=shortCode），响应时间几乎不受影响。即使 Redis 不可用，生产者静默降级（catch Exception），不阻塞主链路。
3. **批量消费减少 DB 写入。** 消费者每 5 秒拉取 100 条消息，批量 `UPDATE`。100 次更新合并到一次 DB 连接中完成。
4. **消费者组保证可靠性。** Redis Streams 支持 Consumer Group + ACK 机制。消息被确认后才删除，消费者崩溃不会丢消息。

## 架构

```
重定向请求 → UrlService.resolve()
                │
                ├─ 查缓存 / DB → 返回 longUrl
                │
                └─ StatsProducer.publishAccess(shortCode)
                    │  (fire-and-forget)
                    └─ XADD shorturl:stats:access * shortCode code
                         │
                         ▼ (每 5 秒批量消费)
                    StatsConsumerService.consume()
                         │
                         └─ UPDATE short_url SET access_count++, last_access_at=now
```

## 与其他方案对比

| 方案 | 延迟 | 可靠性 | 运维复杂度 | 本项目 |
|------|------|--------|-----------|:---:|
| 同步写 MySQL | 低 | 高 | 低 | ❌ 阻塞主链路 |
| Redis Streams | 中(5s) | 中(ACK) | 低(复用 Redis) | ✅ 选用 |
| Kafka | 低 | 高(持久化) | 高(独立集群) | ❌ 过度设计 |

## 已知限制

- **消费者单实例**：消费者组只注册一个消费者，多实例部署时需要用唯一 consumerName（hostname/UUID）
- **持久化有限**：Redis Streams 在 Redis 重启后消息可能丢失（AOF/RDB 配置相关）
- **无死信队列**：处理失败的消息会留在 PEL（Pending Entries List），需要额外处理逻辑

## 后果

- **优点**: 主链路不阻塞、批量写入减少 DB 压力、复用现有 Redis 无额外中间件
- **缺点**: 统计有 5 秒延迟、极端情况下可能丢消息（Redis 挂了且消息未 ACK）
- **适用场景**: 对实时性要求不高的统计场景（访问计数延迟几秒完全可接受）
