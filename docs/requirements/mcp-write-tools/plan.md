# mcp-server-database 写工具与三端逐次审批 — 实施计划

> 状态：已确认　｜　分类：新增功能
> 生成日期：2026-12-16　｜　依据：requirements.html v1.0
> 关联需求文档：`requirements.html`
> 关联原型：无（纯后端 MCP 服务与客户端配置文档，不涉及前端/小程序页面，按 skill 规则不出 `prototype.html`）
> 目录：`docs/requirements/mcp-write-tools/`

## 1. 问题陈述

`mcp-server-database` 目前对外表现为只读：全局 `app.database.read-only: true`，现有工具只有查询、元数据与 `execute_sql`。虽然 `execute_sql` 在某个源配置 `read-only: false` 时能在服务端执行写 SQL，但没有结构化的增删改入口，也没有把写操作与读操作在客户端审批层面分开；AI 无法在受控前提下安全地做 INSERT / UPDATE / DELETE / 表级 DDL，开发者也无法保证每次写执行前都经过 IDE 用户审查。

本次要在**继续默认全只读**的前提下：新增独立的 `insert_row` / `update_row` / `delete_row` / `execute_ddl` 写工具；把 `execute_sql` 固定为只读；让写工具仅对显式 `read-only: false` 的源可用；并为 Cursor、DeepSeek Harness（DSH）、Qoder 提供让写工具每次执行前都触发用户审查的配置与配套能力。

**成功判据**：开发者在本机开发源上让 AI 执行写操作时，Cursor / DSH / Qoder 任一客户端都会在工具执行前弹出用户审查；批准后 DML 或表级 DDL 生效并返回明确摘要，拒绝或只读源被拒时数据库零改动；`execute_sql` 在任何源上都无法执行写语句；整批写操作任一项失败时全部回滚。

## 2. 范围声明

**覆盖**

| 文件 / 模块 | 动作 |
|---|---|
| `mcp-server-database/src/main/java/com/mcpserver/sql/WriteSqlBuilder.java` | 新增：按方言安全引用标识符、构建 INSERT/UPDATE/DELETE 参数化 SQL 的纯静态工具 |
| `mcp-server-database/src/main/java/com/mcpserver/sql/SqlGuard.java` | 修改：新增 `validateDdl(String)`，只放行表/索引/视图级 DDL，继续拦截多语句、库级/系统级与危险语句 |
| `mcp-server-database/src/main/java/com/mcpserver/service/DatabaseWriteService.java` | 新增：读写权限检查、schema 解析、批量事务、DDL 执行、服务端摘要日志 |
| `mcp-server-database/src/main/java/com/mcpserver/service/DatabaseTools.java` | 修改：新增 4 个写工具与 annotations/描述；修改 `execute_sql` 描述与 annotations |
| `mcp-server-database/src/main/java/com/mcpserver/service/DatabaseQueryService.java` | 修改：`execute_sql` 固定只读；查询路径始终启用数据库级只读兜底并在归还连接前复位 |
| `mcp-server-database/src/main/java/com/mcpserver/config/DataSourceRegistry.java` | 修改：启动时告警列出当前可写数据源 |
| `mcp-server-database/datasources.yaml` | 修改：仅补注释说明 `read-only` 与正式库警示，**不改任何源的现有取值** |
| `mcp-server-database/integrations/dsh-write-approval/` | 新增：DSH Host-only 审批插件包（`package.json` / `cordis.patch.yml` / `index.js` / `locale/*.json` / `icon.svg` / `docs/DETAIL.md`） |
| `mcp-server-database/docs/写工具与三端审批配置.md` | 新增：Cursor / DSH / Qoder 逐次审批配置、DSH 插件安装与验证、手工冒烟清单 |
| `mcp-server-database/README.md` | 修改：能力表、配置说明、审批入口、冒烟清单 |
| `mcp-server-database/src/test/**` | 修改/新增：`SqlGuardDdlTest`、`WriteSqlBuilderTest`、`WriteToolsWiringTest`、`datasources-write-test.yaml` |
| `docs/requirements/mcp-write-tools/plan.md`、`requirements.html` | 本次需求产出物（本文件与需求文档） |

**明确不覆盖**

- 不做任何前端或小程序页面，不产出 `prototype.html`。
- 不修改 `my-chat-server`；不涉及云上生产库、Adminer、SSH 隧道。
- 不自动修改 `datasources.yaml` 把任何源改为可写；`mysql_origin_multi_master`（正式库）保持只读。
- 不在服务端实现二次确认令牌或审批 UI（审批依赖客户端原生机制；DSH 通过随附插件触发 `ask`）。
- 不自动把 DSH 插件安装进用户 profile（只交付插件目录与安装/验证文档，由用户执行安装）。
- 不提供跨数据源事务、显式事务工具（begin/commit/rollback）、原生 SQL WHERE 片段或表达式条件；批量上限固定 100 项。
- 不落独立审计文件/表；服务日志不记录写操作的字段值。
- 不新增 Maven 依赖；不改造只读查询工具的行为与响应结构。
- 不新增自动化真实连库写测试；验收写操作走手工冒烟（使用一次性测试表）。

**涉及模块与现状依据（已核对代码）**

- `DatabaseTools` 现有 8 个 `@McpTool`，注解风格为 `@McpAnnotations(readOnlyHint/destructiveHint/idempotentHint/openWorldHint)`。
- `DatabaseQueryService.executeOn` 当前用 `ctx.readOnly()` 调用 `SqlGuard.validate`，因此 `read-only: false` 的源可通过 `execute_sql` 写；`beginReadOnlyIfNeeded` 仅在 `ctx.readOnly()` 时启用数据库级只读兜底。
- `DataSourceRegistry` 按源覆盖 `readOnly`（`DataSourceDef.readOnly` 为空则继承全局 `app.database.read-only`，默认 `true`）。
- `MysqlCatalogDialect.defaultSchema()` 取 `SELECT DATABASE()`；`PostgresCatalogDialect.defaultSchema()` 返回 `public`；MySQL 未选定库时的错误提示模式已有先例。
- 现有 `DataSourceWiringTest` 使用 `src/test/resources/datasources-test.yaml`（probe 关闭），可复用于只读/查询断言；新写工具装配断言使用独立测试清单，避免改动既有测试计数。
- DSH 当前 profile 中数据库 MCP 的 `serverName` 为 `crmdb`（`C:\Users\njcuser\Documents\deepseek-harness\default-workspace\mcp-crmdb\cordis.patch.yml`），工具名为 `mcp__crmdb__<tool>`；DSH 的 `tools/pre-execute` 决策支持 `{ kind: 'ask' }`，会话审批策略为 `ask` 时走审批通道、为 `never` 时自动拒绝。

## 3. 实施步骤

### 步骤 1：实现写 SQL 构建与 DDL 校验

- **做什么**
  1. 新建 `sql/WriteSqlBuilder.java`（纯静态、无 Spring 依赖，返回 `record SqlWithParams(String sql, List<Object> params)`）：
     - `quoteIdentifier(String raw, boolean mysql)`：标识符两侧加引号（PG `"` / MySQL `` ` ``），把内部引号字符翻倍转义；`raw` 为空白时抛 `IllegalArgumentException`。表名、schema、列名一律经此处理，禁止把调用方文本直接拼进 SQL。
     - `buildInsert(boolean mysql, String schema, String table, Map<String,Object> row)`：要求 `row` 非空；生成 `INSERT INTO <schema>.<table> (<cols>) VALUES (?, ...)`，参数按列顺序收集。
     - `buildUpdate(boolean mysql, String schema, String table, Map<String,Object> values, Map<String,Object> where)`：要求 `values` 非空、`where` 非空；生成 `UPDATE ... SET col=? ... WHERE ...`。
     - `buildDelete(boolean mysql, String schema, String table, Map<String,Object> where)`：要求 `where` 非空；生成 `DELETE FROM ... WHERE ...`。
     - 条件/赋值统一规则：值走 `?` 占位参数；`where` 中值为 `null` 的列生成 `col IS NULL` 且不产生参数；`where` 命中多行是允许的，不强制主键。
     - 值只接受标量（String / Number / Boolean / null）；遇到 Map / Collection / 数组值抛 `IllegalArgumentException`，提示“字段值只支持标量（字符串/数字/布尔/null）”。空列名、空白表名、空 `where`/`values`/`row` 均给出可读错误。
  2. 修改 `sql/SqlGuard.java`：
     - 抽出/复用注释清理、尾部分号去除、多语句拦截、现有 `DANGEROUS` 正则检查（`drop database` / `drop schema` / `alter system` / `copy ... to` / `pg_read_file` / `lo_import` / `load_file(` / `into outfile` / `into dumpfile`）。
     - 新增 `public static String validateDdl(String sql)`：在完成上述清理与拦截后，只接受表/索引/视图级 DDL：
       - `CREATE [OR REPLACE] [TEMP|TEMPORARY] [UNIQUE] TABLE|INDEX|VIEW ...`
       - `ALTER TABLE|INDEX|VIEW ...`
       - `DROP TABLE|INDEX|VIEW ...`
       - `TRUNCATE [TABLE] ...`
       - `RENAME TABLE ...`
       - `COMMENT ON TABLE|COLUMN|VIEW ...`
       - 允许单条结尾分号并由方法去掉；拒绝多语句。
     - 拒绝 DML/查询（`INSERT/UPDATE/DELETE/MERGE/REPLACE/SELECT/WITH/EXPLAIN/SHOW/DESC` 等），错误消息明确提示“DML 请使用 insert_row/update_row/delete_row 工具”；拒绝 `CREATE DATABASE/SCHEMA`、`ALTER DATABASE/SCHEMA/SYSTEM`、`DROP DATABASE/SCHEMA`、`GRANT/REVOKE` 等库级/系统级语句；继续拒绝 `DANGEROUS` 命中项。
     - 保留现有 `validate(String, boolean)` 方法签名与行为，避免破坏 `SqlGuardTest` / `SqlGuardReadOnlyTest` 既有断言。
  3. 新增 `src/test/java/com/mcpserver/sql/WriteSqlBuilderTest.java` 与 `SqlGuardDdlTest.java`（见步骤 5 覆盖点）。
- **改在哪**：`mcp-server-database/src/main/java/com/mcpserver/sql/WriteSqlBuilder.java`（新）、`SqlGuard.java`（改）
- **完成判据**：`WriteSqlBuilder` 生成的 SQL 用 `?` 传值、标识符被正确引用；`validateDdl` 对表级 DDL 放行、对 DML/查询/库级/系统级/多语句/危险语句抛出带明确原因的 `IllegalArgumentException`；既有 `SqlGuardTest`、`SqlGuardReadOnlyTest` 无需改断言仍通过。
- **验证**：`cd mcp-server-database; .\mvnw.cmd -q -Dtest=WriteSqlBuilderTest,SqlGuardDdlTest,SqlGuardTest,SqlGuardReadOnlyTest test`

### 步骤 2：实现写服务、固定 `execute_sql` 只读、启动告警

- **做什么**
  1. 新建 `service/DatabaseWriteService.java`（`@Service`，注入 `DataSourceRegistry`，带 SLF4J logger）：
     - 常量 `MAX_BATCH_ITEMS = 100`；方法：
       - `insertRows(String datasourceId, String schema, String table, List<Map<String,Object>> items)`
       - `updateRows(String datasourceId, String schema, String table, List<Map<String,Object>> items)`（每项含 `where` 与 `values`）
       - `deleteRows(String datasourceId, String schema, String table, List<Map<String,Object>> items)`（每项含 `where`）
       - `executeDdl(String datasourceId, String sql)`
     - **权限门**：所有写方法先取上下文并检查 `ctx.readOnly()`；为只读时抛 `IllegalArgumentException`，消息包含源 id 与开启方式，例如：`数据源 <id> 为只读，禁止写操作；如确认可写请在 datasources.yaml 为该源设置 read-only: false`。没有可写源时不得触达 JDBC 连接。
     - **参数校验**：`items` 非空、`1..100` 项、每项非 null；`table` 非空；update 的每项必须有非空 `where` 与非空 `values`；delete 的每项必须有非空 `where`；均给出包含项序号（从 1 开始）的可读错误。
     - **schema/database 解析**：`schema` 非空则 trim 后使用；为空则取 `ctx.catalogDialect().defaultSchema()`（PG=public，MySQL=当前连接的 database）。仍为空时抛错并列出可用 schema/database（复用/调用 `listSchemas()`，最多列前 20 个，与 `MysqlCatalogDialect.requireSchema` 的提示风格一致）。
     - **批量事务**：用 `DataSourceUtils.getConnection(ctx.dataSource())` 获取连接，`setAutoCommit(false)`；逐项用 `WriteSqlBuilder` 构建 SQL，`PreparedStatement` 设置参数并执行；累计 `affectedRows`。任一项异常立即 `rollback()`，抛出 `IllegalStateException`，消息包含“批量执行失败（第 N 项），已回滚全部: <最内层原因>”。全部成功则 `commit()`。`finally` 中：未提交则回滚、恢复 `autoCommit=true`、`DataSourceUtils.releaseConnection(...)`。通过 `registry.call(datasourceId, ...)` 包裹以在成功后刷新探活状态。
     - **返回值**：insert/update/delete 统一返回 `kind`（`insert` / `update` / `delete`）、`tool`、`schema`、`table`、`itemCount`、`affectedRows`、`connection`（`ConnectionInfoService.snapshot(ctx)`）；DDL 返回 `kind: "ddl"`、`tool: "execute_ddl"`、`ddlType`（首关键字大写）、`executed: true`、`message`、`connection`。
     - **DDL 执行**：同样先检查 `ctx.readOnly()`；用 `SqlGuard.validateDdl(sql)` 校验；通过 `ctx.jdbcTemplate().execute(validated)` 执行（JdbcTemplate 已配置该源 query timeout），通过 `registry.call` 包裹。
     - **服务端摘要日志**：使用 `log.info`：
       - CRUD：记录数据源 id、工具名、schema、表名、`itemCount`、`affectedRows`、SQL 模板摘要（只含 `?`，**不记录字段值**）；日志时间由日志框架自带。
       - DDL：记录数据源 id、工具名、`ddlType`、SQL 摘要（截断至 500 字符以内，清理后的 SQL）；不记录任何 DML 字段值。
  2. 修改 `service/DatabaseQueryService.java`：
     - `executeOn` 中固定调用 `SqlGuard.validate(sql, true)`，不再读取 `ctx.readOnly()`；移除/停用写分派分支，保证任何源上的 `execute_sql` 都只能执行查询类 SQL。
     - `executeQuery` 中**始终**启用数据库级只读兜底（去掉 `if (!ctx.readOnly()) return false` 的跳过逻辑）：PG 用只读事务、MySQL 用只读事务/会话只读（沿用并完善既有实现），并在 `finally` 中归还连接前恢复：
       - PG：成功/异常后 `rollback()`，再恢复 `readOnly=false`、`autoCommit=true`；
       - MySQL：确保只读设置不会泄漏给连接池中的后续写事务（执行后恢复 `SET SESSION TRANSACTION READ WRITE` 或等价复位，并恢复 `autoCommit`）。
     - 结果响应结构保持不变（`kind/query`、`rows`、脱敏/截断元数据、`connection`）。
  3. 修改 `service/DatabaseTools.java` 中 `execute_sql`：
     - `annotations` 改为 `readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false`。
     - description 明确：始终只读（仅允许 `SELECT/WITH/EXPLAIN/SHOW/DESC`）；即使源 `read-only=false` 也不允许写；写操作改用 `insert_row/update_row/delete_row`，DDL 改用 `execute_ddl`；仍禁止多语句、结果脱敏截断说明保留。
  4. 修改 `config/DataSourceRegistry.java`：构造完成后收集 `readOnly == false` 的源 id；非空时 `log.warn("当前可写数据源：{}；写工具与 execute_ddl 会修改这些库，请确认客户端已开启逐次审批", writableIds)`，为空时可 `log.info("所有数据源均为只读，写工具不可用")`。不做基于名称（如“正式库”）的硬编码拦截。
  5. 修改 `datasources.yaml`：仅加注释，说明 `read-only` 决定写工具是否可用、默认继承全局 `true`、正式库 `mysql_origin_multi_master` 必须保持只读；**不改变任何源已配置的值**。
- **改在哪**：`service/DatabaseWriteService.java`（新）、`service/DatabaseQueryService.java`、`service/DatabaseTools.java`、`config/DataSourceRegistry.java`、`datasources.yaml`（仅注释）
- **完成判据**：`read-only=true` 源调用写服务在触达 JDBC 前即报只读错误；`execute_sql` 在 `read-only=false` 源上执行写 SQL 被 `IllegalArgumentException` 拒绝，查询路径有数据库级只读兜底且连接归还前恢复状态；写/DDL 成功路径有摘要日志且不含字段值；编译通过。
- **验证**：`cd mcp-server-database; .\mvnw.cmd -q -DskipTests compile`；随后 `.\mvnw.cmd -q -Dtest=DataSourceWiringTest,SqlGuardTest,SqlGuardReadOnlyTest test`

### 步骤 3：新增 4 个 MCP 工具及参数说明

- **做什么**
  1. 在 `service/DatabaseTools.java` 构造器注入 `DatabaseWriteService`，新增 4 个 `@McpTool`（统一 `datasource` 可选参数、`schema` 可选参数语义与现有工具一致）：
     - `insert_row`（title：`插入行（可批量）`）
       - 参数：`datasource?`、`schema?`、`table`（必填，表名不含 schema 前缀）、`items`（必填，`List<Map<String,Object>>`，数组，1~100 项；每项是一个“列名 → 标量值”对象，例如 `[{"name":"a","age":18}]`）。
       - 调用 `writeService.insertRows(...)`。
       - description 写明：仅 `read-only=false` 源可用；items 批量、整批一个事务、任一项失败全部回滚；值支持字符串/数字/布尔/null；不要传 SQL 片段；每次执行前需客户端审批。
     - `update_row`（title：`更新行（可批量）`）
       - 参数：`datasource?`、`schema?`、`table`、`items`（每项 `{ "where": {列:值,...}, "values": {列:值,...} }`；`where` 与 `values` 均必填且非空；`where` 可命中多行，返回受影响总行数；`where` 值为 null 表示 `IS NULL`）。
       - 调用 `writeService.updateRows(...)`。
     - `delete_row`（title：`删除行（可批量）`）
       - 参数：`datasource?`、`schema?`、`table`、`items`（每项 `{ "where": {列:值,...} }`；`where` 必填且非空；可命中多行；`where` 值为 null 表示 `IS NULL`）。
       - 调用 `writeService.deleteRows(...)`。
     - `execute_ddl`（title：`执行表级 DDL`）
       - 参数：`datasource?`、`sql`（必填，单条 DDL，不要多语句；可带单个结尾分号，方法会去掉）。
       - description 写明：仅 `read-only=false` 源可用；只接受表/索引/视图级 DDL（CREATE/ALTER/DROP TABLE|INDEX|VIEW、TRUNCATE、RENAME TABLE、COMMENT ON）；拒绝 DML（改用 insert_row/update_row/delete_row）、查询、库级/系统级语句与危险语句；每次执行前需客户端审批。
       - 调用 `writeService.executeDdl(...)`。
  2. 4 个写工具 annotations 全部为：`@McpAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = false)`。
  3. 统一参数说明常量：更新 `DS_PARAM`（如需提及写工具同样适用）、`SCHEMA_PARAM`；新增 `ITEMS_INSERT_PARAM` / `ITEMS_UPDATE_PARAM` / `ITEMS_DELETE_PARAM` / `DDL_SQL_PARAM`，保持“做什么 + 前置/依赖 + 参数格式示例 + 失败怎么办”风格。
  4. 参数类型使用 `List<Map<String, Object>>`；实现后用 MCP 客户端 `tools/list`（或服务端自动化测试/手工检查）确认 4 个工具的 inputSchema 正确生成 `array`/`object` 结构；若 Spring AI 2.0 注解扫描对 `List<Map<String,Object>>` 生成 schema 有异常，则改为等价的可解析结构参数（保持语义不变）并记录调整，不得退化成无法表达列值映射的纯文本 SQL。
- **改在哪**：`service/DatabaseTools.java`
- **完成判据**：应用启动后 MCP `tools/list` 暴露 12 个工具（原 8 个 + 新 4 个）；4 个写工具 inputSchema 包含 `datasource/schema/table/items` 或 `datasource/sql` 且类型正确；`execute_sql` 的 annotations 已是只读。
- **验证**：`cd mcp-server-database; .\mvnw.cmd -q -Dtest=DataSourceWiringTest,WriteToolsWiringTest test`；启动服务后在任一客户端确认工具列表与 inputSchema。

### 步骤 4：交付 DSH 写工具审批插件包

- **做什么**
  1. 新建目录 `mcp-server-database/integrations/dsh-write-approval/`，按 DSH Host-only bundle 规范交付：
     - `package.json`：唯一包名（如 `@njc/dsh-mcp-db-write-approval`）、`private: true`、`type: "module"`、`exports: { ".": "./index.js", "./locale/*.json": "./locale/*.json", "./icon": "./icon.svg" }`、`files` 包含 `index.js`、`cordis.patch.yml`、`locale/*.json`、`docs`、`icon.svg`、`dsh.bundle.patch: "./cordis.patch.yml"`。
     - `cordis.patch.yml`：`- insert:` 一条 Host 插件行，id 如 `mcp-db-write-approval`，name 与 package.json 一致，config 示例：
       ```yaml
       serverNames: [crmdb]
       tools: [insert_row, update_row, delete_row, execute_ddl]
       ```
     - `index.js`：导出 `inject = ['tools']` 与 `apply(ctx, config = {})`；计算精确工具名集合 `mcp__<serverName>__<tool>`；在 `apply` 中用 `ctx.on('tools/pre-execute', async (exec, next) => { ... })`（通过 `ctx.effect`/`ctx.on` 绑定生命周期）拦截：
       - 命中集合：返回 `{ kind: 'ask', reason: '写数据库工具 <name> 需要用户确认', displayReason: { en: '...', zh: '...' } }`（displayReason 按 DSH 字段形状提供本地化提示；不读取/篡改工具参数）；
       - 未命中：`return next()` 委托后续策略。
       - 支持 config 覆盖 `serverNames` / `tools`；缺省值匹配当前 DSH profile 的 `crmdb` 与 4 个写工具。
     - `locale/en.json`、`locale/zh.json`：`meta.title`、`meta.description`、`meta.detail` 指向 `docs/DETAIL.md`。
     - `icon.svg`：原创/可再分发的简单图标（符合 DSH 图标大小与路径要求）。
     - `docs/DETAIL.md`：功能说明、配置字段、安装步骤、审批策略要求（会话必须为 `ask`；`never` 下 `ask` 会被 DSH 自动拒绝）、验证方式与限制。
  2. 插件不写用户 profile；安装文档写清：通过 DSH 插件管理（Plugins > Add plugin / `plugin_manager` 的 `install_bundle`，目标为本目录绝对路径）安装，重启/新会话后验证工具调用弹审批；若 DSH 中该 MCP 的 `serverName` 不是 `crmdb`，修改插件 config 的 `serverNames` 与之一致。
  3. 语法与清单检查：`node --check index.js`（若 Node 对 ESM 检查受 package type 影响，使用等效 ESM 语法检查）、JSON 解析校验、YAML 结构检查；不自动安装到 profile。
- **改在哪**：`mcp-server-database/integrations/dsh-write-approval/**`（全部新增）
- **完成判据**：插件目录具备 DSH 展示元数据、图标、详情文档与合法 manifest/patch；`index.js` 对 4 个写工具精确返回 `ask`、对读工具调用 `next()`；未安装到用户 profile 前不改变任何 DSH 运行状态。
- **验证**：`node --check mcp-server-database/integrations/dsh-write-approval/index.js`；按 `docs/写工具与三端审批配置.md` 由用户在新会话安装验证（安装后工具调用前出现审批卡片，拒绝后库无变化）。

### 步骤 5：测试实现与适配

- **做什么**
  1. `WriteSqlBuilderTest`（纯单测）：PG/MySQL 标识符引用（普通名、含引号字符转义）、insert SQL/参数、update SQL/参数、delete SQL/参数、where null → `IS NULL` 且不产生参数、空 row/values/where 抛错、Map/Collection 值抛错、表名空白抛错。
  2. `SqlGuardDdlTest`（纯单测）：放行 `CREATE TABLE` / `CREATE UNIQUE INDEX` / `CREATE VIEW` / `ALTER TABLE` / `DROP TABLE` / `TRUNCATE TABLE` / `RENAME TABLE` / `COMMENT ON TABLE`（含带结尾分号与前后空白）；拒绝 `SELECT` / `INSERT` / `UPDATE` / `DELETE` / `WITH`；拒绝 `CREATE DATABASE` / `CREATE SCHEMA` / `DROP DATABASE` / `DROP SCHEMA` / `ALTER SYSTEM` / `GRANT` / `REVOKE`；拒绝多语句（`DROP TABLE a; DROP TABLE b` 或 `SELECT 1; DROP TABLE a`）；拒绝注释绕过与危险文件语句；错误消息对 DML 提示改用写工具。
  3. 新建 `src/test/resources/datasources-write-test.yaml`：`default-id: ro_local`，两个源 `ro_local`（read-only 默认 true）与 `rw_local`（`read-only: false`），密码空、probe 关闭；避免污染现有 `datasources-test.yaml` 与 `DataSourceWiringTest`。
  4. 新增 `WriteToolsWiringTest`（`@SpringBootTest(properties = {"spring.config.import=optional:file:src/test/resources/datasources-write-test.yaml", "app.database.probe-on-startup=false"})`）：
     - `list_datasources` 能区分 `ro_local`（readOnly=true）与 `rw_local`（readOnly=false）；
     - `executeSql("rw_local", "INSERT ...", null)` 抛错且消息为固定只读原因（不连真实库）；
     - `insertRow/updateRow/deleteRow/executeDdl` 作用在 `ro_local` 时抛错，消息含 `ro_local` 与“只读/read-only”，不连真实库；
     - `insertRow` 空 `items` / 超过 100 项、`updateRow` 缺 `where` 或 `values`、`deleteRow` 缺 `where` 在 `rw_local` 上均在连接前抛参数校验错误；
     - `connectionInfo` 仍正确回显 `readOnly` 字段。
  5. 确认既有测试：`SqlGuardTest`、`SqlGuardReadOnlyTest`、`ResultSanitizerTest`、`ConnectionInfoServiceTest`、`DataSourceIdResolverTest`、`DataSourceRegistryTest`、`DataSourceWiringTest` 全部保持通过；`MysqlLiveSmokeTest` 在 `MYSQL_SMOKE` 未设置时跳过；不新增真实库写测试。
- **改在哪**：`src/test/java/com/mcpserver/sql/WriteSqlBuilderTest.java`（新）、`sql/SqlGuardDdlTest.java`（新）、`src/test/java/com/mcpserver/WriteToolsWiringTest.java`（新）、`src/test/resources/datasources-write-test.yaml`（新）
- **完成判据**：`.\mvnw.cmd test` 全绿，新测试无需真实数据库；只读源拒绝与固定只读断言在不开数据库时也能通过。
- **验证**：`cd mcp-server-database; .\mvnw.cmd test`

### 步骤 6：文档、三端审批配置与手工冒烟

- **做什么**
  1. 新建 `mcp-server-database/docs/写工具与三端审批配置.md`：
     - 写工具清单、参数示例（insert/update/delete/execute_ddl）、只读源与 `read-only: false` 配置示例、正式库禁止开启警示；
     - **Cursor**：在 Settings → Agents → Approvals & Execution 中把 4 个写工具设为每次询问 / 使用不包含写工具的 allowlist 模式；说明 `~/.cursor/permissions.json` 的 `mcpAllowlist` 若设置会覆盖 UI allowlist，务必不要加入 4 个写工具；不要用 Auto-review/Run Everything；给出验证步骤（调用写工具应弹审批，拒绝后库无变化）；注明 Cursor 版本 UI 可能变化，以当前版本实际界面为准。
     - **Qoder**：在用户/项目 settings 的 `permissions.ask` 中加入 `mcp__<serverName>__insert_row`、`update_row`、`delete_row`、`execute_ddl`（`<serverName>` 替换为 Qoder 中配置的 MCP server 名），示例 JSON；说明 `ask` 规则优先于 allow/模式自动允许；给出验证步骤。
     - **DSH**：安装 `integrations/dsh-write-approval` 的步骤（本地目录、Plugins > Add plugin 或 `plugin_manager install_bundle`、重启/新会话）；确认插件 config 中 `serverNames` 与 DSH 配置的 `serverName`（当前 profile 为 `crmdb`）一致；确认会话审批策略为 `ask`（`/permission` 或权限预设；当前 `never` 策略下写工具会被自动拒绝而非询问）；验证调用 `mcp__crmdb__insert_row` 等应出现审批卡片。
     - **其他客户端警告**：任何连接 `http://localhost:8102/mcp` 的客户端（包括本机启用的 `my-chat-server`）都能看到写工具；如源可写，应确认该客户端没有模型自动执行写工具的能力，或保持源只读。
     - **手工冒烟清单**（使用一个明确标记为可写的开发/测试源和一次性测试表）：
       1. 只读源调用 4 个写工具均被拒，错误含源 id 与开启提示；`execute_sql` 在可写源执行 `INSERT/UPDATE/DELETE/CREATE TABLE` 均被拒。
       2. 可写源 `execute_ddl` 执行 `CREATE TABLE mcp_write_smoke(...)` 成功；库中可见测试表。
       3. `insert_row` 一次插入 2 行，响应 `affectedRows=2`；`update_row` 用 `where` 命中 2 行返回 2；`delete_row` 按条件删除返回正确行数。
       4. 批量事务：构造第 2 项违反约束（如主键重复/非空约束），确认第 1 项也被回滚、表中无新增；修正后重试成功。
       5. 只读源/缺 where/空 items/超过 100 项/`execute_ddl` 传 `INSERT` 或 `DROP DATABASE` 等均返回清晰错误，库零改动。
       6. 在 Cursor、DSH（安装插件且策略 ask）、Qoder 分别触发一次写工具：执行前出现用户审批；拒绝时工具未执行、库无变化；批准时执行成功。
       7. 检查服务端日志：每次写/DDL 有一条摘要日志，含数据源 id、工具名、schema/表、影响行数或 ddlType、SQL 摘要，且不含字段值；启动日志列出当前可写源；测试结束删除临时表（`DROP TABLE` 通过 `execute_ddl` 或在库中手工清理）。
  2. 更新 `mcp-server-database/README.md`：
     - 能力表加入 4 个新工具与 `execute_sql` 固定只读说明；
     - 配置说明补充 `read-only: false` 才开放写与正式库警示；
     - 增加“写工具审批”小节链接到 `docs/写工具与三端审批配置.md`；
     - 手工冒烟清单补写工具检查；移除/修正与新行为矛盾的旧描述（例如 `execute_sql` 说 readOnly=false 可写）。
  3. 确认 `datasources.yaml` 仅注释变化，源列表与 `read-only` 取值未变。
- **改在哪**：`mcp-server-database/docs/写工具与三端审批配置.md`（新）、`mcp-server-database/README.md`、`mcp-server-database/datasources.yaml`（注释）
- **完成判据**：三端审批配置步骤完整且与当前 DSH/MCP 工具名一致；README 不再有“`execute_sql` 可在可写源写”的过期描述；手工冒烟 7 条全部符合预期并留下执行记录；正式库保持只读。
- **验证**：按文档在三个客户端各验证一次；检查 `git diff -- mcp-server-database/datasources.yaml` 仅有注释变更。

## 4. 明确不做什么

- 不做前端/小程序页面，不生成 `prototype.html`（无页面开发场景）。
- 不修改 `my-chat-server`、不触碰云上生产库、Adminer、SSH 隧道流程。
- 不把任何现有数据源自动改为可写，不修改 `mysql_origin_multi_master` 的只读状态。
- 不在服务端实现二次确认令牌或审批 UI；审批由 Cursor/Qoder 原生规则与 DSH 随附插件触发。
- 不自动安装 DSH 插件到用户 profile，不修改用户的 DSH `cordis.patch.yml`。
- 不做跨数据源事务、显式事务工具、批量超过 100 项、原生 SQL WHERE 片段、表达式条件、多表关联写。
- 不落独立审计文件/表，不在日志记录 DML 字段值。
- 不新增 Maven 依赖；不新增自动化真实库写测试。
- 不改变既有只读查询工具的响应结构（除 `execute_sql` 固定只读这一有意变更）。

## 5. 验收标准

| 编号 | 验收标准 | 对应步骤 | 验证方式 |
|---|---|---|---|
| AC-1 | 在 Cursor、DSH（安装审批插件且审批策略为 `ask`）、Qoder 中调用 4 个写工具时，执行前均出现用户审批；批准后执行成功，拒绝后工具未执行且数据库零改动 | 步骤 3、4、6 | 三端手工验证 + `docs/写工具与三端审批配置.md` 步骤；DSH 插件逻辑检查 |
| AC-2 | 对 `read-only=true` 的源调用 `insert_row`/`update_row`/`delete_row`/`execute_ddl` 均被拒，错误含源 id 与开启方式，且不触达 JDBC；`execute_sql` 对任意源（含 `read-only=false`）执行写/DDL SQL 均被拒 | 步骤 2、5 | `WriteToolsWiringTest` + `SqlGuardTest` |
| AC-3 | `insert_row`/`update_row`/`delete_row` 使用结构参数 `table` + `items`；`where`/`values`/`items` 空、超过 100 项、非标量值、空表名等被拒并给出可读错误；update/delete 的 `where` 可命中多行并返回正确 `affectedRows`；`where` 值为 null 生成 `IS NULL` | 步骤 1、2、3、5 | `WriteSqlBuilderTest` + 手工冒烟 |
| AC-4 | 批量写操作在同一事务内执行：任一项失败全部回滚并返回“第 N 项 + 已回滚全部”错误；全部成功才提交并返回累计 `affectedRows` | 步骤 2、6 | 手工冒烟（约束冲突触发回滚）；代码审查事务路径 |
| AC-5 | `execute_ddl` 只对可写源生效；接受表/索引/视图级 DDL（含 `DROP TABLE`、`TRUNCATE`、`CREATE/ALTER TABLE`、`CREATE INDEX/VIEW`、`RENAME TABLE`、`COMMENT ON`），拒绝 DML/查询/多语句/库级系统级语句/危险文件语句，DML 错误提示改用 CRUD 工具 | 步骤 1、2、3、5 | `SqlGuardDdlTest` + 手工冒烟 |
| AC-6 | `execute_sql` 固定只读：`tools/list` 中 annotations 为只读；查询路径始终启用数据库级只读兜底，可写源上的 `WITH ... DELETE` / `EXPLAIN ANALYZE DELETE` 不能写库；连接归还前恢复只读/事务状态 | 步骤 2、3、5 | `SqlGuardReadOnlyTest`、`WriteToolsWiringTest`（写 SQL 被拒）+ 可写源手工验证 |
| AC-7 | 每次写/DDL 在服务日志打印一条摘要：时间（日志框架）、数据源 id、工具名、schema/表名、影响行数或 ddlType、SQL 摘要；不包含字段值；启动日志列出当前可写源（无则说明全只读） | 步骤 2、6 | 手工冒烟检查日志 + 代码审查 |
| AC-8 | 交付的 DSH 插件包结构/显示元数据/图标/详情文档齐全，`tools/pre-execute` 仅对 4 个写工具返回 `ask`、对其他工具放行；安装文档完整且未自动修改用户 profile | 步骤 4、6 | `node --check` + 文件清单检查 + 按文档由用户安装验证 |
| AC-9 | 三端审批文档与 README 完整、可操作，包含 Cursor/Qoder 配置、DSH 插件安装与 `ask` 策略要求、其他客户端风险提示及手工冒烟清单 | 步骤 6 | 文档走查 + 按文档执行冒烟 |
| AC-10 | 既有 8 个工具中只读查询工具行为与响应结构不变；`datasources.yaml` 现有取值未改（仅注释）；`.\mvnw.cmd test` 全绿且不连真实库；不新增 Maven 依赖 | 步骤 2、3、5、6 | `.\mvnw.cmd test` + `git diff` 检查 |

## 6. 已知风险与依赖

| 风险 / 依赖 | 影响 | 缓解 / 当前状态 |
|---|---|---|
| 客户端原生审批可被用户改配置绕过（Cursor Allowlist/Run Everything、Qoder 权限模式、DSH 策略 `never` 或卸载插件） | “每次执行前审查”无法由服务端强制保证 | 文档明确要求与检查步骤；DSH 插件对写工具返回 `ask`；服务端默认全只读，只有显式 `read-only: false` 才可写 |
| DSH 原生 MCP 客户端不按工具名自动 `ask`，其 Auto review 是模型分类器可能自动放行低风险调用 | 不装插件时 DSH 无法满足逐次人工审查 | 随交付 `integrations/dsh-write-approval` 插件并写明安装与策略要求；未安装前文档标注限制 |
| 任何连接 8102 的客户端（如本机 `my-chat-server`）都能看到写工具；若源可写且该客户端无审批，可能未经用户审查执行写操作 | 跨客户端越权/误操作 | 默认全只读；文档风险提示；建议只对开发/测试源开启 `read-only: false`，正式库保持只读 |
| `execute_sql` 在可写源上启用只读事务/会话只读后，若连接状态复位不彻底，池化连接可能污染后续写工具（尤其 MySQL 会话变量） | 后续写操作失败或行为异常 | 步骤 2 明确归还连接前恢复 `readOnly/autoCommit`；手工冒烟验证同一可写源上先 `execute_sql` 查询再执行写工具成功 |
| 结构化参数只支持列=值/IS NULL，不支持表达式/原生 WHERE；AI 可能因复杂条件反复尝试 | 复杂更新/删除需拆多次或先 `execute_sql` 查询确认 | 工具 description 说明字段值仅标量；允许 `where` 命中多行并返回影响行数；复杂条件可通过 `execute_sql` 预览后用多条工具或请人工 |
| 批量事务在 MySQL/PG 的事务中执行 DML，DDL 走 JdbcTemplate 自动提交；DDL 不支持事务回滚 | 批次中含 DDL 不在本次支持范围 | `execute_ddl` 仅单条 DDL，不与 CRUD 批量混用；文档写明 DDL 执行后不可按批量事务回滚 |
| 真实库自动写测试存在污染风险，本次不新增 | 写路径依赖手工冒烟验证 | 冒烟只使用一次性测试表并在结束时清理；单测覆盖 SQL 构建、校验与只读拒绝 |
| Spring AI 2.0 `@McpToolParam` 生成 `List<Map<String,Object>>` 的 JSON schema 可能需调整参数声明 | 写工具 schema 不清晰或扫描异常 | 步骤 3 增加 `tools/list` 检查；若失败改为等价结构化参数方案，保持列值映射语义，不退回纯文本 SQL |
| 现有 `README.md` 引用的部分历史文档在仓库中不存在（如 `docs/Cursor本地MCP接入提醒.md`） | 文档跳转失效 | 本次新增的审批文档放在模块内 `mcp-server-database/docs/` 并使用相对链接；不把补齐缺失历史文档纳入本次范围 |
| 依赖：Java 25 / Maven wrapper（项目现有）、本机可写开发库（手工冒烟）、DSH 桌面端（插件安装验证）、Cursor/Qoder 客户端（审批配置验证） | 验证环境不齐时部分验收无法完成 | 无真实库时自动化测试仍可全绿；三端验证按文档手工执行并记录结果 |
