# ShortURL 源码学习批注指南

> 目标：让散落在 Java 源码中的学习注释能够快速搜索、定位和导出。

## 1. 先看结论：日常只做三件事

```text
1. 在关键代码上方写一行 LEARN 批注
2. 搜索 LEARN[ 定位全部批注
3. 学习结束时用一条命令导出
```

不需要搭建日志平台，不需要安装插件，也不需要现在编写复杂脚本。

## 2. 批注怎么写

统一格式：

```java
// LEARN[类型]: 你的理解
```

两天学习期间只使用四种类型：

| 类型 | 记录什么 | 示例 |
|---|---|---|
| `FLOW` | 调用链和执行顺序 | Controller 将请求交给 Service |
| `WHY` | 为什么这样设计 | 唯一索引用于处理并发幂等 |
| `RISK` | 缺陷、边界和故障 | Pending 消息没有恢复机制 |
| `Q` | 暂时没解决的问题 | UPDATE 后 SELECT 是否安全 |

项目中的写法示例：

```java
// LEARN[FLOW]: 创建请求从 Controller 进入 UrlService
ShortenResponse response = urlService.shorten(request.url());
```

```java
// LEARN[WHY]: L2 命中后回填 L1，减少后续 Redis 网络访问
caffeine.put(shortCode, value);
```

```java
// LEARN[RISK]: 当前消费者没有主动恢复长期未确认的 Pending 消息
```

```java
// LEARN[Q]: UPDATE 后再 SELECT，能否读到其他实例更新后的 max_id？
```

问题得到答案后，把 `Q` 改为 `WHY` 或 `RISK`，代表完成了一次学习闭环。

## 3. 哪些地方值得批注

建议批注：

- 方法在调用链中的位置；
- 不容易理解的设计原因；
- 锁、原子类、事务等关键语义；
- 故障、边界和当前缺陷；
- 需要稍后解决的问题。

不要批注：

- getter、setter 等显而易见的代码；
- 对代码逐行翻译；
- 与当前代码无关的长篇理论；
- 密码、Token、个人信息。

每个学习块建议添加 **3～8 条**。一条尽量控制在 **1～3 行**。

长篇知识放进 `docs/learning/`，源码中只保留引用：

```java
// LEARN[WHY]: 二级缓存职责详见 docs/learning/cache.md
```

## 4. 如何快速搜索和定位

### 方法一：IDEA 全局搜索

```text
Ctrl + Shift + F
→ 输入 LEARN[
→ Scope 选择 Whole Project
```

搜索特定类型：

```text
LEARN[Q]
LEARN[RISK]
```

这是最容易上手的方式，第一天使用它就足够了。

### 方法二：命令行搜索

在项目根目录执行。

查找全部批注：

```powershell
rg -n --glob "*.java" "LEARN\[" .
```

只找问题：

```powershell
rg -n --glob "*.java" "LEARN\[Q\]" .
```

只找风险：

```powershell
rg -n --glob "*.java" "LEARN\[RISK\]" .
```

只搜索 IDGen 模块：

```powershell
rg -n --glob "*.java" "LEARN\[" shorturl-idgen
```

`-n` 表示显示行号，搜索结果会包含：

```text
文件路径:行号:批注内容
```

### 可选：加入 IDEA TODO 窗口

这一步不是开始学习的前置条件。

```text
Settings → Editor → TODO → 添加 Pattern
```

Pattern：

```regex
\bLEARN\[(FLOW|WHY|RISK|Q)\]:.*
```

配置后，可以在 TODO 工具窗口点击批注并跳转源码。如果配置过程不顺利，先继续使用全局搜索。

## 5. 如何导出全部批注

### 第一次创建导出目录

```powershell
New-Item -ItemType Directory -Force docs\learning\generated
```

### 导出

```powershell
rg -n --no-heading --glob "*.java" "LEARN\[" . | Set-Content -Encoding utf8 docs\learning\generated\annotations.txt
```

打开下面的文件即可集中复习：

```text
docs/learning/generated/annotations.txt
```

当批注超过约 30 条，并且文本导出确实不好用时，再增加自动分类和 Markdown 链接。现在不需要提前开发。

## 6. 每个学习块的操作流程

### 开始前：确认学习分支

```powershell
git branch --show-current
git status
```

确认当前分支以 `learning/` 开头，不在 `main` 上直接添加学习批注。

### 学习中

```text
阅读一段调用链
→ 添加 3～8 条关键批注
→ 运行或调试验证
→ 搜索 LEARN[ 集中检查
→ 把已经解决的 LEARN[Q] 改成结论
```

### 学习结束：检查、提交和推送

查看修改：

```powershell
git diff
```

运行相关测试，例如：

```powershell
mvn test -pl shorturl-server
```

显式添加文件：

```powershell
git add shorturl-server\src\main\java\具体文件.java
git add docs\learning\具体笔记.md
```

检查暂存内容：

```powershell
git diff --cached
```

提交并推送：

```powershell
git commit -m "docs(learning): annotate redirect and cache flow"
git push -u origin 当前学习分支名
```

默认不要使用 `git add .`，避免提交无关文件。

## 7. 日志系统能不能替代这套方案

不能，两者用途不同：

| 源码批注 | 运行日志 |
|---|---|
| 解释代码为什么这样写 | 记录程序本次执行了什么 |
| 不运行程序也能阅读 | 运行程序时才产生 |
| 使用 IDEA、`rg` 查找 | 使用日志文件、ELK 等查看 |

它们可以配合：

```text
通过 LEARN 批注提出理解
→ 使用断点或现有日志观察运行结果
→ 修正批注中的理解
```

不要为了学习给每一行加入 `log.info()`。临时观察优先使用断点，必要时使用 `debug` 日志，并只保留在学习分支。

## 8. 第一次练习

以 `UrlController.shorten()` 为例：

1. 确认当前处于 `learning/*` 分支。
2. 找到 `urlService.shorten(request.url())`。
3. 在上方添加：

```java
// LEARN[FLOW]: Controller 负责 HTTP 接入，核心业务交给 UrlService
```

4. 搜索验证：

```powershell
rg -n --glob "*.java" "LEARN\[" shorturl-server
```

5. 运行对应测试。
6. 使用 `git diff` 检查批注。
7. 提交并推送学习分支。

至此就完成了“批注、查找、验证、提交”的完整闭环。

## 9. 一页速查

### 写

```java
// LEARN[FLOW]: 调用链
// LEARN[WHY]: 设计原因
// LEARN[RISK]: 风险限制
// LEARN[Q]: 未解决问题
```

### 搜

```powershell
rg -n --glob "*.java" "LEARN\[" .
```

### 导出

```powershell
rg -n --no-heading --glob "*.java" "LEARN\[" . | Set-Content -Encoding utf8 docs\learning\generated\annotations.txt
```

### Git 收尾

```text
git diff
→ 运行测试
→ git add 明确的文件
→ git diff --cached
→ git commit
→ git push 学习分支
```

## 10. 当前阶段不要增加什么

暂时不增加：

- 日志平台；
- Git Hook；
- GitHub Actions；
- 自动 Markdown 生成器；
- 自定义 IDEA 插件；
- 数据库笔记系统。

先使用这套最小流程。只有出现真实不便时，再增加相应工具。
