# mcp-server-database 升级为可配置多数据源

- **类别**：新增功能
- **分类判据**：命中判别树 Gate 3——「同一进程内同时连多个库、由 AI 选源」是现有系统从未提供的能力；关掉现有实现也做不到，不是改做法，是从 0 到 1。
- **状态**：可执行
- **关联需求文档**：`requirements.html`
- **关联原型**：无（纯后端 MCP 改造，不涉及页面，按 skill 规则不出 prototype.html）
- **目录**：`docs/requirements/multi-datasource-mcp/`

## 1. 问题陈述

现在 `mcp-server-database` 一个进程只连一个库：`DB_TYPE` 决定加载 `application-postgres.yaml` 还是 `application-mysql.yaml`，PG ↔ MySQL 切换必须先 `stop.bat` 再双击另一个 `start-*.bat`，切换期间 AI 侧工具调用全部失败，且 `.cursor/mcp.json` 无需改但连接会断。

用户要的是：**一次启动、配置里登记多个数据源、AI 在调用时用参数选源**，免去重启与切换成本；同时把工具描述写规范，减少 AI 因参数格式不对而反复试错。

**成功判据**：服务起一次，`list_datasources` 能同时列出 PG 与 MySQL 两个源；同一次会话里对两个源各执行一条 SQL，响应各自回显正确的数据源 id，全程不重启进程。

## 2. 范围

**覆盖**

| 文件 / 模块 | 动作 |
|---|---|
| `mcp-server-database/datasources.yaml` | 新建（仓库存模板，密码走环境变量引用） |
| `src/main/resources/application.yaml` | 改：加 `spring.config.import`，去掉 `spring.datasource` 依赖，版本号 1.1.0 → 2.0.0 |
| `src/main/resources/application-postgres.yaml` / `application-mysql.yaml` | 删 |
| `config/DatabaseMcpProperties.java` | 改：全局策略 + `List<DataSourceDef>` + `default-id` + 探活开关 |
| `config/DataSourceDef.java` | 新建：单数据源配置模型 |
| `config/DataSourceContext.java` | 新建：单个数据源的运行时上下文（池 / JdbcTemplate / 方言 / 生效策略 / 探活状态） |
| `config/DataSourceRegistry.java` | 新建：注册表，构建池、解析 id、并行探活、优雅关闭 |
| `config/DataSourceIdResolver.java` | 新建：id 归一化与容错解析（纯静态，可单测） |
| `config/CatalogDialectConfiguration.java` | 删（方言改为按源创建） |
| `service/ConnectionInfoService.java` | 改：从读全局 URL 改为按上下文产出快照 |
| `service/DatabaseCatalogService.java` | 改：按 datasourceId 路由 |
| `service/DatabaseQueryService.java` | 改：按 datasourceId 路由，只读判定用该源策略 |
| `service/ResultSanitizer.java` | 改：支持按源传入 `maxCellLength`（保留现有构造与方法，新增重载） |
| `service/DatabaseTools.java` | 改：7 个工具加 `datasource` 参数 + 新增 `list_datasources` + 重写全部 description/title/annotations |
| `scripts/start.bat` | 新建 |
| `scripts/_run.ps1` | 改：去掉 `-DbType`，不再设 `SPRING_PROFILES_ACTIVE` |
| `scripts/start-postgres.bat` / `start-mysql.bat` | 删 |
| `.env.example` | 改：说明密码变量与 `datasources.yaml` 的引用关系 |
| `README.md`、`AGENTS.md`、`docs/Cursor本地MCP接入提醒.md` | 改：删掉「一次只连一种库 / 切换先 stop」的说法 |
| `src/test/...` | 改：`MysqlLiveSmokeTest` 适配；新增 `DataSourceIdResolverTest`、`DataSourceWiringTest` |

**明确不做**

- 不改 `my-chat-server` 的任何代码与配置。工具名不变、`datasource` 参数可选，旧调用行为保持（走默认源）。
- 不做跨库联查（一条 SQL 同时打两个源）、不做动态增删数据源（改配置需重启）、不做运行时连接池热更新。
- 不碰云库 / SSH 隧道 / Adminer 相关流程。
- 不新增 Maven 依赖（连接池用 `spring-boot-starter-jdbc` 自带的 HikariCP）。
- 不新增自动化真实连库测试（按确认结论，验收走手工冒烟；`MysqlLiveSmokeTest` 仍保持 env 门控、默认跳过）。
- 不改 `stop.bat`、不改端口 8102、不改 `.cursor/mcp.json`。

## 3. 实施步骤

### 步骤 1：配置模型与配置文件

- **做什么**
  1. 新建 `DataSourceDef`（Lombok `@Data`），字段：`id` / `name` / `dialect` / `jdbcUrl` / `username` / `password` / `readOnly` / `maxRows` / `maxCellLength` / `queryTimeoutSeconds` / `enabled`。策略项用包装类型（`Boolean` / `Integer`），`null` 表示继承全局。
  2. 改 `DatabaseMcpProperties`：保留全局 `readOnly` / `dialect` 之外的全局项（`maxRows`、`queryTimeoutSeconds`、`maxCellLength`、`sensitiveColumnPatterns`），删掉 `dialect` 与 `connectionLabel`（已下移到每个源），新增 `List<DataSourceDef> datasources`、`String defaultId`、`boolean probeOnStartup = true`、`int probeTimeoutSeconds = 3`。
  3. 新建 `mcp-server-database/datasources.yaml`，内容按下面模板（PG 与 MySQL 各一个源，值对齐现有 `application-*.yaml`，密码用环境变量引用且带空默认值，避免启动即炸）：
     ```yaml
     # 多数据源清单；密码一律走 .env（由 scripts/_run.ps1 载入进程环境变量），本文件不写明文
     app:
       database:
         default-id: pg_local
         datasources:
           - id: pg_local
             name: 本机 PostgreSQL 开发库
             dialect: postgresql
             jdbc-url: ${PGSQL_JDBC_URL:jdbc:postgresql://localhost:5432/postgres?currentSchema=public}
             username: ${PGSQL_USER:postgres}
             password: ${PGSQL_PASS:}
           - id: mysql_local
             name: 本机 MySQL 开发库（VM Docker）
             dialect: mysql
             jdbc-url: ${MYSQL_JDBC_URL:jdbc:mysql://192.168.150.102:3306/?useSSL=true&sslMode=PREFERRED&allowPublicKeyRetrieval=true&characterEncoding=utf8}
             username: ${MYSQL_USER:root}
             password: ${MYSQL_PASS:}
     ```
  4. `application.yaml` 加：
     ```yaml
     spring:
       config:
         import: optional:file:./datasources.yaml
     ```
     `optional:` 的意义：文件缺失不让 Spring 启动失败，由注册表给出可读错误。
  5. 删 `application-postgres.yaml`、`application-mysql.yaml`，删 `application.yaml` 里的 `spring.profiles.active`（`DB_TYPE` 概念作废）。
- **涉及文件**：`datasources.yaml`（新）、`config/DataSourceDef.java`（新）、`config/DatabaseMcpProperties.java`、`src/main/resources/application.yaml`、两个 profile yaml（删）
- **完成判据**：`.\mvnw.cmd -q -DskipTests compile` 通过；启动日志能打印出解析到的 2 个源 id（此时服务层还没接，允许先只有注册表日志）。

### 步骤 2：数据源注册表

- **做什么**
  1. `DataSourceIdResolver`（纯静态，无 Spring 依赖）：
     - `normalize(raw)`：`trim` + 小写；
     - `resolve(raw, knownIds, defaultId)`：空 → 默认 id；精确命中 → 命中；唯一前缀命中（`pg` → `pg_local`）→ 命中；方言名且该方言恰好一个源（`postgres` / `postgresql` / `mysql`）→ 命中；否则抛 `IllegalArgumentException`，消息末尾必须是 `，可用数据源: a, b；默认: a`，方便 AI 自我纠正。
  2. `DataSourceContext`：持有 `DataSourceDef def`、`HikariDataSource`、`JdbcTemplate`、`CatalogDialect`、`ConnectionInfoService`、生效后的 `readOnly/maxRows/maxCellLength/queryTimeoutSeconds`，以及 `volatile String state`（`up`/`down`/`unknown`）、`lastError`、`checkedAt`。提供 `markUp()` / `markDown(String err)`。
  3. `DataSourceRegistry`：
     - 构造：遍历 `properties.datasources`，跳过 `enabled=false`；校验 `id` 非空且大小写不敏感唯一、`jdbcUrl` 非空、`dialect` 缺失时从 URL 前缀推断（`jdbc:mysql:` → mysql，否则 postgresql）；非法配置直接抛异常并指明是哪一条（启动即失败，这是配置错误不是运行时错误）。
     - 池参数固定：`maximumPoolSize=3`、`minimumIdle=0`、`connectionTimeout=3000`、`validationTimeout=2000`、`initializationFailTimeout=-1`、`poolName="mcpdb-" + id`。`initializationFailTimeout=-1` 保证「库没开」不会让服务起不来。
     - `probeAll()`：`probeOnStartup=false` 时跳过；否则用临时线程池并行对每个源执行 `SELECT 1`（`JdbcTemplate#setQueryTimeout(probeTimeoutSeconds)`），成功 `markUp`，失败 `markDown(e.getMessage())` 并 `log.warn`，**绝不抛出**。
     - 实现 `SmartLifecycle`（或 `ApplicationRunner` + `DisposableBean`）：启动后探活，关闭时 `close()` 所有池。
     - `all()` / `get(rawId)` / `getDefault()` / `defaultId()` / `isEmpty()`。
     - 空清单不阻断启动：`log.error` 一条带修复指引（"未配置任何数据源，请检查 mcp-server-database/datasources.yaml"），工具层返回可读错误。
- **涉及文件**：`config/DataSourceIdResolver.java`、`config/DataSourceContext.java`、`config/DataSourceRegistry.java`、`Application.java`（确保 `@EnableConfigurationProperties` 仍覆盖）
- **完成判据**：`DataSourceIdResolverTest` 覆盖 6 种输入（空 / 精确 / 大写 / 前缀 / 方言 / 未知）全绿；服务能起来且日志出现两个源的探活结果。

### 步骤 3：服务层按源路由

- **做什么**
  1. `ConnectionInfoService` 去掉 `@Service` 与 `@Value("${spring.datasource.url}")`，改为 `new ConnectionInfoService(DataSourceDef def, EffectivePolicy policy)`；`snapshot()` 增加 `datasourceId` 与 `name` 字段，并保留 `label = id`（兼容旧文档里「确认 label」的说法）；删除 `fullInfo()`（职责上移到 `DatabaseTools`）。**保留 `static Parsed parse(String url)` 与 `record Parsed` 原样**，现有 4 个解析测试不动。
  2. `DatabaseCatalogService`：每个方法首参加 `String datasourceId`，内部 `registry.get(datasourceId)` 取上下文，`wrap(...)` / `wrapObject(...)` 改为接收上下文，`connection` 块来自该上下文。
  3. `DatabaseQueryService`：`execute(String datasourceId, String sql, Integer maxRows)`；`SqlGuard.validate(sql, ctx.readOnly())`；MySQL 会话级只读那三行改用 `ctx.isMysql()`；超时用 `ctx.queryTimeoutSeconds()`；`connection` 块来自该上下文。调用成功后顺带 `ctx.markUp()`（覆盖「启动时库没开、后来起来了」的场景）。
  4. `ResultSanitizer`：保留 `sanitize(List<Map>)`（走全局 `maxCellLength`）供现有测试与调用方使用；新增 `sanitize(List<Map>, int maxCellLength)`，`patterns` 仍取全局。
- **涉及文件**：`service/ConnectionInfoService.java`、`service/DatabaseCatalogService.java`、`service/DatabaseQueryService.java`、`service/ResultSanitizer.java`、`config/CatalogDialectConfiguration.java`（删）
- **完成判据**：`.\mvnw.cmd -q -DskipTests compile` 通过；`ResultSanitizerTest`、`ConnectionInfoServiceTest` 不改断言仍全绿。

### 步骤 4：工具层签名、描述与 annotations

- **做什么**
  1. 每个工具加统一末位或首位可选参数（统一放**首位**，便于阅读 schema）：
     ```java
     @McpToolParam(required = false,
         description = "数据源 id，取自 list_datasources 的 id 字段（如 pg_local / mysql_local）；省略则用默认源。不接受 JDBC URL。")
     String datasource
     ```
  2. 新增 `list_datasources`（无参），返回 `kind/count/defaultDatasource/datasources[]/usage`，每项含 `id/name/dialect/readOnly/jdbcHost/jdbcPort/jdbcDatabase/schemaHint/state/lastError/checkedAt`。
  3. 全部工具补 `title` 与 `annotations`：
     - 只读类（`connection_info`、`list_datasources`、`list_schemas`、`list_tables`、`describe_table`、`describe_tables`、`flyway_status`）：`readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false`
     - `execute_sql`：`readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = false`
  4. description 按「做什么 + 前置/依赖 + 参数格式 + 失败时怎么办」四段写，长度控制在 2–3 句。定稿文案：
     - `list_datasources`：`列出本服务已配置的全部数据源（id/名称/方言/主机/库/只读/探活状态）。除本工具外，所有工具都用这里返回的 id 作为 datasource 参数；首次调用任何数据库工具前先调本工具。state=up|down|unknown 表示最近一次探活或调用结果：任何工具调用成功都会转为 up，所以 down 时仍可直接调用（库恢复后会自动变 up）。`
     - `connection_info`：`返回指定数据源（省略=默认源）的连接摘要与只读/截断策略，用于开局核对是否连对库。想看全部数据源请改调 list_datasources。`
     - `list_schemas`：`列出指定数据源上的非系统 schema（MySQL 下为 database）。先调本工具拿到 schema 名，再传给 list_tables / describe_table。`
     - `list_tables`：`列出某 schema/database 下的表及表注释。schema 省略时 PG 用 public、MySQL 用该源 URL 中的库名；MySQL 若两处都没有库名会报错并列出可用 database。`
     - `describe_table`：`查看单表结构：列（名/类型/可空/默认值/注释）、主键、索引、外键、表注释。table 只写表名，不要带 schema 前缀。`
     - `describe_tables`：`批量查看多表结构，tables 为逗号分隔的表名（如 user,orders），单次最多 20 张；不要加引号或 schema 前缀。`
     - `flyway_status`：`读取指定数据源 flyway_schema_history 最近 20 条与 latestVersion；表不存在时返回 available=false，这不是错误。`
     - `execute_sql`：`执行单条 SQL。默认只读：仅允许 SELECT/WITH/EXPLAIN/SHOW/DESC，readOnly=false 的源才允许写；禁止多语句，结尾不要分号。结果按 maxRows 截断、敏感列脱敏、超长单元格截断。`
  5. 参数 description 定稿（关键项）：
     - `schema`：`schema 名（PG）或 database 名（MySQL）；省略时 PG=public，MySQL=该源 URL 中的库名。`
     - `table`：`表名，不含 schema 前缀。`
     - `tables`：`逗号分隔表名，例如 llm_model,chat_sessions；单次最多 20 张。`
     - `sql`：`单条 SQL，不要结尾分号，不要含多条语句。`
     - `maxRows`：`本次最多返回行数，1~服务端上限（默认 200）；省略用上限。`
  6. 参数非法时抛 `IllegalArgumentException`，消息含目标 id 与可用 id（来自 resolver），保证 AI 一次就能改对。
- **涉及文件**：`service/DatabaseTools.java`
- **完成判据**：`.\mvnw.cmd -q -DskipTests compile` 通过；启动后在客户端 `tools/list` 能看到 8 个工具，且每个工具 inputSchema 含 `datasource`。

### 步骤 5：启动脚本与 `.env.example`

- **做什么**
  1. 新建 `scripts/start.bat`：
     ```bat
     @echo off
     title mcp-server-database [multi-datasource]
     cd /d "%~dp0"
     powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0_run.ps1"
     echo.
     pause
     ```
  2. `_run.ps1`：删 `param([DbType])` 与 `Set-Item Env:DB_TYPE` / `SPRING_PROFILES_ACTIVE`；保留 `.env` 载入逻辑；启动前检查 `datasources.yaml` 是否存在，缺失则 `Write-Error` 并退出 1；再检查 `.env` 里 `PGSQL_PASS` / `MYSQL_PASS` 是否**至少有一个非空**（都是空只告警，不阻断——允许某人只想用其中一个源）；最后 `& $mvnw spring-boot:run`。
  3. 删 `scripts/start-postgres.bat`、`scripts/start-mysql.bat`。
  4. `.env.example`：保留 `PGSQL_*` / `MYSQL_*` 变量名（与你现有 `.env` 兼容），删掉已失效的 `DB_TYPE` 与 `APP_DATABASE_CONNECTION_LABEL`，加一段注释说明「变量名由 `datasources.yaml` 里的 `${...}` 引用，改 yaml 才需要改这里」。
- **涉及文件**：`scripts/start.bat`（新）、`scripts/_run.ps1`、`scripts/start-postgres.bat`（删）、`scripts/start-mysql.bat`（删）、`.env.example`
- **完成判据**：双击 `start.bat` 能起服务并打印已加载数据源；`start-postgres.bat` / `start-mysql.bat` 不再存在。

### 步骤 6：测试适配与新增

- **做什么**
  1. `MysqlLiveSmokeTest`：删 `@ActiveProfiles("mysql")`；改为注入 `DataSourceRegistry`，用 `registry.get("mysql_local")` 拿上下文；仍由 `MYSQL_SMOKE=true` 门控。
  2. 新增 `DataSourceIdResolverTest`（纯单测，不建 Spring 上下文）：空值走默认、精确、大写、唯一前缀、方言名、未知抛错且消息含可用列表。
  3. 新增 `DataSourceWiringTest`（`@SpringBootTest(properties = {"app.database.probe-on-startup=false"})`）：断言 `list_datasources` 返回 2 条、`defaultDatasource=pg_local`、每条都有 `state` 字段；再断言 `executeSql("does-not-exist", ...)` 抛出的消息含 `pg_local`。
  4. 确认 `SqlGuardTest`、`ResultSanitizerTest`、`ConnectionInfoServiceTest` 无需改动即通过。
- **涉及文件**：`src/test/java/com/mcpserver/MysqlLiveSmokeTest.java`、`src/test/java/com/mcpserver/config/DataSourceIdResolverTest.java`（新）、`src/test/java/com/mcpserver/DataSourceWiringTest.java`（新）
- **完成判据**：`.\mvnw.cmd test` 全绿（`MysqlLiveSmokeTest` 显示 skipped 也算通过）。

### 步骤 7：清理旧 profile 残留

- **做什么**：删 `CatalogDialectConfiguration.java`；全局搜 `spring.datasource` / `DB_TYPE` / `SPRING_PROFILES_ACTIVE` / `connection-label`，确认除文档外无残留引用；`target/classes` 下旧 `application-*.yaml` 会随 `mvn clean` 消失，不必手动处理。
- **涉及文件**：`config/CatalogDialectConfiguration.java`（删）、全仓检索
- **完成判据**：`grep` 结果只剩文档里的历史说明；`.\mvnw.cmd clean test` 通过。

### 步骤 8：文档同步

- **做什么**
  1. `mcp-server-database/README.md`：能力表加 `list_datasources` 与 `datasource` 参数列；「一键启动」改为单脚本；删除「切换库先 stop」；配置表改为 `datasources.yaml` 说明；冒烟清单改为「两源各查一次」。
  2. `AGENTS.md` 第 21 行（仓库结构表）、第 78–85 行（MCP 使用与排查步骤）：去掉「PostgreSQL 或 MySQL / 切换」表述，排查步骤改为「`8102` 是否已启动 → `list_datasources` 里目标源 `state` 是否为 up」。
  3. `docs/Cursor本地MCP接入提醒.md` 第 9、16–26、56 行：改为 `start.bat`，删切换步骤，自检工具改为 `list_datasources`。
- **涉及文件**：`mcp-server-database/README.md`、`AGENTS.md`、`docs/Cursor本地MCP接入提醒.md`
- **完成判据**：三份文档中不再出现「一次只连一种库」「先 stop 再换 start」「`start-postgres` / `start-mysql`」；命令与文件名都真实存在。

### 步骤 9：手工冒烟

- **做什么**：`stop.bat` → 双击 `start.bat` → 在 Cursor 或 DSH 里依次调：
  1. `list_datasources` → 两个源、`state` 均为 up、`defaultDatasource=pg_local`；
  2. `list_tables(datasource="pg_local")` → 返回 My-Chat 的表（如 `chat_sessions`）；
  3. `execute_sql(datasource="mysql_local", sql="SELECT 1 AS ok")` → `connection.datasourceId=mysql_local`；
  4. `execute_sql(sql="SELECT 1")`（不带 datasource）→ 走默认源且 `connection.datasourceId=pg_local`；
  5. `execute_sql(datasource="pg", sql="SELECT 1")` → 前缀命中，成功；
  6. `execute_sql(datasource="oracle", sql="SELECT 1")` → 报错文本含 `pg_local, mysql_local`。
- **完成判据**：6 条全部符合预期，其中第 5、6 条是为了证明「AI 传错也能一次改对」。

## 4. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定已配置两个源，当调用 `list_datasources`，则一次返回 `pg_local` 与 `mysql_local` 两条，且含 `defaultDatasource`、每条 `state` | 手工调用工具 / `DataSourceWiringTest` 断言 count=2 | 步骤 2、4、6 |
| 2 | 给定 MySQL 不可达，当服务启动，则进程不退出、日志有该源探活告警，PG 源仍可正常查询 | 连不上 MySQL 时启动，对 PG 源执行 `execute_sql` 成功 | 步骤 2、9 |
| 3 | 给定服务只启动一次，当在同一次会话中分别对两源执行 `execute_sql`，则两次响应 `connection.datasourceId` 分别正确、且无需重启 | 手工冒烟第 2、3 步 | 步骤 3、4、9 |
| 4 | 给定不带 `datasource` 参数调用任一工具，行为与改造前一致（走默认源） | 手工冒烟第 4 步 | 步骤 4 |
| 5 | 给定传 `pg` / `PG_LOCAL` / `" pg_local "` 等变体，当工具执行，则均命中 `pg_local` | `DataSourceIdResolverTest` + 手工冒烟第 5 步 | 步骤 2、6 |
| 6 | 给定传入不存在的 `datasource`，当工具调用失败，则错误信息列出全部可用 id 与默认 id | 手工冒烟第 6 步 / `DataSourceIdResolverTest` | 步骤 2、4 |
| 7 | 给定 `MYSQL_SMOKE` 未设置，`.\mvnw.cmd test` 全绿且不连任何真实库 | 命令输出 | 步骤 6、7 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险 | `datasources.yaml` 入库，若有人把明文密码写进去会随代码泄漏 | 全量用 `${ENV:default}` 引用；`password` 默认空；README 与 `.env.example` 各写一句「密码只进 .env」 |
| 风险 | 多 `DataSource` Bean 会让 Spring Boot 的 `DataSourceAutoConfiguration` / `JdbcTemplateAutoConfiguration` 回退；若清理不彻底会出现「找不到唯一候选」的启动报错 | 自己建全部 Bean，不依赖自动配置；步骤 7 专门清 `spring.datasource` 与 `CatalogDialect` 单例 |
| 风险 | 启动探活让启动变慢（每源 ≤3s） | 并行探活 + `probeTimeoutSeconds` 可配 + `probe-on-startup` 可关（测试用） |
| 风险 | `spring.config.import: optional:file:./datasources.yaml` 依赖工作目录，从别的目录起进程会读不到 | `_run.ps1` 先 `Set-Location $Root`；README 写明「必须在本目录启动」；文件缺失时注册表给出带绝对路径提示的错误 |
| 风险 | `@McpToolParam` 不支持 `defaultValue` / `enum`（已核实 `spring-ai-mcp-annotations-2.0.0`），无法把 id 列表写进 schema | 靠 `list_datasources` + 参数 description + 错误自解释 + id 归一化（前缀/方言/大小写）四层兜底 |
| 风险 | 破坏性变更：工具入参新增 `datasource` | 设为可选且缺省走默认源，旧调用零改动；`my-chat-server` 的工具白名单只用于设置页展示，不影响调用 |
| 依赖 | 本机 PG（localhost:5432）与 MySQL（192.168.150.102:3306）可达 | 不可达时服务仍能起，只是对应源 `state=down` |
| 未验证 | `my-chat-server` 设置页的 `catalog()` 工具清单不会列出 `list_datasources`（仅展示用） | 已排除在范围外；如需展示，另起一次小改动 |

## 6. 交付物

- [ ] `mcp-server-database/datasources.yaml`
- [ ] `config/DataSourceDef.java`、`config/DataSourceContext.java`、`config/DataSourceRegistry.java`、`config/DataSourceIdResolver.java`
- [ ] `DatabaseMcpProperties` / `ConnectionInfoService` / `DatabaseCatalogService` / `DatabaseQueryService` / `ResultSanitizer` / `DatabaseTools` 改造
- [ ] `scripts/start.bat`、`scripts/_run.ps1`、`.env.example`
- [ ] 删除 `application-postgres.yaml`、`application-mysql.yaml`、`CatalogDialectConfiguration.java`、`start-postgres.bat`、`start-mysql.bat`
- [ ] 测试：`DataSourceIdResolverTest`、`DataSourceWiringTest`、`MysqlLiveSmokeTest` 适配
- [ ] 文档：`README.md`、`AGENTS.md`、`docs/Cursor本地MCP接入提醒.md`
- [ ] `requirements.html` 已同步
