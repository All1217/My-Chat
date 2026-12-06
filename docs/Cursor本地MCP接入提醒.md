# Cursor 本地 MCP 接入提醒

`.cursor/` 目录被 `.gitignore` 忽略，**不会**随仓库同步。换机或新克隆后，若要用本地 `mcp-server-database`，需在本机自行创建配置。

## 适用范围（重要）

| 场景 | 用什么 |
|------|--------|
| 本地/内网核表结构、核对开发库数据、Flyway 版本 | **本 MCP**（`localhost:8102`，可同时挂 PostgreSQL 与 MySQL） |
| 云上部署库排障、改云上 `.env` 相关数据 | **Adminer + SSH 隧道**（见 [部署与运维指引](./部署与运维指引.md)） |

Agent 提示词里「优先调用 MCP」= **优先查本地/内网开发库**，不是云库。响应里的 `connection.label` / `dialect` / `jdbcHost` 可核对是否连对。

## 步骤

1. 启动数据库 MCP（推荐一键脚本，无需 IDEA）：

```powershell
cd mcp-server-database
# 复制 .env.example → .env 并填密码后：
.\scripts\start.bat
```

数据源清单在 `mcp-server-database/datasources.yaml`（可提交仓库，密码走 `.env`）。服务只需启动一次，PG 与 MySQL 同时可用；调用工具时用 `datasource` 参数选源（如 `pg_local` / `mysql_local`），**不需要 stop 再换脚本**。只有新增/删除数据源才改 yaml 后重启。

默认地址：`http://localhost:8102/mcp`。

可选：启动网页抓取 MCP（Python，端口 8103）。双击 `mcp-server-crawler\scripts\start.bat`，或：

```powershell
cd mcp-server-crawler
.\scripts\start.bat
```

默认地址：`http://localhost:8103/mcp`。

2. 在项目根创建 `.cursor/mcp.json`（仅本机）：

```json
{
  "mcpServers": {
    "mcp-database-server": {
      "url": "http://localhost:8102/mcp"
    },
    "mcp-crawler-server": {
      "url": "http://localhost:8103/mcp"
    }
  }
}
```

同一 URL 也可给 OpenCode、DeepSeek Harness 等支持 Streamable HTTP MCP 的客户端使用（字段名按各产品文档填写）。

3. 重载 Cursor MCP（Customize → MCP，或重开窗口），确认工具可见。数据库 MCP 建议先调 `list_datasources` 做自检：确认目标源在列、`state=up`。

服务说明见 [`mcp-server-database/README.md`](../mcp-server-database/README.md)、[`mcp-server-crawler/README.md`](../mcp-server-crawler/README.md)。
