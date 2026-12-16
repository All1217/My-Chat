# mcp-server-database

本地/内网开发库元数据与 SQL MCP（Spring AI Streamable HTTP）。**一次启动可挂多个数据源**（PostgreSQL 与 MySQL 可混挂），每个工具用 `datasource` 参数选源，切换库不需要重启进程。

**范围：开发与内网库。** 云上生产库请用 Adminer + SSH 隧道（见 [`docs/部署与运维指引.md`](../docs/guide/部署与运维指引.md)）。

默认端点：`http://localhost:8102/mcp`（Cursor / OpenCode / DeepSeek Harness / Qoder 等凡支持 URL 型 MCP 的客户端均可接入）。

**默认只读。** 只有 `datasources.yaml` 中显式设置 `read-only: false` 的数据源才允许写；正式库（如 `mysql_origin_multi_master`）必须保持只读。写工具的逐次用户审批配置见 [`docs/写工具与三端审批配置.md`](docs/写工具与三端审批配置.md)。

## 能力

| 工具 | 说明 |
|------|------|
| `list_datasources` | **开局先调它**：列出全部数据源（id / 名称 / 方言 / 主机 / 库 / 只读 / 探活状态）与默认源 |
| `connection_info` | 指定数据源的连接摘要与只读/截断策略（核对是否连对库） |
| `list_schemas` | 列出非系统 schema；MySQL 下为非系统 database |
| `list_tables` | 列出指定 schema/database 的表（含 `table_comment`） |
| `describe_table` | 列（含注释）、主键、索引、外键、表注释 |
| `describe_tables` | 批量描述（逗号分隔表名，单次最多 20） |
| `flyway_status` | `flyway_schema_history` 最近 20 条 + `latestVersion`；无表则 `available=false` |
| `execute_sql` | 执行**单条只读** SQL：仅允许 SELECT/WITH/EXPLAIN/SHOW/DESC；即使源 `read-only=false` 也拒绝写；敏感列脱敏、超长截断 |
| `insert_row` | 写入工具：批量插入（仅 `read-only=false` 源，`items` 1~100 项，整批事务） |
| `update_row` | 写入工具：批量更新（`items` 每项 `{where, values}`，`where` 必填且可命中多行） |
| `delete_row` | 写入工具：批量删除（`items` 每项 `{where}`，`where` 必填且可命中多行） |
| `execute_ddl` | 写入工具：单条表/索引/视图级 DDL（`CREATE/ALTER/DROP TABLE|INDEX|VIEW`、`TRUNCATE`、`RENAME TABLE`、`COMMENT ON`）；拒绝 DML/查询/库级系统级语句 |

除 `list_datasources` 外，所有工具的第一个参数都是可选的 `datasource`：

- 省略 → 用 `default-id` 指向的源；
- 支持 `pg` / `PG_LOCAL` / `" pg_local "` / `postgres` 等变体（大小写、空格、唯一前缀、方言名）；
- 传了不存在的 id → 报错文本会列出全部可用 id 与默认 id，下一轮可直接改对。

所有工具响应附带 `connection` 块：`label`（= id）/ `datasourceId` / `name` / `dialect` / `jdbcHost` / `jdbcPort` / `jdbcDatabase` / `schemaHint` / `readOnly` 等。

### 写工具与审批

- 4 个写工具仅对 `read-only: false` 的源生效；只读源会在连接数据库前被拒绝，错误包含源 id 与开启提示。
- `insert_row` / `update_row` / `delete_row` 的 `items` 一次最多 100 项，整批在同一事务执行，任一项失败全部回滚；字段值走 `?` 参数，表名/列名按方言引用。
- `execute_sql` 固定只读，并始终启用数据库级只读兜底，防止 `WITH ... DELETE` 等写法绕过。
- 写工具 annotations 为 `readOnlyHint=false, destructiveHint=true, idempotentHint=false`；服务端每次写/DDL 打印摘要日志（不含字段值），启动日志列出当前可写数据源。
- **每次执行前的用户审查由客户端审批执行**：Cursor / Qoder 按工具配置审批规则；DSH 需要安装随附插件 `integrations/dsh-write-approval/`（详见 [`docs/写工具与三端审批配置.md`](docs/写工具与三端审批配置.md)）。任何接入 8102 的未审批客户端都可能调用可写源上的写工具，请只对开发/测试源开启写权限。

## 配置

数据源清单一律写在模块根的 [`datasources.yaml`](datasources.yaml)（可提交仓库），密码只从 `.env` 注入：

| 字段 | 必填 | 说明 |
|------|------|------|
| `id` | 是 | 工具 `datasource` 参数取值；大小写不敏感且唯一 |
| `name` | 否 | 展示名，缺省回退为 `id` |
| `dialect` | 否 | `postgresql` \| `mysql`；缺省按 `jdbc-url` 前缀推断 |
| `jdbc-url` / `username` / `password` | 是 | `password` 建议写 `${ENV:}` 引用环境变量 |
| `read-only` / `max-rows` / `max-cell-length` / `query-timeout-seconds` | 否 | 按源覆盖全局，不写即继承 `application.yaml`；**只有 `read-only: false` 才允许写工具/DDL** |
| `enabled` | 否 | `false` 时不注册该源 |

`application.yaml` 里只放全局策略（`app.database.*`）与 MCP server 参数，并通过
`spring.config.import: optional:file:./datasources.yaml` 载入清单，所以**必须在模块根目录启动**（脚本已处理）。

`app.database.default-id` 决定「工具不传 `datasource` 时用哪个源」：支持大小写 / 唯一前缀 / 方言名（`pg` 能命中 `pg_local_1`）；
实在解析不出时只打印 WARN 并回退第一个源，不会让服务起不来。`id` 重复、`jdbc-url` 缺失、`dialect` 非法仍会在启动时直接报错。

## 一键启动（Windows）

1. 复制 `.env.example` → `.env`，填 `PGSQL_PASS` / `MYSQL_PASS` 等变量（**勿提交 `.env`**）。
2. 双击 [`scripts/start.bat`](scripts/start.bat)，或在模块根执行：

   ```powershell
   cd mcp-server-database
   .\scripts\start.bat
   ```

3. 换库 / 换源：直接在工具调用里传 `datasource`，**不用重启**；只有新增/删除数据源才改 `datasources.yaml` 后重启。

命令行等价：`.\mvnw.cmd spring-boot:run`（需先自行设置 `.env` 里的环境变量）。

## 接入 Cursor

见 [`docs/写工具与三端审批配置.md`](docs/写工具与三端审批配置.md) 的 Cursor 审批章节。核心配置：

```json
{
  "mcpServers": {
    "mcp-database-server": {
      "url": "http://localhost:8102/mcp"
    }
  }
}
```

先启动本服务，再在 Cursor → Customize → MCP 确认工具可见。自检：先调 `list_datasources`，确认目标源 `state=up`。

## 接入其他 AI 工具（OpenCode / DeepSeek Harness / Qoder 等）

凡支持 **Streamable HTTP / URL MCP** 的客户端，填同一地址即可：

| 客户端 | 配置要点 |
|--------|----------|
| Cursor | `.cursor/mcp.json` → `"url": "http://localhost:8102/mcp"`；按文档配置写工具逐次审批 |
| OpenCode | MCP servers 增加 type/url（或等价字段）指向上述地址；需自行配置写工具审批或保持全只读 |
| Qoder | MCP 配置填同一 URL；在 `permissions.ask` 配置 4 个写工具规则 |
| DeepSeek Harness | 工具/MCP 配置里填 Streamable HTTP endpoint 同上；并安装 `integrations/dsh-write-approval/` 审批插件 |

数据源增减只重启本服务进程；客户端 URL **不用改**。

## 接入 my-chat-server

主应用通过 `spring.ai.mcp.client.streamable-http.connections.mcp-database-server` 连接，并由 `app.mcp.database.enabled` 控制是否挂载。云上默认只常驻 crawler（`APP_MCP_DATABASE_ENABLED=false`），本服务仍供本机开发。

工具名与无参调用行为保持不变，主应用无需改动；需要指定源时在工具参数里带 `datasource` 即可。注意：新增的 4 个写工具同样会暴露给任何连接本服务的 MCP 客户端；如本机启用了 `my-chat-server` 连接且数据源可写，请确认其不会自动调用写工具，或保持源只读。

## 手工冒烟清单

1. 双击 `scripts/start.bat`。
2. `list_datasources` → 两个源都在，目标源 `state=up`，`defaultDatasource` 符合预期，读源的 `readOnly=true`。
3. `list_tables(datasource="pg_local_1")` → 能看到 My-Chat 的表。
4. `execute_sql(datasource="mysql_local_1", sql="SELECT 1")` → `connection.datasourceId=mysql_local_1`。
5. `execute_sql(sql="SELECT 1")`（不带 datasource）→ 走默认源。
6. `execute_sql(datasource="oracle", ...)` → 报错文本含可用 id 列表。
7. 只读源执行 `execute_sql` 写语句被拒；`execute_sql` 在 `read-only=false` 的可写源上执行写语句同样被拒。
8. 启动日志打印当前可写数据源列表（全只读时打印“所有数据源均为只读，写工具不可用”）；`flyway_status` 有表则有 `latestVersion`，无表则 `available=false`。
9. 三端写工具审批与 CRUD/DDL/事务冒烟按 [`docs/写工具与三端审批配置.md`](docs/写工具与三端审批配置.md) 第 6 节执行（使用一次性测试表并在结束后清理）。

排错顺序：`8102` 是否已启动 → `list_datasources` 中该源 `state` 与 `lastError` → `.env` 里对应密码变量是否为空 → `datasources.yaml` 的 `jdbc-url` / `id` / `read-only` 是否正确 → 写工具被拒时确认源是否为 `read-only: false` 且客户端审批已配置。

## 测试

```powershell
.\mvnw.cmd test                                  # 单测 + 装配测试，不连真实库
.\mvnw.cmd test "-Dtest=WriteSqlBuilderTest,SqlGuardDdlTest,WriteToolsWiringTest"   # 写工具相关测试
$env:MYSQL_SMOKE="true"; .\mvnw.cmd test         # 额外跑 MySQL 活库冒烟（需 .env 中 MYSQL_PASS_1）
```

> 不新增自动化真实连库写测试；写路径验收按上面的手工冒烟清单执行。
