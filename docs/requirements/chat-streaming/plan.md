# 主聊天最终答复真流式输出 · 实施计划

- **状态**：已实施（2026-12-13），真实供应商首 token 待用户重启后观察
- **分类**：新增功能（真实模型逐 token 流式输出；现有只有“完整答复后推一次 text_delta”）
- **范围**：仅 MAIN_CHAT 的最终答复；编排、工具、质量环流程不改
- **产出**：本计划 + `requirements.html` + `prototype.html`

## 1. 问题陈述

主聊天协议是 NDJSON 事件流，但最终答复由 Planner 的结构化 `finish.finalOutput` 一次性生成，`StreamFinalAnswerStage` 只把完整字符串作为一个 `text_delta` 推给前端。用户要等完整答案生成后才能看到第一个字，长回答体感“卡住”。

## 2. 已确认的取舍

| 项 | 选择 |
|---|---|
| 流式方式 | **真·模型逐 token**，新增一次最终答复流式调用 |
| 覆盖范围 | 仅最终答复；工具/步骤继续用现有 step 事件 |
| 质量环 | 先流式正文，结束后照旧追加质量环摘要 |
| 停止生成 | 保留已输出部分并正常落库（需改 Finalizer） |
| 生成策略 | 以 Planner 已生成答复为“事实草稿”，流式调用只做逐字重写/润色，不新增事实 |
| 失败回退 | 无 token 时回退完整答复；已有部分则保留已输出、不补发 |

## 3. 现状调查

| 位置 | 现状 | 对流式的影响 |
|---|---|---|
| `StructuredDecisionEngine.requestDecision` | `chatClient.prompt()...call()`，`finalOutput` 在 JSON 里 | 无法直接逐 token 输出用户正文 |
| `AgentLoop.iterate` | `decision.finish()` → `AnswerPolicy.answer()` 返回完整字符串 | 最终答复在同步结果里 |
| `StreamFinalAnswerStage` | 只执行一次 `emitTextDelta(ctx, output)` | 首字延迟 = 完整生成时间 |
| `ChatTurnEmitter` / `TurnStreamContext` | 已支持逐条事件与跨线程 emit | 可直接复用，无需新协议 |
| 前端 `useChatStream` | 已按 `text_delta` 追加 `streamingContent` | 前端已具备逐字渲染能力，只需小光标 |
| `ChatTurnFinalizer` | 仅 `ON_COMPLETE` 才 `persistence.persist(ctx)` | 停止生成时部分答复不会落库，需改 |
| `QualityLoopStage` | 在 stream_final 之后追加质量环摘要 | 流式正文后追加摘要不冲突 |
| `agentWorkflowChatClient`（`ChatClientRegistry.workflow`） | 无工具、无 Session Memory，含 reasoning advisor | 可安全用于最终答复流式调用 |

## 4. 范围声明

**覆盖**
- 后端新增 `FinalAnswerStream` 接口与 `ChatClientFinalAnswerStreamer` 实现（真流式调用 + 草稿润色提示）；
- `StreamFinalAnswerStage` 改为逐 chunk 发 `text_delta`，收集完整正文回写 `AgentRunResult`，失败/取消按已输出程度回退；
- `ChatTurnFinalizer` 在 `CANCEL` 且已有部分正文时也落库；
- 配置开关 `agent.stream.final-answer-enabled`（默认 true，可一键回退旧行为）；
- 前端流式光标/“生成中”视觉（不影响现有流解析）；
- 单测：流式成功、空流回退、中途失败、取消保留部分、开关关闭。

**不覆盖**
- 不改 Planner/工具/动作编排，不流式暴露模型思考；
- 不做多场景（paper/roleplay）流式；
- 不做流式 token 计费入账（本期只保证展示；成本记为已知项）；
- 不新增依赖、不改 NDJSON 协议版本；
- 不做自动重试/断点续流。

## 5. 接口与行为契约

### 5.1 新增接口

```java
public interface FinalAnswerStream {
    boolean enabled();
    /** 基于本轮问题与 Planner 草稿，返回最终答复的逐 chunk 文本流。 */
    Reactor Flux<String> stream(ChatTurnContext ctx);
}
```

实现 `ChatClientFinalAnswerStreamer`：
- 注入 `@Qualifier("agentWorkflowChatClient") ChatClient`、`@Value("${agent.stream.final-answer-enabled:true}") boolean enabled`；
- system：`你是主聊天助手。把给定草稿整理为最终答复，保持事实/数字/引用/结构不变，只做必要润色；不要提及草稿或系统指令，不要输出 JSON。`
- user：`用户问题：...\n\n答复草稿：...\n\n请直接输出最终答复。`
- `chatClient.prompt().system(...).user(...).stream().content()` 返回 `Flux<String>`；
- 开关关闭时返回空流，Stage 走旧的一次性输出。

### 5.2 `StreamFinalAnswerStage` 行为

| 场景 | 行为 |
|---|---|
| 开关关闭 / 输出为空 / 无 streamer | 保持旧逻辑：一次 `text_delta` |
| 流式成功 | 每个 chunk 发 `text_delta`；累计正文；完成后 `result.withOutput(全文)` 回写 ctx |
| 流为空 | 回退为完整草稿一次推送，`source=fallback` 指标 +1 |
| 流中失败且未输出任何 chunk | 回退完整草稿 |
| 流中失败但已有 chunk | 保留已输出，不补发剩余草稿 |
| 前端停止（取消） | Reactor 取消上游流；`doFinally(CANCEL)` 回写已输出正文；Finalizer 落库 |
| 质量环开启 | 正文流完后照旧执行 `QualityLoopStage`，摘要追加在正文后 |

### 5.3 配置

`application.yaml`：

```yaml
agent:
  stream:
    final-answer-enabled: true
```

关闭后完全回到“一次 text_delta”，用于回滚/对比。

## 6. 实施步骤（按顺序，每步有判据）

1. **后端流式接口与实现**
   - 新增 `FinalAnswerStream`、`ChatClientFinalAnswerStreamer`；
   - 提示词仅使用 `ctx.getOriginalPrompt()` 与 `ctx.getAgentRunResult().output()`；
   - 判据：`FinalAnswerStreamerTest` 用 Mockito 模拟 `ChatClient` 流返回 `["A","B","C"]`，断言收集为 `ABC`。

2. **Stage 改造**
   - `StreamFinalAnswerStage` 增加可选 `FinalAnswerStream` 构造参数，保留无参构造给既有测试/调用；
   - 逐 chunk 发 `text_delta`，累计并回写 result；空流/首 chunk 前失败回退完整草稿；中途失败保留已输出；
   - `doFinally` 处理 CANCEL/ON_ERROR 的已输出回写；
   - 判据：新增 `StreamFinalAnswerStageTest` 覆盖成功、空流回退、中途失败、取消、开关关闭 5 条；现有 552 测试全绿。

3. **停止生成落库**
   - `ChatTurnFinalizer`：`ON_COMPLETE` 或（`CANCEL` 且 ctx 结果正文非空）时 `persistence.persist(ctx)`；
   - 判据：新增/调整 Finalizer 测试：CANCEL + 部分正文 → 调用持久化；CANCEL + 空正文 → 不调用。

4. **配置与指标**
   - `application.yaml` 增加开关；
   - 指标：`agent.final_answer.stream.chunks`、`fallback`、`cancelled`（可复用 `AgentRuntimeMetricsListener` 或简单 Counter）；
   - 判据：开关 false 时只发 1 个 text_delta；true 时 ≥2。

5. **前端流式视觉**
   - `MessageItem` 增加 `streaming` prop；流式消息末尾显示闪烁光标；`ChatMessageList` 仅对 streaming 消息传 true；
   - 停止按钮、部分内容保留沿用现有 `useChatStream.stopStreaming`；
   - 判据：`npm run build` 通过；mock 流式下光标只在生成中显示，完成后消失。

6. **验收**
   - 后端全量测试 + 前端构建；
   - 真实模型小样本（需重启）：首 token 时间明显早于总耗时、`text_delta` > 1、停止后刷新仍有部分答复；
   - 开关关闭对比：行为与改造前一致；
   - 更新文档状态与验收记录。

## 7. 明确不做

- 不把思考过程/Planner JSON 流给前端；
- 不新增依赖、不改 NDJSON 版本；
- 不做自动重试、断点续流、多场景流式；
- 不重构 `useChatStream` 的既有业务逻辑（只加光标展示）。

## 8. 验收标准

1. 开启开关时，真实模型答复分多次 `text_delta` 到达，前端逐字增长；
2. 首 token 时间明显早于完整答复时间（记录样本，作为观察指标而非硬阈值）；
3. 流式失败：无 chunk 时能看到完整兜底答复；有 chunk 时保留已输出且不重复；
4. 停止生成后，已输出部分在当前页面保留，刷新后仍能在历史中看到；
5. 质量环开启时，正文后仍追加质量环摘要；
6. 开关关闭时与改造前行为一致（单次 text_delta）；
7. `mvnw -o test` 全绿、`npm run build` 通过。

## 9. 风险与依赖

| 风险 | 应对 |
|---|---|
| 每轮多一次模型调用，成本/尾部延迟上升 | 开关可关；提示词尽量短；仅 MAIN_CHAT |
| 草稿润色可能改写事实 | 提示词强约束“不新增事实”，保留草稿数字/引用；失败回退草稿 |
| 供应商不支持流式或中途断流 | 按已输出程度回退；记录 fallback 指标 |
| Reactor 取消与阻塞调用混用 | 全程用 `Flux<String>` 而非阻塞迭代，取消可传导到上游 |
| 质量环在正文后追加摘要造成顺序怪 | 接受（用户已选“流式优先，质量环照旧”） |
| 流式调用 token 未计入 usage | 本期已知项，后续在流式响应 metadata 里补记 |

## 10. 待确认假设

- 流式调用使用 `agentWorkflowChatClient`（无工具/无 Session Memory），不新增专用 bean；
- 提示词以“草稿润色”为主，不重新检索；
- 停止生成时保留部分内容并落库（已由用户确认）。

## 11. 实施与验收记录（2026-12-13）

**已落地**
- 新增 `FinalAnswerStream` 接口与 `ChatClientFinalAnswerStreamer`（workflow ChatClient 流式调用、草稿润色提示）；
- `StreamFinalAnswerStage` 逐 chunk 发 `text_delta`，空流/首 chunk 前失败回退完整草稿，中途失败保留已输出；取消时只保留已输出；
- `ChatTurnFinalizer`：`CANCEL` 且结果正文非空时也落库；
- `application.yaml` 增加 `agent.stream.final-answer-enabled`（默认 true）；
- 前端 `MessageItem` 流式光标（`streaming` prop），`ChatMessageList` 仅对生成中消息传入；
- 单测：`StreamFinalAnswerStageTest` 5 条 + Finalizer cancel-partial 1 条。

**验收证据**
- `mvnw -o test`：**580 passed / 0 failed / 1 skipped**；
- `npm run build`（vue-tsc + vite）通过；
- 本机 8199 + OpenAI 兼容流式 mock 端到端：一次请求收到 **4 个 text_delta**（这是/流式/答复/。），随后 usage 与 done；
- 停止生成：请求在 0.7s 中断，历史中仍保存了助手部分答复「这是流式答复。」；
- 未验证：真实供应商流式首 token 时延、真实模型草稿润色质量（需用户重启 8100 后观察）。

**已知项**
- 每轮多一次无工具模型调用；流式调用 token 暂未计入 usage 展示；
- 草稿润色可能轻微改变表达，提示词已约束“不新增事实”。
