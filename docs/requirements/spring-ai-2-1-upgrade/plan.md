# Spring AI 2.0.0 → 2.1.0 升级（my-chat-server）

- **类别**：业务调整
- **分类判据**：Gate 1 无「已商定的预期行为」被违背；Gate 2 要的是系统行为（依赖版本变更）而非决策依据；Gate 3 属「改进已有」——把现存的 Spring AI 2.0.0 依赖换成 2.1.0，故为业务调整。
- **状态**：可执行（范围、深度、验收方式已由用户在两轮澄清中确认）
- **后续变更（2026-12-10）**：Session Memory 迁移已按用户要求当日执行完毕（Flyway V19 + 代码替换），本文「明确不做」里关于它的条目已过期，最新事实见 `docs/问题日志/问题日志.md` 第 14 条。
- **关联需求文档**：`requirements.html`
- **关联原型**：无（本次不涉及前端 / 小程序页面）
- **基准日期**：2026-12-10

## 1. 问题陈述

`my-chat-server` 仍固定在 Spring AI 2.0.0 / Spring Boot 4.1.0。Spring AI 2.1.0 于 2026-11-20 GA，官方升级文档明确要求与 Spring Boot 4.2 一起升级；2.1.0 除修复 CVE 外，还改动了消息模型（Message Parts）、OpenAI `reasoning_content` 回传、PgVector `distance` 元数据语义等行为。用户要把后端升到 2.1.0，同时保持现有主聊天链路行为不变。

**成功判据**（可观察）：

1. Maven 依赖树中所有 `org.springframework.ai` 构件为 `2.1.0`，`spring-boot-starter-parent` 为 `4.2.0`；
2. `.\mvnw.cmd clean compile` BUILD SUCCESS；
3. `.\mvnw.cmd test` 的失败用例集合不劣于升级前基线（理想为零）；
4. 应用能启动，`GET http://localhost:8100/actuator/health` 返回 `{"status":"UP"}`，Flyway 无校验失败、无新增迁移。

## 2. 范围

**覆盖**

| 文件 / 模块 | 要做什么 |
|---|---|
| `my-chat-server/pom.xml` | parent 版本 `4.1.0` → `4.2.0`；`<spring-ai.version>` 改 `2.1.0`，并让 `dependencyManagement` 里的 BOM 引用 `${spring-ai.version}`（当前第 195 行写死 `2.0.0`，第 22 行属性根本没被使用） |
| `com.mychat.mcp.*` | 若 2.1 的 MCP 客户端 API 有签名变化，最小适配（不改自研的容错发现逻辑） |
| `com.mychat.config.*` / 记忆与轨迹相关类 | 仅当编译或运行期必需时适配；`ChatMemory` 在 2.1 只是弃用，预期不动 |
| `my-chat-server/src/main/resources/application.yaml` | 仅在实测证明 2.1 必需时调整（如 reasoning 回传开关）；不做顺手改 |
| `AGENTS.md`、`docs/问题日志/问题日志.md`、`docs/my-chat项目介绍.md` | 同步版本号与本次踩坑记录 |

**明确不做**

- **不做 Session Memory 迁移**：用户已确认分两期——`ChatMemory` / `MessageChatMemoryAdvisor` 在 2.1 仅标记 deprecated（3.0.0 才移除），本次保留原样，Session Memory 另开一次变更。
- 不动 `spring_ai_chat_memory`、`vector_store` 表结构，不新增 / 不修改任何 Flyway 脚本。
- 不升级 `mcp-server-database`（它也用 `spring-ai-bom`，但不在本次范围）。
- 不升级 MyBatis-Plus、PostgreSQL 驱动、PDFBox、POI、OkHttp 等非必要依赖。若 Boot 4.2 强制要求，**停下来向用户确认**，不得自行升级。
- 不做真实模型对话回归（验收只到编译 + 单测 + 启动冒烟）；不改前端；不清理历史数据。

## 3. 实施步骤

> 每步都有可判定的完成判据；步骤按依赖排序。

### 步骤 0：记录升级前基线

- **做什么**：在仍是 2.0.0 的状态下执行 `.\mvnw.cmd test`，把结果摘要（含失败用例名）写入 `docs/requirements/spring-ai-2-1-upgrade/baseline-test.txt`。
- **涉及文件**：`my-chat-server/pom.xml`（只读）、新建 `baseline-test.txt`。
- **完成判据**：文件存在，且记录了 `Tests run: X, Failures: Y, Errors: Z, Skipped: N`；失败用例逐个列出。
- **为什么先做**：项目有 130+ 测试文件，若升级前就有失败，"全绿"这条验收会不可判定。

### 步骤 1：改 pom 版本

- **做什么**：
  1. `<parent>` 的 `<version>4.1.0</version>` → `4.2.0`；
  2. `<spring-ai.version>2.0.0</spring-ai.version>` → `2.1.0`；
  3. `dependencyManagement` 中 `spring-ai-bom` 的 `<version>2.0.0</version>` → `<version>${spring-ai.version}</version>`。
- **涉及文件**：`my-chat-server/pom.xml`（第 14、22、195 行）。
- **完成判据**：
  - `.\mvnw.cmd -q help:evaluate -Dexpression=project.parent.version -DforceStdout` 输出 `4.2.0`；
  - `.\mvnw.cmd -q dependency:tree "-Dincludes=org.springframework.ai:*" -DforceStdout` 输出中不含 `2.0.0`。

### 步骤 2：编译并做最小适配

- **做什么**：`.\mvnw.cmd -q clean compile`，按报错做最小适配。
- **完成判据**：BUILD SUCCESS，0 error（deprecation warning 允许存在）。
- **失败时的处理顺序**（按命中项处理，不得越界重构）：
  1. **MCP 相关**（`SyncMcpToolCallbackProvider`、`McpToolNamePrefixGenerator`、`DefaultMcpToolNamePrefixGenerator`、`McpClientCustomizer`、`McpSyncClient.getClientInfo()`）：查 2.1 Javadoc 换等价 API，改动限制在 `com.mychat.mcp` 的 5 个文件——`TolerantMcpToolCallbackProvider`、`McpModuleConfiguration`、`FallbackSmitheryToolCallback`、`DefaultMcpToolBridge`、`McpToolsDiagnostics`。
  2. **ChatMemory / 记忆相关**（`ChatMemory`、`MessageChatMemoryAdvisor`、`JdbcChatMemoryRepository`、`MessageWindowChatMemory`）：预期只有弃用警告；若真报错，按 2.1 等价签名改 `AiConfiguration`、`ChatClientAssembler`、`OrchestrateTurnPersistence`、`ChatHistoryController`、`ChatAssistantTurnServiceImpl` 及 4 个 ActionHandler。
  3. **其他 API 变更**：以 2.1 官方文档/Javadoc 为准；单点改动超过 20 行或需要动业务语义时，先回报再动手。
- **禁止**：用 `@SuppressWarnings` 压错误、靠降级某个构件绕过、顺手改无关代码。

### 步骤 3：核对 4 个已知行为变化

只读代码与配置，不新增逻辑；结论写进问题日志。

| # | 变化 | 本项目现状 | 判定 |
|---|---|---|---|
| 1 | PgVector 把 `distance` 当保留元数据键 | `KnowledgeRetrievalService.scoreOf()`（第 341–357 行）已优先取 `doc.getScore()`，取不到才回落 `distance` | 不改代码；`KnowledgeRetrievalServiceTest` 通过即算过 |
| 2 | 流式块 `reasoningContent` 存累计值、新增 `getReasoning()` | `ReasoningContentExtractor` 在生产代码中**无任何调用方** | 不改；只需确认 `grep -r "ReasoningContentExtractor" src/main/java` 只命中自身 |
| 3 | 默认回传 `reasoning_content`（`replay-reasoning-content`，默认 true） | 自研落库只写文本（`OrchestrateTurnPersistence` 第 60–62 行 `new AssistantMessage(assistant)`）；但 `MessageChatMemoryAdvisor` 会把模型聚合后的消息存进记忆，2.1 下若聚合结果含 `ReasoningPart` 就会被回传 | 核对两条路径：自研写入确认无 parts；advisor 路径依赖"思考默认 disabled"（`application.yaml` 的 `extra-body.thinking.type`）不产生 reasoning；不改配置，结论写入问题日志 |
| 4 | `PgVectorStore` 启动时先查已有表、再问 embedding 模型 | `vector_store.embedding` 是 `vector(1536)`（`V1__init_common_schema.sql` 第 71 行），表由 Flyway 建 | 启动日志无 dimension 告警即算过 |

- **完成判据**：上表 4 行都有明确结论（改 / 不改 + 证据），写入 `docs/问题日志/问题日志.md` 第 13 条。
- **附带核对（不属本次修改）**：`application.yaml` 的 `spring.ai.openai.client.connect-timeout` / `read-timeout` 在 2.0 与 2.1 文档里都没有列出（文档只列 `spring.ai.openai.timeout`，默认 60s），疑似既有配置从未生效。启动后从 `/actuator/configprops` 或启动日志确认绑定结果，只记录不修改。

### 步骤 4：跑单测

- **做什么**：`.\mvnw.cmd test`。
- **完成判据**：失败用例集合 ⊆ 步骤 0 基线；新增失败必须修复，或证明为外部环境依赖（联网 / 本机服务）并在问题日志中记录。

### 步骤 5：启动冒烟

- **前置**：本机 PostgreSQL 可用，`PGSQL_PASS` 已设置；MCP 服务可以不在线（配置里 `initialized: false` 是惰性握手，不会拖垮启动）。
- **做什么**：`.\mvnw.cmd spring-boot:run`，等日志出现 `Started Application`，再执行
  `Invoke-RestMethod http://localhost:8100/actuator/health`；完成后 Ctrl+C 停服。
- **完成判据**：
  - health 返回 `{"status":"UP"}`；
  - 日志无 Flyway `validate` 失败、无 `spring_ai_chat_memory` 表结构相关异常、无 `BeanCreationException`；
  - 端口仍为 `8100`。

### 步骤 6：同步文档

- **做什么**：
  - `AGENTS.md` 技术栈行：Spring Boot `4.1.0` → `4.2.0`，Spring AI `2.0.0` → `2.1.0`；
  - `docs/问题日志/问题日志.md` 追加 `# [13-2026/12/10] 升级 Spring AI 2.1.0`，记录：Boot 4.2 是 2.1 的前置、Message Parts 影响面、`replay-reasoning-content`、PgVector `distance`、Session Memory 顺延到下一期；
  - `docs/my-chat项目介绍.md` 只改与版本强相关的表述（如"Spring AI 2.0 已删除 `streamToolCallResponses`"这类历史事实保留）。
- **完成判据**：`grep "Spring AI 2.0.0" AGENTS.md` 无命中；文档中的版本号与 `pom.xml` 一致。

### 步骤 7：收尾复核

- **做什么**：`git diff --stat` + 逐文件看 diff。
- **完成判据**：改动文件 ⊆ {`my-chat-server/pom.xml`、步骤 2 实际改到的 `*.java`、`application.yaml`（若必需）、`AGENTS.md`、`docs/问题日志/问题日志.md`、本目录两个产出物}；无格式化噪声。

## 4. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定升级后的 pom，当解析依赖，则 parent 为 4.2.0 且所有 `org.springframework.ai` 构件为 2.1.0 | `.\mvnw.cmd help:evaluate` + `dependency:tree` | 步骤 1 |
| 2 | 给定升级后的代码，当执行 `clean compile`，则 BUILD SUCCESS 且无编译错误 | 命令退出码 0 | 步骤 2 |
| 3 | 给定基线测试结果，当执行 `mvnw test`，则失败集合不扩大 | 与 `baseline-test.txt` 对比 | 步骤 0、4 |
| 4 | 给定本机 PG 与 `PGSQL_PASS`，当启动应用，则日志 `Started Application` 且 `/actuator/health` 为 `UP` | 观察日志 + `Invoke-RestMethod` | 步骤 5 |
| 5 | 给定已存在的数据库，当启动应用，则 Flyway 不新增迁移、无校验失败 | 启动日志 + `flyway_schema_history` 最近记录不变 | 步骤 5 |
| 6 | 给定升级后的仓库，当搜索 `AGENTS.md`，则技术栈版本与 `pom.xml` 一致 | `grep` | 步骤 6 |
| 7 | 给定最终 diff，当审阅，则不含 Session Memory 迁移、表结构变更、无关依赖升级 | `git diff` | 步骤 7 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险：Boot 4.2 生态 | `mybatis-plus-spring-boot4-starter` 3.5.15 未必适配 Boot 4.2（该 starter 最新为 3.5.19） | 先按 3.5.15 试；若启动失败定位到 MyBatis 自动配置，**停下向用户确认**是否升 3.5.19（AGENTS 硬性约束：不擅自升级依赖） |
| 风险：MCP 客户端 API | 2.1 改了 modern MCP 传输与 SDK 头处理，`SyncMcpToolCallbackProvider` / `McpToolNamePrefixGenerator` 可能变签名 | 编译期即暴露；按 2.1 Javadoc 最小适配，不动容错发现逻辑 |
| 风险：记忆仓储表 | 项目用 Flyway 自建 `spring_ai_chat_memory`，2.1 的 `JdbcChatMemoryRepository` 若校验表结构更严，启动会失败 | 若报结构不符，先停下核对 2.1 DDL 与 `V1` 差异；**不擅自改已发布迁移**，需新增版本时先确认 |
| 风险：流式 reasoning | 2.1 默认把 assistant 消息里的 `ReasoningPart` 回传成 `reasoning_content`，个别 OpenAI 兼容服务拒收该字段（历史问题日志第 4 条已踩过 400） | 当前 `extra-body.thinking.type=disabled`，预期不产生 reasoning；若真实调用报 400，设 `spring.ai.openai.chat.replay-reasoning-content: false`（留作下一期验证项） |
| 依赖：Spring Boot 4.2.0 | 2026-11-19 发布，距今约 3 周 | 只升到 4.2.0（当前唯一 GA 补丁版），不追 RC |
| 依赖：Maven 中央仓库 | 需能拉取 `spring-ai-bom:2.1.0`、`spring-boot-starter-parent:4.2.0` | 已在 Maven Central 核实存在（2026-11-19 发布） |
| 未验证：测试基线 | 尚未执行 `mvnw test`，当前是否全绿未知 | 步骤 0 必做，作为后续对照 |
| 未验证：超时属性 | `spring.ai.openai.client.*` 在 2.0/2.1 文档中均未出现，可能从未生效 | 启动后核对绑定结果，只记录，不在本次修 |
| 环境限制 | 当前 DSH 沙箱执行 `pwsh` 报 `windows-acl workspace grant failed`，命令无法运行 | 步骤 0/2/4/5 的命令请在 IntelliJ 终端或具备 workspace 写权限的 shell 执行 |

**回滚方式**：本次不涉及数据库结构变更，回滚仅为 `git revert` 升级提交 + `.\mvnw.cmd clean` 重新构建。若已产生 `target/` 产物，删掉重编译即可。

## 6. 交付物

- [ ] `my-chat-server/pom.xml`：parent 4.2.0、BOM 走 `${spring-ai.version}=2.1.0`
- [ ] 编译适配代码（若实际需要；不允许超出步骤 2 的清单）
- [ ] `docs/requirements/spring-ai-2-1-upgrade/baseline-test.txt` + 升级后测试结果
- [ ] 启动冒烟记录（health 响应 + 关键日志行）
- [ ] `AGENTS.md`、`docs/问题日志/问题日志.md` 更新
- [ ] `requirements.html` 已同步（范围、验收标准一致）
