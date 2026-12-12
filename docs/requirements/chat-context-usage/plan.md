# 主聊天上下文用量披露与手动压缩 · 实施计划

- **状态**：已实施（2026-12-12），待前端浏览器联调
- **分类**：新增功能（主聊天此前没有用量披露与手动压缩行为）
- **目标分支**：main（基于 `61e5e3c` 重构后的主链路）
- **产出**：本计划 + `requirements.html` + `prototype.html`

## 1. 问题陈述

主聊天用户看不到当前上下文占用了多少 token、由哪些来源构成，也没有“压缩旧上下文”的主动手段；长会话只能等模型变慢/报错才知道上下文过大。

## 2. 范围声明

**覆盖**
- 仅 `MAIN_CHAT`：输入框上方用量状态条 + 展开面板 + 手动压缩按钮 + 撤销；
- 用量口径：总 token、占窗口百分比、四类拆分（系统提示 / 工具定义 / 对话与记忆 / 工具结果）；
- 压缩口径：对较早对话与工具结果生成摘要、替换旧事件，返回节省 token，支持一次撤销。

**明确不覆盖**
- 不做自动阈值压缩、费用估算、缓存命中明细；
- 不做压缩历史管理（只保留最近一次可撤销快照）；
- 不改 tokenizer 校准（C7 的中文高估问题单独立项）；
- 不覆盖 paper/角色扮演等其他场景。

## 3. 现状与可复用资产

| 资产 | 位置 | 复用方式 |
|---|---|---|
| token 估算与预算 | `my-chat-server/.../agent/context/TokenEstimator.java`、`JtokkitTokenEstimator.java`、`TokenBudget.java`、`ContextItem.java` | 直接用于分组估算 |
| 主聊天装配与 token 记账 | `service/agent/context/MainChatContextAssembler.java`（`Assembly` 已含 `contextTokens/contextTokenBudget`，`ContextBudgetReport` 有逐块字符） | 扩展为逐块 token 分组 |
| 工作集/证据统计 | `agent/memory/WorkingMemoryAssembler.java`、`WorkingSet` | 工具结果类上下文估算 |
| 模型实际 usage | `agent/runtime/StructuredDecisionEngine.java` 已写 span `promptUsage/completionUsage/promptChars` | 作为“总计”权威值 |
| 指标 | `agent/trace/AgentRuntimeMetricsListener.java`（`agent.context.tokens/ratio`） | 可选同步 Micrometer |
| NDJSON 流 | `common/ChatStreamEvent.java`、`service/agent/ChatOrchestrateStreamService.java` | 新增 `usage` 事件类型 |
| 回合上下文 | `service/agent/pipeline/ChatTurnContext.java`、`MainChatRuntimeService.java` | 携带 usage 快照 |
| 会话存储与历史 | `spring-ai-starter-model-session-jdbc`（`SessionService`，已验证含 `compact/CompactionResult`、`ChatModelSummarizer`、`WindowCompactionStrategy`、`CompactionBoundary`）、`controller/ChatHistoryController.java`、`service/chat/ChatSessionsService.java` | 压缩能力主体复用框架 |
| 前端输入区 | `my-chat-vue3/src/components/ChatBox.vue` | 状态条插入位置 |
| 前端流解析 | `my-chat-vue3/src/composables/useChatStream.ts` | 新增 `usage` 分支 |
| 前端协议类型 | `my-chat-vue3/src/types/AiModule/streamEvents.ts` | 新增 `usage` 类型 |
| 既有弹层/时间线样式 | `AgentActivityTimeline.vue`、步骤“查看结果摘要” | 面板/明细样式参考 |

**复用估算**
- 用量数据层（估算、窗口、span usage、流事件）：约 **75%** 可复用；
- 压缩后端（框架 compaction + 摘要 + 边界投影）：约 **60%** 可复用，**撤销**与快照需新增；
- 前端（输入区、流解析、弹层样式）：约 **50%** 可复用，状态条/面板/交互为新增；
- 综合：**约 60–65%** 代码可复用，压缩撤销是最大新增点。

## 4. 接口契约

### 4.1 用量快照 `ContextUsage`

```json
{
  "totalTokens": 24000,
  "windowTokens": 32000,
  "percent": 75,
  "source": "provider",
  "estimated": true,
  "breakdown": {
    "systemPrompt": 4300,
    "toolDefinitions": 1200,
    "dialogueMemory": 18200,
    "toolResults": 0,
    "other": 300
  },
  "compaction": { "canUndo": false, "tokensSaved": 0 }
}
```

- `totalTokens`：优先取该轮 MODEL span `promptUsage` 之和；缺失时用估算；
- `breakdown`：由装配块按来源映射后估算，`other` = 总计 − 各项之和（负值归零并置 `estimated=true`）；
- 类别映射：`system.*`→systemPrompt；工具动作/指南估算→toolDefinitions；`user.goal`/`memory.*`/`upload.turn`→dialogueMemory；`run.recent.*`/证据→toolResults。

### 4.2 流事件

在 `done` 之前新增一条：

```json
{"v":1,"type":"usage","turnId":"...","seq":N,"usage":{...ContextUsage...}}
```

未知类型前端已有 default 分支，向后兼容。

### 4.3 HTTP

- `GET /ai/normalChat/usage?chatId={id}`：返回最近一次快照；无记录返回 `null`。
- `POST /ai/normalChat/{chatId}/compress`，body `{"keepRecentEvents":20}`：
  返回 `{"tokensBefore":N,"tokensAfter":M,"tokensSaved":N-M,"strategy":"window-summary","summary":"...","compactionId":"...","canUndo":true}`。
- `POST /ai/normalChat/{chatId}/compress/undo`，body `{"compactionId":"..."}`：`{"restored":true}`。

### 4.4 存储

新增 Flyway `V23__chat_context_usage_compaction.sql`：
- `chat_sessions` 增加 `context_usage JSONB`（最近快照）；
- 新表 `chat_compaction_snapshot(id, conversation_id, compaction_id, covered_event_ids JSONB, summary_event_ids JSONB, tokens_saved INT, created_at, undone BOOLEAN)`。

## 5. 实施步骤（按顺序，每步有完成判据）

1. **后端 usage 计算**
   - 在 `MainChatContextAssembler` 的 token 路径按块估算 token，归类生成 `ContextUsage`，加入 `Assembly`；
   - `StructuredDecisionEngine` 增加 `promptSystemTokens/promptToolTokens` 估算写入 span metadata（模板/动作指南），供总量校准；
   - 判据：新增 `ContextUsageTest` 覆盖四类映射、`other` 回退、legacy 路径；现有 545 测试全绿。

2. **流事件与持久化**
   - `ChatStreamEvent` 新增 `TYPE_USAGE` 与工厂；`ChatOrchestrateStreamService` 在 `done` 前发出；
   - `ChatTurnFinalizer`/`ChatSessionsService` 将快照写入 `chat_sessions.context_usage`；新增 `GET /usage`；
   - 判据：MockMvc/集成测试断言事件顺序 `usage→done`、字段完整；GET 能读回。

3. **压缩服务（复用框架 compaction）**
   - 新增 `service/chat/ChatContextCompactionService`：`sessionService.compact(chatId, req -> true, WindowCompactionStrategy.builder().lastEvents(n).summarizer(ChatModelSummarizer.builder(chatModel).build()).build())`；
   - 压缩前写入 `chat_compaction_snapshot`（covered/summary event ids、tokensSaved、boundary id）；
   - 失败（模型超时/摘要失败）返回可读错误且不改会话；`OnSummarizationFailure` 记 WARN；
   - 判据：PostgreSQL 集成测试：10 轮会话压缩后 `getActiveMessages` 减少且含摘要，`tokensSaved>0`。

4. **撤销**
   - 实现 `undo`：按快照删除 boundary/summary synthetic events 并恢复 covered 可见性（框架无公开 uncompact，需用事件表 SQL；先做技术验证，失败则退化为“从快照重建会话事件”）；
   - 判据：压缩→撤销后 `getActiveMessages` 文本与压缩前逐条相等；同一条快照只能撤销一次。

5. **前端状态条与面板**
   - 类型：`streamEvents.ts` 增加 `usage`；`useChatStream` 收到后写响应式 `usage`；
   - 新组件 `ContextUsageBar.vue`（输入框上方：`24K / 32K · 75%` + 细进度条）、`ContextUsagePanel.vue`（四类拆分、压缩按钮、撤销、失败提示）；
   - `ChatBox.vue` 挂载；切换会话时 `GET /usage` 拉取；
   - 判据：`npm run build` 通过；手动用例：新会话无数据显示“暂无”、有轮次后显示、点击展开四类、压缩后刷新消息与数字。

6. **压缩交互**
   - `api/chat.ts` 增加 compress/undo；确认弹窗（预计节省 + 保留最近 N 条）；调用后刷新历史与 usage；撤销按钮；
   - 判据：手动用例覆盖成功/失败/撤销/切换会话四种路径；`prototype.html` 行为与实现一致。

7. **回归**
   - 后端全量 `mvnw -o test` 全绿；前端 `npm run build`；
   - 更新 `docs/requirements/chat-context-usage/` 文档状态。

## 6. 明确不做

- 不做自动压缩触发、压缩调度、压缩历史列表；
- 不做费用/缓存命中；
- 不做非 MAIN_CHAT 场景；
- 不改现有 context 装配/压缩算法本身。

## 7. 验收标准

1. 输入框上方状态条展示总 token、窗口百分比、四类拆分，每轮结束刷新，切换会话能加载最近快照；
2. 面板可展开，压缩按钮在无历史时禁用；
3. 压缩成功后消息列表替换为摘要、显示节省 token、可撤销；撤销后消息与压缩前一致；
4. 压缩失败（模型超时/摘要异常）有明确提示，不破坏会话、不阻塞下一轮发送；
5. 旧会话无 usage 数据显示“暂无”且不影响聊天；
6. 后端测试全绿、前端 `npm run build` 通过。

## 8. 风险与依赖

| 风险 | 应对 |
|---|---|
| 框架 `compact` 与 JDBC 存储组合未在本项目实测 | 第 3 步先做最小验证测试，失败则改用自研摘要+事件重写 |
| 框架无公开 “uncompact” | 第 4 步先验证删除 boundary/summary 事件可恢复；不行则用快照重建事件 |
| token 估算与供应商偏差（中文约 +43%） | UI 标注“估算”，总计优先 provider usage；不据此做硬熔断 |
| 摘要模型调用成本/延迟 | 手动触发、显示预计节省、失败不重试；keepRecent 默认 20 |
| `usage` 事件兼容旧前端 | 新类型 + 旧客户端 default 忽略；不修改 `done` 既有字段 |

## 9. 仍需确认的假设

- ~~压缩保留窗口默认“最近 20 个事件”~~ → 已确认按默认；
- ~~撤销只保留最近一次~~ → 已确认可接受。

## 10. 本轮实现与验收记录（2026-12-12）

**后端**
- `ChatContextUsage` + `ChatContextUsageService`：装配时按槽位估算四类拆分，回合结束用供应商 `promptTokens` 校准并写 `chat_sessions.context_usage`；
- `ChatStreamEvent.TYPE_USAGE`：`done` 前发送 `usage` 事件；
- `GET /ai/normalChat/usage`、`POST /{chatId}/compress`、`POST /{chatId}/compress/undo`；
- `ChatCompactionService`：复用 `SessionService.compact` + `WindowCompactionStrategy` + `ChatModelSummarizer`；快照表 + 撤销删除 boundary/summary 事件；
- Flyway `V23`（已在本机开发库应用）。

**前端**
- `ContextUsageBar.vue`：输入框上方状态条 + 展开面板（四类拆分、压缩、撤销）；
- `useChatStream` 消费 `usage` 事件、切换会话拉快照、压缩/撤销后刷新消息与用量；
- `api/chat.ts` 三个接口；`streamEvents.ts` 类型与解析。

**验收证据**
- `mvnw -o test`：**552 passed / 0 failed / 1 skipped**；
- `npm run build`（vue-tsc + vite）：通过；
- 本机 8199（mock 模型 + PostgreSQL）端到端：聊天返回 `usage` 事件（total 590，四类拆分之和=total）→ `GET /usage` 可读；对 8 条消息会话压缩后 8→6、返回 `canUndo=true`；`undo` 后恢复 8 条、`canUndo=false`；
- 浏览器实测（Vite 5173）：状态条显示在输入框正上方，选中历史会话后显示 `43.5K/32K` 等真实数据；
- 跨轮附件：第一轮上传文章、第二轮不带附件追问，DEBUG 日志出现 `upload.history=97/97`，模型上下文包含上一轮文章正文；
- 未做：真实模型下的摘要质量与节省量验证。

**联调中修复**
- 状态条原按普通文档流插入，被绝对定位的 `.chat-box` 遮挡；改为 `.usage-slot` 绝对定位到输入框上方；
- `V24`：新增 `chat_upload_attachment` 存档附件正文，后续轮次以 `upload.history` 块补充，解决“第二轮就说找不到文章”；
- 用量 total 改用本轮最后一次 MODEL span 的 `promptUsage`（原 `metrics.promptTokens` 是整轮累加，会显示 136% 这类假高）；
- 拆分之和超过 total 时按比例收敛（历史快照读取也校正）。

**已知限制**
- 摘要为一次性生成，失败会返回错误且会话不变；
- 小会话压缩可能因摘要比原文长而 `tokensSaved=0`（数字如实返回）；
- 工具定义当前估算为 0（planner 模板/动作指南计入“其他”），后续可细化；
- 本次修复前上传的旧会话没有附件正文存档，需重新上传一次。
