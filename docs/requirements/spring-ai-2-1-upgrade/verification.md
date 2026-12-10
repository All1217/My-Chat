# Spring AI 2.0.0 → 2.1.0 升级 · 阶段二验收报告

- **执行者**：DSH 子代理 `verifier`（delegation depth=1）
- **执行时间**：2026-12-10 21:04–21:17（Asia/Shanghai）
- **工作区**：`E:\Program files\projects\My-Chat`（git HEAD `ed7930a`，**未 commit**）
- **环境**：`JAVA_HOME=C:\Users\Morton\.jdks\ms-25.0.4.1`；PostgreSQL `localhost:5432` 监听中；冒烟前 `8100` 无监听
- **任务链**：task-1（阶段一，owner=upgrader，status=completed）→ task-2（本任务，owner=verifier）

## 结论摘要

| 验收项 | 结果 | 说明 |
|---|---|---|
| 应用启动 | **PASS** | 两次启动均出现 `Started Application`，Tomcat 监听 8100 |
| Flyway | **PASS** | `Successfully validated 18 migrations`、`Schema "public" is up to date. No migration necessary.`，无 validate 失败、无新增迁移 |
| `spring_ai_chat_memory` 表结构 | **PASS** | 日志 0 命中该表相关异常 |
| `BeanCreationException` | **PASS** | 日志 0 命中 |
| pgvector dimension 告警 | **PASS** | 0 命中；2.1 先查已有表（`Is empty: false`）后直接跳过 schema 初始化，未问 embedding 模型 |
| `/actuator/health` | **原样 DOWN(503)，排除邮件指示器后 UP(200)** | 原样 DOWN 的根因是 `MailHealthIndicator` 缺 `PAPER_MAIL_USER/PASS`，属外部凭据缺失，非升级代码问题（详见 2.2 / 2.3） |
| 文档同步 | **PASS** | AGENTS.md 已改；问题日志追加第 13 条；项目介绍核对后无需改（保留历史事实） |
| diff 范围 | **PASS** | 仅 `pom.xml`、`问题日志.md`（跟踪文件）+ 本目录产出物；无格式化噪声；未 commit |

## 一、阶段一结果（前置确认）

`team_task_get task-1` → `status=completed`（revision 3）。阶段一产物复核：

```text
$ git diff --stat
 my-chat-server/pom.xml | 6 +++---
 1 file changed, 3 insertions(+), 3 deletions(-)
```

pom 的三处改动（逐行复核，无越界）：

```diff
@@ -11,7 +11,7 @@
-        <version>4.1.0</version>
+        <version>4.2.0</version>
@@ -19,7 +19,7 @@
-        <spring-ai.version>2.0.0</spring-ai.version>
+        <spring-ai.version>2.1.0</spring-ai.version>
@@ -192,7 +192,7 @@
-                <version>2.0.0</version>          (spring-ai-bom)
+                <version>${spring-ai.version}</version>
```

阶段一记录于 `baseline-test.txt`：`clean compile` BUILD SUCCESS（仅 60 条 Spring AI 2.1 deprecation 警告）；`test` 升级前后均为 `Tests run: 427, Failures: 0, Errors: 0, Skipped: 1`，无新增失败；Java 源码零改动（`git status` 仅 pom 被修改）。本阶段未重复执行 `compile` / `test`。

## 二、步骤 5：启动冒烟

### 2.1 方法与注入项

在 `my-chat-server` 目录用后台任务执行 `.\mvnw.cmd spring-boot:run`，日志重定向到 `%TEMP%`（不落仓库）：

```powershell
$env:JAVA_HOME='C:\Users\Morton\.jdks\ms-25.0.4.1'
# PGSQL_PASS 在进程内从 mcp-server-database/.env 读取注入（未打印、未写入任何文件）
$env:PGSQL_PASS = <已从 .env 注入>
$env:OPENAI_API_KEY = 'dummy'
$env:EMBEDDING_MODEL_API_KEY = 'dummy'
$env:APP_MCP_ENABLED = 'false'
cd E:\Program files\projects\My-Chat\my-chat-server
.\mvnw.cmd spring-boot:run *> $env:TEMP\mychat-smoke.log
```

第二次启动仅多注入两个**运行时属性**（不改任何仓库文件）：

```powershell
$env:MANAGEMENT_HEALTH_MAIL_ENABLED = 'false'
$env:MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE = 'health,info,metrics,configprops'
```

### 2.2 第一次启动（原样配置）

启动成功日志（原始行）：

```text
2026-12-10T21:14:07.137+08:00  INFO 35548 --- [my-chat] [           main] o.s.boot.tomcat.TomcatWebServer          : Tomcat started on port 8100 (http) with context path '/'
2026-12-10T21:14:07.152+08:00  INFO 35548 --- [my-chat] [           main] com.mychat.Application                   : Started Application in 7.695 seconds (process running for 8.028)
```

health 原始响应（HTTP 状态码 + 响应体原文）：

```text
HTTP 503
{"groups":["liveness","readiness"],"status":"DOWN"}
```

补充：`/actuator/health/readiness` 与 `/actuator/health/liveness` 均返回 `HTTP 200 {"status":"UP"}`。

DOWN 的根因从日志可定位（原始行）：

```text
2026-12-10T21:14:12.774+08:00  WARN 35548 --- [my-chat] [omcat-handler-0] o.s.b.mail.health.MailHealthIndicator    : Mail health check failed
jakarta.mail.AuthenticationFailedException: failed to connect, no password specified?
	at jakarta.mail.Service.connect(Service.java:379) ~[jakarta.mail-api-2.1.5.jar:na]
	at org.springframework.mail.javamail.JavaMailSenderImpl.connectTransport(JavaMailSenderImpl.java:467) ~[spring-context-support-7.1.0.jar:7.1.0]
	at org.springframework.boot.mail.health.MailHealthIndicator.doHealthCheck(MailHealthIndicator.java:40) ~[spring-boot-mail-4.2.0.jar:4.2.0]
```

判定：`application.yaml` 的 `spring.mail.username/password` 取自 `PAPER_MAIL_USER` / `PAPER_MAIL_PASS`，两变量未设置（默认空），`MailHealthIndicator` 连 smtp.qq.com 认证失败 → 聚合 health 被判 DOWN。这是**外部凭据缺失**，不是 Spring AI / Boot 升级后的代码问题；不注入真实邮件凭据符合「不写密钥」约束。

> 补充（作者 2026-12-10 确认）：这些环境变量在作者的 IntelliJ 运行配置中已设置，本地正常启动时 `/actuator/health` 应为 `UP`。本次冒烟为不读取真实凭据而未注入，DOWN 属冒烟环境差异，**不需要修改 `application.yaml`**。

### 2.3 第二次启动（运行时排除邮件健康指示器）

用 2.1 中的两个环境变量重跑，验证「除邮件外健康树是否全绿」：

```text
2026-12-10T21:15:10.878+08:00  INFO 32968 --- [my-chat] [           main] o.s.boot.tomcat.TomcatWebServer          : Tomcat started on port 8100 (http) with context path '/'
2026-12-10T21:15:10.892+08:00  INFO 32968 --- [my-chat] [           main] com.mychat.Application                   : Started Application in 8.509 seconds (process running for 8.848)
```

health 原始响应：

```text
HTTP 200
{"groups":["liveness","readiness"],"status":"UP"}
```

（两轮响应头 `Content-Type: application/vnd.spring-boot.actuator.v3+json`；Windows PowerShell 5.1 的 `Invoke-WebRequest` 把该类型响应体以 `Byte[]` 返回，报告中的 JSON 为按 UTF-8 解码后的原文，未做二次加工。）

**结论**：邮件指示器是唯一 DOWN 项；排除它后 `/actuator/health` 达到计划要求的 `{"status":"UP"}`。

### 2.4 关键日志行（两次启动一致）

```text
2026-12-10T21:14:01.984+08:00  INFO 35548 --- [my-chat] [           main] o.f.core.internal.command.DbValidate     : Successfully validated 18 migrations (execution time 00:00.062s)
2026-12-10T21:14:02.029+08:00  INFO 35548 --- [my-chat] [           main] o.f.core.internal.command.DbMigrate      : Current version of schema "public": 18
2026-12-10T21:14:02.032+08:00  INFO 35548 --- [my-chat] [           main] o.f.core.internal.command.DbMigrate      : Schema "public" is up to date. No migration necessary.
2026-12-10T21:14:04.169+08:00  INFO 35548 --- [my-chat] [           main] o.s.a.v.pgvector.PgVectorStore           : Using the vector table name: vector_store. Is empty: false
2026-12-10T21:14:04.170+08:00  INFO 35548 --- [my-chat] [           main] o.s.a.v.pgvector.PgVectorStore           : Initializing PGVectorStore schema for table: vector_store in schema: public
2026-12-10T21:14:04.170+08:00  INFO 35548 --- [my-chat] [           main] o.s.a.v.pgvector.PgVectorStore           : vectorTableValidationsEnabled false
2026-12-10T21:14:04.170+08:00 DEBUG 35548 --- [my-chat] [           main] o.s.a.v.pgvector.PgVectorStore           : Skipping the schema initialization for the table: public.vector_store
```

- Flyway 18 个迁移 validate 通过，schema 版本 18，**本次未执行任何新迁移**（与「表结构不变」要求一致）。
- PgVector 2.1 新行为可见：先查表发现 `Is empty: false`，随后 `Skipping the schema initialization`，全程无 dimension / `getDimensions` 相关日志，说明没有在启动期调用 embedding 模型维度接口。

### 2.5 异常与告警审查（对两轮日志全文 grep）

| 检查项 | 命中数（run1 / run2） |
|---|---|
| `BeanCreationException` | 0 / 0 |
| `FlywayException` | 0 / 0 |
| `validate failed` | 0 / 0 |
| `Migration V…`（新迁移执行） | 0 / 0 |
| `dimension` / `getDimensions` | 0 / 0 |
| `spring_ai_chat_memory` | 0 / 0 |
| `APPLICATION FAILED TO START` | 0 / 0 |
| `BUILD FAILURE` | 0 / 0 |

出现的 WARN（均为升级前既有的启动噪声，与 2.1 无关）：

```text
1x WARN MyBatis-Plus: Can not find table primary key in Class: "...PaperCooldown"
1x WARN MyBatis-Plus: class ...PaperCooldown, Not found @TableId annotation
1x WARN CaffeineCacheMetrics: The cache 'llmModels' is not recording statistics
1x WARN SyncMcpSamplingProvider: No sampling methods found
2x WARN MailHealthIndicator: Mail health check failed        （仅 run1）
```

### 2.6 停服与端口确认

```text
STOPPING_JAVA_PID=35548 ; PORT_8100_LISTEN_AFTER_STOP=0 ; JAVA_PROCESS_ALIVE=False
STOPPING_JAVA_PID2=32968 ; PORT_8100_LISTEN_AFTER_STOP2=0 ; JAVA2_ALIVE=False
MVNW_EXIT=1 / MVNW2_EXIT=1   ← 强杀 JVM 导致 mvnw 以 1 退出（日志尾部 MojoExecutionException），
                               非启动失败；两轮均先出现 Started Application 才停服
```

### 2.7 附带核对（计划步骤 3 的遗留项）

用 run2 的 `/actuator/configprops` 核对 `application.yaml` 中 `spring.ai.openai.client.connect-timeout: 10s` / `read-timeout: 600s` 是否真正绑定：

- `OpenAiCommonProperties`（prefix `spring.ai.openai`）的 `inputs` 只有 `baseUrl` / `maxRetries` / `apiKey` / `gitHubModels` / `microsoftFoundry` / `connectionPoolMetricsEnabled` / `customHeaders`，**没有任何 timeout 键**；
- 全文档检索 `connectTimeout` / `connect-timeout` / `read-timeout`：除其他组件自带的 `readTimeout`（如 task execution）外，无 OpenAI 相关命中。

结论：这对属性未生效（与计划「疑似从未生效」一致）。**只记录，未修改**。

## 三、步骤 6：文档同步

| 文件 | 改动 | 复核证据 |
|---|---|---|
| `AGENTS.md` | 第 32 行技术栈：`Spring Boot 4.1.0` → `4.2.0`；`Spring AI 2.0.0` → `2.1.0` | `Select-String 'Spring AI 2.0.0' AGENTS.md` → **0 命中**；新行为 `- 后端：Spring Boot 4.2.0；Java 25；Spring AI 2.1.0（spring-ai-bom）；MyBatis-Plus 3.5.15；PostgreSQL 驱动 42.7.3；Flyway；pgvector` |
| `docs/问题日志/问题日志.md` | 追加 `# [13-2026/12/10] 升级 Spring AI 2.1.0`（+48 行），覆盖：Boot 4.2 是 2.1 的前置 / Message Parts 影响面（自研落库 + Memory Advisor 两条路径）/ `replay-reasoning-content` / PgVector `distance` 语义与「先查表再问模型」/ Session Memory 顺延且旧数据放弃；另记录冒烟结论与超时属性未生效 | `git diff` 该文件仅新增 48 行，无删改 |
| `docs/my-chat项目介绍.md` | **未改动**（核对后无版本号可改） | 全文 grep `4.1.0` / `2.0.0` / `2.1.0` / `4.2.0`：0 命中；仅两处 `Spring AI 2.0` 历史事实（L1329 `streamable-http.connections` 不支持 YAML 写 headers、L1486 已删除 `streamToolCallResponses`），按指令保留 |

补充核对：`requirements.html` 中「仍固定在 2.0.0 / 4.1.0」属于本次需求的**升级前基线描述**，目标是 `2.1.0 / 4.2.0`，与 pom 一致，无需修改（未改动）。

文中引用的代码事实均已复核：`ReasoningContentExtractor` 全仓库仅命中自身（无调用方）；`OrchestrateTurnPersistence` L62 `new AssistantMessage(assistant.toString())`；`ChatClientAssembler` L68/L92 `MessageChatMemoryAdvisor`；`KnowledgeRetrievalService.scoreOf()` L341–351 优先 `getScore()`、回落 `metadata.distance`。

## 四、步骤 7：收尾复核

### 4.1 `git status --short`（原始输出）

```text
 M "docs/\351\227\256\351\242\230\346\227\245\345\277\227/\351\227\256\351\242\230\346\227\245\345\277\227.md"
 M my-chat-server/pom.xml
?? docs/requirements/spring-ai-2-1-upgrade/
?? mcp-server-crawler/src/crawler_mcp/__pycache__/
?? mcp-server-crawler/src/crawler_mcp/adapters/__pycache__/
?? mcp-server-crawler/tests/__pycache__/
```

（`__pycache__` 三个目录是本次之前就存在的未跟踪产物，与本次升级无关，未处理。）

### 4.2 `git diff --stat`（原始输出）

```text
 ...227\256\351\242\230\346\227\245\345\277\227.md" | 48 ++++++++++++++++++++++
 my-chat-server/pom.xml                             |  6 +--
 2 files changed, 51 insertions(+), 3 deletions(-)
```

### 4.3 改动文件与允许集合对照

| 改动文件 | 计划步骤 7 允许集合 | 是否在集合内 |
|---|---|---|
| `my-chat-server/pom.xml` | pom.xml | ✅ |
| `docs/问题日志/问题日志.md` | 问题日志 | ✅ |
| `AGENTS.md` | AGENTS.md | ✅ |
| `docs/requirements/spring-ai-2-1-upgrade/verification.md`（新建） | 本目录产出物 | ✅ |
| `docs/requirements/spring-ai-2-1-upgrade/baseline-test.txt`（阶段一新建） | 本目录产出物 | ✅ |
| `docs/requirements/spring-ai-2-1-upgrade/plan.md`、`requirements.html`（本任务前已存在，未跟踪） | 本目录产出物 | ✅ |

- **无** `application.yaml` 改动、**无** `*.java` 改动（阶段一零适配）、**无** Flyway 脚本 / 表结构改动、**无**依赖版本升级（MyBatis-Plus 3.5.15 保持）。
- 无格式化噪声：pom 仅 3 行增删；问题日志整块新增；文件编码 UTF-8 无 BOM、行尾统一 CRLF（`CRLF_COUNT=2403`、`LONE_LF_COUNT=0`，与改动前一致）。
- 未 commit：`git log --oneline -1` 仍为 `ed7930a feat(agent): 落地 Plan C 进阶版 ...`。

## 五、偏差、未执行项与风险

1. **health 原样非 UP（偏差已如实记录）**：原样配置下 `{"status":"DOWN"}`（503），根因是邮件健康检查缺 `PAPER_MAIL_USER/PASS`（外部凭据）；用运行时属性 `management.health.mail.enabled=false` 排除后得到 `{"status":"UP"}`（200）。仓库未做任何配置改动，是否长期排除该指示器由用户决定。
2. **未重复执行** `clean compile` / `test`：阶段一已完成并有产物（`baseline-test.txt`），本阶段只复核其 `git diff` 与测试数字。
3. **未做**真实模型对话回归、前端回归、Flyway 历史表直查（MCP 未启动）：均在计划范围外；Flyway 结论依据启动日志。
4. **超时属性未生效**（`spring.ai.openai.client.*`）是升级前既有问题，本次只记录；如需修复应另开任务。
5. 本环境为 Windows PowerShell 5.1（`Invoke-WebRequest` 无 `-SkipHttpErrorCheck`），health 503 响应体通过 `WebException.Response` 流读取，已在上文注明。
