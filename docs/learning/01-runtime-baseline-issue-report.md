# ShortURL 真实运行基线问题报告

> 记录日期：2026-08-15  
> 验证环境：Windows 11、Java 17、Docker Compose、MySQL 8、Redis  
> 报告目的：记录首次真实启动与接口联调中暴露的问题，为后续修复、复测和面试复盘提供依据。

## 1. 验证范围

本次验证的目标是：

1. 使用 Docker Compose 启动 MySQL 和 Redis；
2. 启动 `shorturl-idgen` 和 `shorturl-server`；
3. 验证 ID 生成、创建短链、重定向和统计接口；
4. 检查 Flyway 是否成功创建数据库表；
5. 不修改业务代码和项目配置，不执行 Git 操作。

## 2. 执行结果概览

| 验证项 | 结果 | 说明 |
|---|---|---|
| Docker MySQL | 通过 | `shorturl` 数据库成功初始化 |
| Docker Redis | 容器健康 | 但 Java 应用实际连接到了本机旧版 Redis |
| IDGen 接口 | 通过 | `count=3` 返回三个不重复 ID：`0、1、2` |
| `leaf_alloc` 表 | 通过 | Flyway V1 创建成功 |
| `short_url` 表 | 通过 | Flyway V2 创建成功 |
| 创建短链 | 通过 | `https://example.com` 对应短码 `3` |
| 重定向 | 通过 | 返回 HTTP 302，`Location` 正确 |
| 访问统计 | 未通过 | Redis Streams 命令执行失败，PV 未增加 |
| 主服务按默认配置启动 | 未通过 | 先后受到 Flyway 迁移校验和 JPA 字段校验阻塞 |

## 3. 问题一：宿主机 MySQL 与 Docker MySQL 争用 3306

### 3.1 现象

执行以下命令时，Redis 启动成功，但 MySQL 容器启动失败：

```powershell
docker compose up -d mysql redis
```

Docker 报告无法绑定宿主机的 `3306` 端口：

```text
ports are not available
listen tcp 0.0.0.0:3306: bind: Only one usage of each socket address is normally permitted
```

### 3.2 根因

Windows 本机 MySQL 已经监听 `3306`，而 Compose 同样配置了：

```text
宿主机 3306 -> Docker MySQL 3306
```

同一地址和端口不能同时被两个进程监听。

本机 MySQL 中没有 `shorturl` 数据库并不是故障原因。本机 MySQL 与 Docker MySQL 是两个相互独立的实例；Docker MySQL 会根据 Compose 中的 `MYSQL_DATABASE=shorturl` 在首次初始化时创建数据库。

### 3.3 本次处理

使用 `mysqladmin -uroot -p shutdown` 优雅停止本机 MySQL，然后检查端口。检查结果只剩 `TIME_WAIT`，没有 `LISTENING`。

`TIME_WAIT` 表示已经关闭的旧连接仍处于操作系统回收阶段，不会阻止 Docker MySQL 监听 `3306`。

### 3.4 后续改进方向

- 启动开发环境前检查 `3306` 的占用者；
- 明确选择本机 MySQL 或 Docker MySQL，避免两个实例同时争用端口；
- 如果两个实例必须同时运行，可将 Docker 映射端口调整为 `3307`，并同步调整应用连接地址；
- 不使用 `taskkill` 强制结束数据库进程，优先停止 Windows 服务或执行优雅关闭。

## 4. 问题二：多模块 Flyway 迁移历史不完整

### 4.1 现象

`shorturl-idgen` 启动后成功执行 V1，但随后按默认配置启动 `shorturl-server` 失败。Flyway 提示数据库中已有一个迁移版本，而当前服务无法在本地找到对应迁移文件。

### 4.2 根因

当前两个服务共用同一个 `shorturl` 数据库及默认的 `flyway_schema_history` 表，但迁移文件被拆分在两个模块中：

```text
shorturl-idgen   只包含 V1：创建 leaf_alloc
shorturl-server  只包含 V2：创建 short_url
```

执行顺序如下：

```text
IDGen 执行 V1
    ↓
flyway_schema_history 记录 V1
    ↓
Server 启动时只能扫描到 V2
    ↓
Server 看到数据库已有 V1，但本地找不到 V1
    ↓
Flyway 校验失败，主服务停止启动
```

这说明数据库迁移的所有权和历史管理方式不一致：服务共享迁移历史，却没有共享完整迁移文件。

### 4.3 本次临时绕过

为了继续运行验证，仅通过启动参数忽略缺失迁移，没有修改项目配置：

```text
--spring.flyway.ignore-migration-patterns=*:missing
```

该参数只能用于临时验证，不代表根因已修复。

### 4.4 正式修复候选方案

可以在修复阶段评估以下方案：

1. 每个服务使用独立数据库；
2. 每个服务使用独立的 Flyway history 表；
3. 建立统一的数据库迁移模块，集中维护 V1、V2 及后续迁移；
4. 让每个需要校验共享数据库的服务都能够扫描完整迁移文件。

选择方案前需要明确数据库由谁拥有，不应长期依赖忽略校验参数。

### 4.5 修复验收标准

- 删除临时忽略参数后，两个服务均能按默认配置启动；
- 无论两个服务以何种顺序启动，Flyway 校验均能通过；
- 重复启动不会重复建表或产生迁移冲突；
- `flyway_schema_history` 中迁移版本、描述和执行状态正确。

## 5. 问题三：Flyway 字段类型与 JPA 实体不一致

### 5.1 现象

忽略缺失迁移后，主服务仍然启动失败。Hibernate 在数据库结构校验阶段报告 `long_url_hash` 字段类型不符合实体预期。

### 5.2 根因

Flyway V2 将字段定义为：

```sql
long_url_hash CHAR(32)
```

Java 实体对 `longUrlHash` 使用了长度为 32 的普通字符串列声明，Hibernate 因此预期：

```sql
VARCHAR(32)
```

两者虽然都能存储 32 个字符，但数据库类型语义不同：

| 类型 | 语义 |
|---|---|
| `CHAR(32)` | 固定长度，适合固定为 32 位的 MD5 十六进制字符串 |
| `VARCHAR(32)` | 可变长度，Hibernate 对普通 Java `String` 的常见映射 |

由于项目启用了 `spring.jpa.hibernate.ddl-auto=validate`，Hibernate 会在启动时严格比较实体映射和实际表结构，所以服务拒绝启动。

### 5.3 本次临时绕过

为了完成运行基线，通过启动参数暂时关闭 Hibernate 结构校验：

```text
--spring.jpa.hibernate.ddl-auto=none
```

这只跳过了检查，没有消除实体与数据库定义之间的差异。

### 5.4 正式修复候选方案

- 如果决定使用 `CHAR(32)`，需要让实体映射明确表达该数据库类型；
- 如果决定使用 `VARCHAR(32)`，通过新的 Flyway 迁移修改数据库字段类型；
- 不应直接修改已经在环境中执行过的历史迁移，应新增后续迁移版本；
- 修复后恢复并保留 `ddl-auto=validate`，让结构不一致能够在启动阶段尽早暴露。

### 5.5 修复验收标准

- 删除 `ddl-auto=none` 临时参数后主服务能够启动；
- Hibernate `validate` 通过；
- 相同长链接仍能依靠 `long_url_hash` 唯一约束实现幂等；
- 创建短链和按哈希查询的测试全部通过。

## 6. 问题四：PowerShell 下 curl JSON 转义错误

### 6.1 现象

第一次调用创建短链接口时，服务返回 HTTP 400，并提示请求体缺失或无法读取。

### 6.2 根因

PowerShell 对引号和反斜杠的处理方式与 Bash 不同。原 `curl.exe` 命令中的 JSON 被错误转义，服务端没有收到合法的 `ShortenRequest`。

这属于调用命令问题，不是后端创建短链逻辑的缺陷。

### 6.3 本次处理

改用 PowerShell 的 `Invoke-RestMethod` 正确构造 JSON 后，请求成功，并获得短码 `3`。

推荐写法：

```powershell
$body = @{ url = "https://example.com" } | ConvertTo-Json
Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/shorten" `
  -ContentType "application/json" `
  -Body $body
```

## 7. 问题五：应用连接到旧版 Windows Redis，Streams 统计失败

### 7.1 现象

创建短链和重定向均成功，但查询统计时 `pv=0`。主服务日志出现类似错误：

```text
unknown command XADD
unknown command XREADGROUP
```

### 7.2 调查证据

- Docker Redis 容器版本为 `7.4.10`；
- 容器内执行命令检查，确认支持 `XADD` 和 `XREADGROUP`；
- Windows 本机还运行着 Redis 服务，版本为 `3.0.504`；
- Java 应用对 `localhost:6379` 建立的连接实际落到本机旧 Redis；
- Redis 3.0 不支持 Redis Streams 命令。

### 7.3 根因

Redis Streams 从 Redis 5.0 开始提供。当前项目统计链路依赖 Streams，但 Java 服务实际连接到了 Redis 3.0：

```text
GET /3
  ↓
查询长链接成功
  ↓
返回 HTTP 302
  ↓
StatsProducer 执行 XADD
  ↓
Redis 3.0 不认识 XADD
  ↓
访问事件没有进入 Stream
  ↓
消费者无法更新 MySQL 统计
  ↓
查询结果仍为 pv=0
```

因此，重定向成功与统计失败可以同时发生：重定向是主链路，统计是返回 302 后执行的异步支路。

### 7.4 当前状态

- Windows Redis 服务尚未在本次记录中确认停止；
- Docker Redis 容器处于健康状态；
- 主服务已暂时停止，避免持续输出 Redis Streams 错误；
- IDGen 与基础设施的运行状态应在继续验证前重新确认。

### 7.5 后续处理方案

1. 经确认后，使用 Windows 服务管理方式优雅停止本机 `Redis` 服务；
2. 不使用 `taskkill`，不卸载服务，不删除 Redis 数据；
3. 再次确认 `localhost:6379` 对应 Docker Redis 7.x；
4. 启动主服务并重新访问短链；
5. 等待消费者处理后查询统计数据；
6. 如果出现 `NOGROUP`，继续检查“Stream 不存在时消费组初始化失败”的已知问题。

停止本机 Redis 会暂时影响其他依赖该服务的本地项目。完成 ShortURL 验证并停止 Docker Redis 后，可以根据需要重新启动 Windows Redis 服务。

### 7.6 修复与防错方向

- 在部署文档中明确要求 Redis 5.0+，推荐 Redis 7；
- 启动时记录实际连接的 Redis 版本和地址；
- 增加 Redis Streams 能力检查，能力不足时快速失败并给出清晰错误；
- 避免本机服务和 Docker 服务使用相同宿主机端口；
- 增加基于真实 Redis 的集成测试；
- 评估统计生产失败时的重试、降级和监控策略。

### 7.7 修复验收标准

- 应用明确连接到 Redis 5.0+；
- `XADD`、`XGROUP`、`XREADGROUP` 和 `XACK` 能正常执行；
- 访问短链后 Stream 中出现事件；
- 消费者成功处理并 ACK 消息；
- MySQL 中 `access_count` 增加；
- 统计接口返回正确的 PV 和最后访问时间；
- 消费者重启后不存在长期滞留且无人处理的 Pending 消息。

## 8. 后续可能继续暴露的问题

修复 Redis 连接目标后，还需要重点验证以下风险：

1. **Stream 不存在时消费组初始化失败**：如果创建消费组时 Stream 尚不存在，初始化可能失败；
2. **缺少 Pending 恢复**：消费者处理消息后如果在 ACK 前崩溃，消息可能长期停留在 Pending；
3. **统计可靠性不足**：生产消息失败时是否会静默丢失访问事件；
4. **single-flight 少计 PV**：多个并发未命中请求共享查询结果时，统计事件是否与真实访问次数一致。

这些是待验证项，不能在没有日志、调试或测试证据前直接认定为已经发生的故障。

## 9. 后续复测清单

修复时建议按以下顺序复测：

```text
确认 3306/6379 的监听进程和版本
        ↓
启动 MySQL、Redis
        ↓
按默认配置启动 IDGen
        ↓
按默认配置启动 Server
        ↓
检查 Flyway 与 Hibernate 校验
        ↓
调用 IDGen 接口
        ↓
创建短链
        ↓
执行 302 重定向
        ↓
检查 Stream、消费组、Pending 和 ACK
        ↓
查询统计并核对 MySQL
```

建议执行的核心接口：

```powershell
curl.exe "http://localhost:9090/api/idgen/next?count=3"

$body = @{ url = "https://example.com" } | ConvertTo-Json
Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/shorten" `
  -ContentType "application/json" `
  -Body $body

curl.exe -i "http://localhost:8080/{短码}"
curl.exe "http://localhost:8080/api/stats/{短码}"
```

## 10. 安全提醒

本次操作中，本机 MySQL 密码曾以 `-p密码` 的形式出现在命令行和对话内容中。后续应：

- 轮换已经暴露的密码；
- 使用 `mysql -uroot -p`，在提示后输入密码；
- 避免将密码写入学习笔记、提交记录、截图和终端命令；
- 不执行 `docker compose down -v`，防止误删持久化数据卷。

## 11. 本次学习结论

单元测试通过不等于真实运行环境一定可用。本次运行已经证明：

- 创建和重定向的核心业务逻辑基本可运行；
- 多服务数据库迁移、实体结构校验和基础设施版本都可能阻塞真实部署；
- 异步统计失败不会必然阻止 302 返回，因此必须分别验证主链路与异步支路；
- 后续介绍项目时，不应声称统计链路和真实 Redis 集成已经完整验证，直到上述问题修复并复测通过。
