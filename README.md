# ShortURL — 高并发短链接微服务

> **一个具备 10 项面试亮点的短链接服务，适用于 Java 后端岗位的技术展示项目。**

[![Java](https://img.shields.io/badge/Java-17-brightgreen)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4-6DB33F)](https://spring.io/projects/spring-boot)
[![Maven](https://img.shields.io/badge/Maven-3.9-C71A36)](https://maven.apache.org/)
[![Tests](https://img.shields.io/badge/Tests-83_passing-success)](https://github.com)

---

## 📐 架构概览

```
                      ┌─────────────────┐
                      │   Docker Compose │ 一键启动
                      └────────┬────────┘
                               │
        ┌──────────────────────┼──────────────────────┐
        │                      │                      │
        ▼                      ▼                      ▼
┌───────────────┐    ┌───────────────┐    ┌───────────────┐
│  shorturl-    │    │  shorturl-    │    │               │
│  idgen:9090   │    │  server:8080  │    │  MySQL :3306  │
│  ID生成服务    │◄───│  主服务        │───►│  持久化存储    │
│               │    │               │    │               │
│  Leaf 号段    │    │  缩短/重定向    │    └───────────────┘
│  双缓冲算法    │    │  二级缓存      │
└───────────────┘    │  限流/统计     │    ┌───────────────┐
                     │               │    │  Redis :6379   │
                     └───────┬───────┘    │               │
                             │            │  缓存 L2       │
                             └───────────►│  布隆过滤器     │
                                          │  限流后端       │
                                          │  Streams 消息  │
                                          └───────────────┘
```

## 🎯 面试考点速查

| 面试必考点 | 本项目实现 | 核心文件 |
|-----------|-----------|---------|
| 分布式 ID 生成 | Leaf 号段模式 + 双缓冲 | `SegmentIdGenService.java` |
| 多级缓存 | Caffeine L1 + Redis L2 (Cache-Aside) | `CompositeCache.java` |
| 缓存穿透 | Redisson 布隆过滤器，1% 假阳性 | `BloomFilterService.java` |
| 缓存击穿 | Single-flight (CompletableFuture) | `UrlService.java` |
| 缓存雪崩 | L2 TTL ±10% 随机偏移 | `CompositeCache.java` |
| 限流算法 | Bucket4j 令牌桶 + Redis 后端 | `RateLimitInterceptor.java` |
| 异步解耦 | Redis Streams 生产者-消费者 | `StatsProducer.java` / `StatsConsumerService.java` |
| 并发编程 | CAS + ReentrantLock + ConcurrentHashMap | `SegmentIdGenService.java` / `UrlService.java` |
| 幂等性设计 | MD5 Hash + UNIQUE KEY + 竞态重查 | `UrlService.shorten()` |
| 全局异常处理 | `@RestControllerAdvice` + 统一 ErrorCode | `GlobalExceptionHandler.java` |

## 🚀 快速开始

### 前置条件

- **JDK 17+** + **Maven 3.9+**（本地编译）
- **Docker Desktop**（运行 MySQL、Redis + 打镜像）

### 一键启动

```bash
# 克隆项目
git clone https://github.com/podittis10011-blip/shorturl.git
cd shorturl

# 1. 本地编译（打出 JAR 包）
mvn clean package -DskipTests

# 2. 一键启动所有服务（MySQL + Redis + idgen + server）
docker-compose up -d

# 等待 30 秒（MySQL 初始化 + Flyway 建表），然后测试
curl -X POST http://localhost:8080/api/shorten \
  -H "Content-Type: application/json" \
  -d '{"url":"https://spring.io"}'

# 返回示例: {"shortUrl":"http://localhost:8080/1","originalUrl":"https://spring.io"}

# 重定向测试
curl -v http://localhost:8080/1
# → HTTP/1.1 302 Found, Location: https://spring.io

# 查看统计
curl http://localhost:8080/api/stats/1
# → {"shortCode":"1","longUrl":"https://spring.io","pv":1,"uv":0,"uip":0,...}
```

### 本地开发

```bash
# 启动基础设施
docker-compose up -d mysql redis

# 启动 idgen（端口 9090）
mvn spring-boot:run -pl shorturl-idgen

# 启动 server（端口 8080，新开一个终端）
mvn spring-boot:run -pl shorturl-server

# 运行全部测试 + 覆盖率报告
mvn clean verify
```

### API 文档

启动后访问：
- Swagger UI: http://localhost:8080/swagger-ui.html
- 健康检查: http://localhost:8080/actuator/health

## 🏗️ 项目结构

```
shorturl/
├── pom.xml                       # Parent POM，统一依赖版本
├── docker-compose.yml            # 一键启动 4 个容器
├── README.md                     # 本文件
│
├── shorturl-common/              # 公共模块
│   └── src/main/java/.../
│       ├── dto/                  # DTO (ShortenRequest, ShortenResponse, StatsResponse, ...)
│       ├── enums/ErrorCode.java  # 统一错误码 (7 种)
│       ├── exception/            # 业务异常 (5 种，均继承 ShortUrlException)
│       └── util/Base62Encoder    # Base62 编解码器
│
├── shorturl-idgen/               # ID 生成服务 (端口 9090)
│   ├── Dockerfile                # 多阶段构建
│   └── src/main/java/.../
│       ├── controller/IdGenController       # GET /api/idgen/next?count=N
│       └── service/SegmentIdGenService      # Leaf 号段 + 双缓冲 + 异步预取
│
├── shorturl-server/              # 主服务 (端口 8080)
│   ├── Dockerfile                # 多阶段构建
│   └── src/main/java/.../
│       ├── controller/
│       │   ├── UrlController     # POST /api/shorten, GET /{shortCode}
│       │   └── StatsController   # GET /api/stats/{shortCode}
│       ├── service/
│       │   ├── UrlService        # 缩短 + 重定向 + Single-flight
│       │   ├── StatsProducer     # Redis Streams 生产者
│       │   └── StatsConsumerService  # Redis Streams 消费者 (@Scheduled)
│       ├── cache/CompositeCache  # Caffeine L1 + Redis L2
│       ├── bloom/BloomFilterService  # Redisson 布隆过滤器
│       ├── ratelimit/RateLimitInterceptor  # Bucket4j 令牌桶
│       └── config/               # Caffeine, Redisson, Web 配置
│
└── docs/
    ├── adr/                      # 架构决策记录 (4 篇)
    │   ├── 001-id-generation.md
    │   ├── 002-cache-strategy.md
    │   ├── 003-bloom-filter.md
    │   └── 004-async-stats.md
    └── tutorial/                 # 教学文档 (预留)
```

## 🧪 测试

| 层级 | 技术 | 用例数 | 说明 |
|------|------|--------|------|
| 单元测试 | JUnit 5 + Mockito | 60 | Mock 依赖，验证核心逻辑 |
| 切片测试 | @DataJpaTest + @WebMvcTest + H2 | 23 | JPA 查询 + Controller 行为 |
| 覆盖率 | JaCoCo | - | `mvn clean verify` 后查看 `target/site/jacoco/index.html` |

```bash
mvn clean verify   # 运行全部 83 个测试 + 生成覆盖率报告
```

## 💡 核心技术决策

| 决策 | 选择 | 为什么不选另一个 |
|------|------|-----------------|
| ID 生成 | Leaf 号段 | 雪花算法依赖机器时钟，容器化环境时钟回拨风险高 |
| 服务数量 | 2 个 | 统计功能放 server 内消费 Redis Streams，避免过度拆分 |
| 缓存架构 | Caffeine + Redis 两级 | 单层 Redis 仍有网络延迟，本地缓存纳秒级 |
| ORM | Spring Data JPA | 表结构简单（2 张表），JPA 自动 CRUD 更省代码 |
| 消息队列 | Redis Streams | Kafka 需要独立集群，简历项目够用就好 |

详见 `docs/adr/` 目录下的完整架构决策记录。

## 📊 技术栈

| 类别 | 选型 |
|------|------|
| 语言 | **Java 17** |
| 框架 | **Spring Boot 3.4.x** |
| 构建 | **Maven 3.9+** (多模块) |
| ORM | **Spring Data JPA + Flyway** |
| 缓存(L1) | **Caffeine** (本地，纳秒级) |
| 缓存(L2) | **Redis + Lettuce** (分布式) |
| 分布式组件 | **Redisson** (布隆过滤器 + 分布式锁) |
| 限流 | **Bucket4j** (令牌桶 + Redis 后端) |
| 消息队列 | **Redis Streams** (轻量级) |
| 测试 | **JUnit 5 + Mockito + H2 + JaCoCo** |
| 部署 | **Docker Compose + Dockerfile** (多阶段构建) |
| API 文档 | **Springdoc OpenAPI 3** (Swagger UI) |
| 监控 | **Actuator + Micrometer** |

## 🔒 限流策略

- **算法**: 令牌桶 (Bucket4j)
- **后端**: Redis (多实例共享限流状态)
- **粒度**: 按客户端 IP
- **限制**: 10 tokens/min，burst 20
- **响应**: HTTP 429 + 标准限流响应头 `X-RateLimit-Remaining`

## 📝 API 端点总览

| 方法 | 路径 | 说明 | 异常 |
|------|------|------|------|
| POST | `/api/shorten` | 创建短链接 | 400, 429, 500 |
| GET | `/{shortCode}` | 重定向 (302) | 400, 404 |
| GET | `/api/stats/{shortCode}` | 查看统计 | 400, 404 |
| GET | `/swagger-ui.html` | API 文档 | - |
| GET | `/actuator/health` | 健康检查 | - |

## 🔧 环境变量

| 变量 | 默认值 | 说明 |
|------|--------|------|
| `SPRING_DATASOURCE_URL` | `jdbc:mysql://localhost:3306/shorturl?...` | MySQL 连接串 |
| `SPRING_DATASOURCE_USERNAME` | `root` | MySQL 用户 |
| `SPRING_DATASOURCE_PASSWORD` | `root123` | MySQL 密码 |
| `SPRING_DATA_REDIS_HOST` | `localhost` | Redis 地址 |
| `IDGEN_SERVICE_URL` | `http://localhost:9090` | ID 生成服务地址 |
| `RATE_LIMIT_CAPACITY` | `20` | 令牌桶容量 |
| `RATE_LIMIT_REFILL_TOKENS` | `10` | 每分钟补充令牌数 |
| `SEGMENT_STEP` | `1000` | 每次从 DB 取的号段大小 |

## 📄 License

MIT
