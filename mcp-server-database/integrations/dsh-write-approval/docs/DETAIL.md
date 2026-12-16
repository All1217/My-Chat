# 数据库写工具审批（DSH 插件）

## 作用

`mcp-server-database` 的 `insert_row`、`update_row`、`delete_row`、`execute_ddl` 是写工具。DSH 原生 MCP 客户端不会自动按工具名向用户弹审批，本插件监听 `tools/pre-execute`，对 4 个写工具精确返回 `{ kind: 'ask' }`，让每次写执行前都经过 DSH 的审批通道。

- 只匹配写工具，读工具与 `execute_sql` 继续走 `next()`，不受影响。
- 不修改、不读取工具参数；参数本身由 DSH 在工具调用卡片中展示。
- 会话审批策略为 `ask` 时弹审批；策略为 `never` 时 DSH 会自动拒绝 `ask`（写操作失败关闭，不会静默执行）。
- 关闭或卸载本插件后拦截消失；此时请另行使用客户端设置或保持数据源只读。

## 配置

`cordis.patch.yml` 中可配置：

| 字段 | 默认值 | 说明 |
|---|---|---|
| `serverNames` | `[crmdb]` | DSH MCP 配置里的 `serverName` 列表；当前 profile 中数据库 MCP 的 `serverName` 为 `crmdb` |
| `tools` | `[insert_row, update_row, delete_row, execute_ddl]` | 需要逐次审批的工具原始名 |

工具名匹配规则为 `mcp__<serverName>__<tool>`。若数据库 MCP 的 `serverName` 改了（例如改成 `mcp-db`），把 `serverNames` 同步改掉并重新加载插件/新会话。

## 安装

1. 确认 `mcp-server-database` 服务已启动（默认 `http://localhost:8102/mcp`），且 DSH 的 MCP 配置中 `serverName` 与插件 `serverNames` 一致。
2. 在 DSH 的 **插件** 页面选择添加本地插件 / 通过 `plugin_manager` 的 `install_bundle` 指定本目录绝对路径：
   `mcp-server-database/integrations/dsh-write-approval`。
3. 新开一个会话（或重启 DSH）让插件生效。
4. 确认当前会话的审批策略为 `ask`（`/permission` 查看或切换权限预设）。策略为 `never` 时写工具会直接失败，不会询问用户。

## 验证

1. 在新会话里让 AI 调 `mcp__crmdb__insert_row`（或直接说“向测试表插入一行”），执行前应出现审批卡片。
2. 点拒绝：工具返回拒绝结果，数据库无变化。
3. 点允许：工具执行并返回 `affectedRows` 等摘要。
4. 调读工具（如 `mcp__crmdb__list_tables`）不应被本插件拦截。

## 限制

- DSH 插件只作用于 DSH 客户端；Cursor、Qoder 使用各自的原生审批规则，见 `mcp-server-database/docs/写工具与三端审批配置.md`。
- 本插件不负责服务端只读保护；只读源仍然由 MCP 服务拒绝写操作。
- 不修改 DSH profile 的审批策略；会话策略由用户通过 DSH 自身设置控制。
