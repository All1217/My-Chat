# 主聊天「模型思考 + 逐步执行明细」披露 · 实施计划

- **类别**：新增功能
- **分类判据**：Gate1「已商定的预期行为被违背」不成立——思考从未接线、工具事件在重构后失去生产者；Gate2 要的是系统行为改变而非结论；Gate3 现有系统从未提供该能力 → 新增功能。
- **状态**：已实施（2026-12-12），待真实模型下的思考质量验证
- **关联需求文档**：`requirements.html`
- **关联原型**：`prototype.html`
- **目标分支**：main（当前 HEAD `0a586c4`）
- **本轮范围**：Q1 选 C 的第一阶段（步骤级一次性思考）；真流式为第二阶段，本轮只预留通道与本文件第 8 节。

---

## 1. 问题陈述

用户在主聊天里只看到「步骤 1 → 知识库检索」「步骤 2 → 文件处理」这类粗粒度动作行，看不到模型为什么这么决策、也看不到具体调了哪个工具、传了什么参数、拿回什么结果。刷新后同样如此。

对照 DeepSeek Harness：它在每一步旁边给出可展开的「思考」与「运行命令 / 读取文件」明细，用户能顺着时间线读懂 agent 在干什么、在哪一步走偏。

**成功判据（可观察）**：发一条会触发工具的消息后，热区出现「思考」节点且可展开看到该步推理原文；同一步下出现工具子项（名称 + 参数 + 结果摘要，可折叠）；刷新页面后两者仍在；换一个不支持思考的模型时不报错、只是没有思考节点。

---

## 2. 现状调查

### 2.1 可复用资产

| 资产 | 位置 | 复用方式 |
|---|---|---|
| NDJSON 事件协议 | `my-chat-server/src/main/java/com/mychat/common/ChatStreamEvent.java` | 已有 `TYPE_THINKING_DELTA` 与 `thinkingDelta()` 工厂（:45、:67），但全仓无生产者 |
| 回合事件旁路 | `utils/NdjsonStreamSupport.java`、`service/agent/pipeline/ChatTurnEmitter.java` | 思考事件与步骤事件共用同一 sink 与 `accumulated`，落库顺序天然一致 |
| 时间线渲染 | `my-chat-vue3/src/components/AgentActivityTimeline.vue` | 已渲染 route / step / tool 三型 + 「查看结果摘要」折叠 + `childTools()` 子工具，思考节点只需在同一行加一个折叠块 |
| 前端事件归约 | `my-chat-vue3/src/utils/agentTimelineReducer.ts` | `upsert()` 按 `type + id` 原位更新，思考增量可复用同一机制 |
| 落库结构 | `chat_assistant_turns`（V1:161-180，含 `thinking TEXT` + `parts JSONB`）；`vo/MessagePartVO.java` | 思考挂 `parts[].thinking`，**无需 Flyway 迁移** |
| 工具调用边界 | `agent/tool/GuardedToolCallback.java`、`agent/tool/ToolInvocationContext.java` | `invoke()` 同时持有参数、结果、耗时与 `stepIndex`，是发 `tool_call/tool_result` 的唯一合适位置 |
| 步骤生命周期 | `agent/trace/AgentPublicRunListener.java` | `step` 事件的 RUNNING→SUCCEEDED 已打通，无需改动 |

### 2.2 缺口（有据可查）

| 缺口 | 证据 |
|---|---|
| 思考提取器在 Spring AI 2.1 下**三条路径全部失效** | `utils/ReasoningContentExtractor.java` 读 `ChatGenerationMetadata` 的 `reasoningContent`（:39）——2.1.0 把它写在 **AssistantMessage 的 properties**；反射 `getReasoningContent()`（:86）——2.1.0 `AssistantMessage` 只有 `getReasoning()`。该文件全仓无调用方 |
| 思考被**主动关闭** | `application.yaml:65-67` 与 `config/ChatModelFactory.java:54` 硬编码 `extra-body.thinking.type=disabled`，DB 模型行一律继承 |
| 工具事件**没有生产者** | `utils/ObservabilityStreamAdvisor.java` 是唯一发出 `tool_call/tool_result` 的实现，全仓无引用（重构后成为死代码）；`ChatStreamEvent.toolCall/toolResult` 只剩定义 |
| 思考**既不进前端也不落库** | `useChatStream.ts:132-134` 与 `TurnPartsReducer.java:43` 都是空分支，注释写着「Phase 3 不持久化模型思考」 |
| 前端 `thinking` 字段**从不渲染** | `types/AiModule/types.ts:20` 有字段，`MessageItem.vue` 未使用 |

### 2.3 为什么现在不是流式输出（用户提问的专项回答）

**结论：流式在 `db8f310`（2026-11-17，PLAN_01_PHASE_4_MAIN_CHAT_MIGRATION）被移除，不是前端退化。**

三层原因，逐层取证：

1. **前端一直是好的**。`useChatStream.ts` 收到 `text_delta` 就 `streamingContent.value += event.text` 增量渲染；`streamChat.ts` 逐行读 NDJSON。前端从未丢弃增量。
2. **`stream_final` 这个名字还在，行为已经不是流式**。`service/agent/pipeline/stage/StreamFinalAnswerStage.java` 现在只有 35 行：取 `ctx.getAgentRunResult().output()`，**整段发一条** `text_delta`（:27-32）。
3. **退化发生在迁移到 Agent Runtime 的那次提交**。对比两个版本：
   - `ba24a5b`（迁移前）：`StreamFinalAnswerStage` 调 `agentOrchestratorService.streamFinalAnswer(...)`，内部是
     ```java
     agentWorkflowChatClient.prompt().system(FINAL_STREAM_SYSTEM).user(userPrompt)
             .stream().content()
             .filter(s -> s != null && !s.isEmpty());
     ```
     —— 编排结束后**再发一次带 `FINAL_STREAM_SYSTEM` 的模型调用**，逐 token 产 `text_delta`。
   - `db8f310`（迁移后）：删掉了这次二次调用，改为「直接用 Planner `finish` 的 `finalOutput`」。

**为什么会这样改**：Runtime 的答复契约是 `AnswerPolicy#answer(...) : String`（`agent/runtime/AnswerPolicy.java`），`MainChatAnswerPolicy` 的注释写着「直接使用 Planner finish 正文，不重复检索」——去掉第二次模型调用在当时是**有意的降本与去重**（少一次模型调用、避免模型二次改写）。代价是：`String` 返回值的契约天然无法流式，而 Planner 本身是阻塞的 `.call().responseEntity(...)` 结构化输出调用（`StructuredDecisionEngine.java:157-169`），于是整轮里**再没有任何一个流式模型调用**，`text_delta` 只剩整段一条。

**这同时解释了思考为什么无处可流**：思考是在模型响应的流里陆续产生的；本轮既然没有流式调用，思考只能在该步调用结束后一次性拿到。

**第二阶段的修法见第 8 节**（两条路径），本轮按 Q1=C 只做第一阶段，但事件与 UI 都按增量语义设计，第二阶段不用改前端。

### 2.4 Spring AI 2.1 官方口径（本方案的依据）

| 结论 | 依据 |
|---|---|
| 统一入口是 `AssistantMessage.getReasoning()` → `List<ReasoningPart>`；`getText()` / `getToolCalls()` / `getReasoning()` 都是 `getParts()` 的视图 | [2.1.0-M1 发布说明](https://spring.io/blog/2026/09/25/spring-ai-2-1-0-M1-available-now)、[2.1 升级说明](https://docs.spring.io/spring-ai/reference/upgrade-notes.html)（`DeepSeekAssistantMessage.getReasoningContent()` 让位于 `getReasoning()`） |
| `ReasoningPart` 同时承载 DeepSeek `reasoning_content`、Claude thinking、Gemini thoughts，是跨厂商抽象 | [Message Parts 博客](https://spring.io/blog/2026/10/28/spring-ai-message-parts-reasoning-replay) |
| OpenAI 兼容客户端把 `reasoning_content`（无则 `reasoning`）映射成无 payload 的 `ReasoningPart`，并额外在 **AssistantMessage properties** 写一个过渡期 `reasoningContent` 字符串键 | 本地 `spring-ai-openai-2.1.0-sources`：`OpenAiChatModel` 类注释 :129-148、`REASONING_CONTENT` 常量注释 :181-187、`assistantParts()` :528-537、`streamedChoiceMetadata()` :491-503 |
| 流式分片用 `StreamingParts` 标记 `partial` + `partIndex`，`MessageAggregator` 负责重建有序 parts | `spring-ai-model-2.1.0-sources`：`StreamingParts.java:26-59`、`MessageAggregator.java:49-70` |
| 供应商差异只在**请求侧**（怎么让模型开口思考），读取侧已统一 | 同上；无需为新厂商写读取分支 |

**结论：不引入新依赖，不加 `spring-ai-deepseek`，读取层一次写对即可覆盖 DeepSeek / OpenAI / Qwen / 硅基流动 / Ollama。**

---

## 3. 范围

**覆盖**

- `MAIN_CHAT`（主聊天）与共用同一 Runtime 的动作调用；
- 思考：请求参数按 provider 预设生成 + 全局开关 + 提取 + 事件 + 落库 + 时间线渲染；
- 工具明细：恢复 `tool_call` / `tool_result` 生产者，挂到所属步骤下；
- 二者都支持刷新后回放。

**明确不做**

- 不做真流式（Q1=C 的第二阶段，见第 8 节）；
- 不改 `PublicProgressEvent`「不承载 reasoning」的既有契约——思考走独立 `thinking_delta` 通道，不进公开进度事件、不进日志；
- 不改 `StructuredDecisionEngine` 的调用形态（仍是阻塞结构化调用）；
- 不改 `answer_policy` / `AnswerPolicy` 的 `String` 契约；
- 不改 `chat_assistant_turns` 表结构（`thinking` / `parts` 列已够用），**本轮不新增 Flyway 迁移**；
- 不为 paper / 角色扮演 / 股市分析单独做思考 UI（它们复用同一 Runtime，事件会自然产生，但前端不新增页面）；
- 不做思考内容的编辑、搜索、导出。

**依赖**

- 各供应商「开启思考」的请求参数名需实测确认（见风险表）；
- 无需新表、无数据迁移；历史会话的 `parts` 不含 `thinking`，前端按缺省处理。

---

## 4. 实施步骤

> 每步都有可判定的完成判据；步骤按依赖排序，可在一轮内完成 1–12。

### 步骤 1：重写思考提取器

- 做什么：`utils/ReasoningContentExtractor.java` 改为以 `AssistantMessage.getReasoning()` 为主路径：
  1. 遍历 `List<ReasoningPart>`，取 `text()`，为空取 `summary()`，按序拼接；
  2. 兜底读 `assistantMessage.getMetadata().get("reasoningContent")` / `"reasoning"`；
  3. 删除 generation-metadata 路径与反射分支；
  4. 新增 `extractDelta(ChatResponse)`：流式阶段用，单分片 `text()` 原样返回（`partial` 分片已是增量，无需 `nextDelta` 去重）。
- 涉及文件：`my-chat-server/src/main/java/com/mychat/utils/ReasoningContentExtractor.java`
- 完成判据：新增 `ReasoningContentExtractorTest`，覆盖「ReasoningPart 有 text」「只有 summary」「仅 metadata 兜底」「空响应 / 无 reasoning」四种输入并全绿；`mvnw -o test` 中该测试类通过。

### 步骤 2：请求侧开关（provider 预设 + 全局开关）

- 做什么：
  1. 新增 `config/AgentReasoningProperties.java`（`@ConfigurationProperties("app.chat.reasoning")`）：`enabled`（默认 `true`）、`maxCharsPerStep`（默认 `8000`）、`preferSummary`（默认 `false`）；
  2. 新增 `config/ReasoningRequestPolicy.java`：`applyExtraBody(provider, modelId, baseExtraBody, enabled)`，规则表
     | provider | 开启时写入 | 关闭时 |
     |---|---|---|
     | `deepseek` | `thinking: {type: "enabled"}` | `thinking: {type: "disabled"}` |
     | `qwen` | `enable_thinking: true` | `enable_thinking: false` |
     | `siliconflow` | `enable_thinking: true` | 删除该键 |
     | `openai` | 走 `OpenAiChatOptions.reasoningEffort`（仅模型名命中 `o\d` / `gpt-5` 时） | 不设 |
     | `ollama` / `custom` | 不传（宁可无思考，不可 400） | 不传 |
     
     写入前先删掉 `baseExtraBody` 中的冲突键，避免残留 `disabled`；
  3. `config/ChatModelFactory.java` 改为调用该策略，不再硬编码 `thinking: disabled`；
  4. `application.yaml` 的 `spring.ai.openai.chat.options.extra-body` 保持原样（作为 base），新增
     ```yaml
     app:
       chat:
         reasoning:
           enabled: ${CHAT_REASONING_ENABLED:true}
           max-chars-per-step: 8000
     ```
     并写明「开启会增加 token 成本与首包延迟，可置 false 回退」。
- 涉及文件：`config/AgentReasoningProperties.java`（新增）、`config/ReasoningRequestPolicy.java`（新增）、`config/ChatModelFactory.java`、`src/main/resources/application.yaml`
- 完成判据：`ReasoningRequestPolicyTest` 覆盖 5 个 provider × 开/关共 10 组断言（关闭时产出的 extraBody 与 base 语义等价、开启时无 `disabled` 残留）；启动后 `/actuator/configprops` 能看到 `app.chat.reasoning`。

### 步骤 3：回合级流上下文（ThreadLocal）

- 做什么：新增 `utils/TurnStreamContext.java`，字段 `turnId` / `AtomicInteger seq` / `Consumer<ChatStreamEvent> emitter` / `List<ChatStreamEvent> accumulated` / `String stepId`；提供 `open(...)`、`close()`、`setStep(String)`、`clearStep()`、`current()`（无上下文返回 `null`）、`registerAccessor()`（仿 `WorkspaceContext.registerAccessor()`，供 Reactor 传播兜底）。
  - 只依赖 `common.ChatStreamEvent` 与 `java.util`，不反向依赖 `service` 层。
- 涉及文件：`utils/TurnStreamContext.java`（新增）、`config/ContextPropagationConfiguration.java`（加一行注册）
- 完成判据：`TurnStreamContextTest` 覆盖「未 open 时 current() 为 null」「open 后可写 stepId」「close 后清空」「两个线程互不可见」。

### 步骤 4：思考事件协议扩展

- 做什么：`common/ChatStreamEvent.java` 的 `thinkingDelta` 增加 `stepId` 参数版本（同时填 `stepId` 与 `id`，便于前端按 id 归约），保留旧 3 参重载委托到新版本（`stepId=null` 表示回合级思考）。
- 涉及文件：`common/ChatStreamEvent.java`
- 完成判据：新增单测断言新工厂产出的 `type=thinking_delta`、`stepId`/`id` 已填、`text` 正确；既有协议测试全绿。

### 步骤 5：思考采集 Advisor

- 做什么：新增 `utils/ReasoningStreamAdvisor.java`，实现 `CallAdvisor` + `StreamAdvisor`：
  - `adviseCall`：`chain.nextCall(request)` 之后 `ReasoningContentExtractor.extract(...)`，非空则用 `TurnStreamContext.current()` 发 `thinking_delta`（带当前 `stepId`）；
  - `adviseStream`：`doOnNext` 用 `extractDelta(...)` 逐分片发送（本轮无调用方，为第二阶段预留，逻辑一并写对）；
  - `getOrder() = Ordered.HIGHEST_PRECEDENCE + 410`（落在 `ToolCallingAdvisor` 内侧，工具循环每一轮都能采到）；
  - 无 `TurnStreamContext` 时直接 passthrough（保证市场 / paper / 摘要等共用 `agentWorkflowChatClient` 的调用零影响）。
- 涉及文件：`utils/ReasoningStreamAdvisor.java`（新增）、`config/ChatClientAssembler.java`（`tool()` / `rag()` / `workflow()` 三处 `defaultAdvisors` 追加）
- 完成判据：`ReasoningStreamAdvisorTest` 用 mock `CallAdvisorChain` 断言：有上下文且响应含 reasoning → 发 1 条带 `stepId` 的事件；无上下文 → 不发；reasoning 为空 → 不发；`adviseStream` 对两片增量各发 1 条。

### 步骤 6：步骤归属（AgentLoop 设置当前 stepId）

- 做什么：`agent/runtime/AgentLoop.java` 的 `iterate()` 每轮迭代：
  - 进入 decide 前 `TurnStreamContext.setStep(AgentRunRepository.stepId(runId, state.nextStepIndex()))`（Planner 的思考属于"决定第 N 步"）；
  - 动作执行期间保持同一 stepId（Action 内工具循环的思考同属第 N 步）；
  - `finally` 里 `clearStep()`，异常路径不漏。
- 涉及文件：`agent/runtime/AgentLoop.java`
- 完成判据：新增单测用 Fake `DecisionEngine` 在 `decide()` 内读 `TurnStreamContext.current().stepId()`，断言等于 `runId-step-1`；循环退出后 `stepId` 为空。

### 步骤 7：恢复工具明细事件

- 做什么：`agent/tool/GuardedToolCallback.invoke()` 在真正调用前后发事件：
  - 调用前发 `tool_call`：`id = stepId + "-tool-" + 本步序号`（`AtomicInteger` 计数器挂在 `ToolInvocationContext.Holder` 上），`parentStepId = 当前 stepId`，`args` 用 `toolInput` 解析成 Map（失败走 `ChatStreamEvent.rawArgs`），脱敏沿用 `safeArgs`；
  - 调用后（含异常）发 `tool_result`：`ok` 按是否抛异常，`preview` 用 `ChatStreamEvent.truncatePreview` 截到 4096，`elapsedMs` 用现有计时；
  - 无 `TurnStreamContext` 时静默跳过（paper / 市场等后台调用不受影响）。
- 涉及文件：`agent/tool/GuardedToolCallback.java`、`agent/tool/ToolInvocationContext.java`（加计数器）
- 完成判据：`GuardedToolCallbackTest`（如无则新建）断言：成功时先 `tool_call` 后 `tool_result` 且 `parentStepId` 一致；工具抛异常时 `tool_result.ok=false` 且 `preview` 含错误文本；超长结果被截断并置 `truncated=true`。

### 步骤 8：管道接线

- 做什么：`service/agent/pipeline/ChatTurnPipeline.streamOrchestrate()` 里在 `Flux.fromIterable(stages)` 之前 `TurnStreamContext.open(turnId, ctx.getSeq(), e -> ChatTurnEmitter.emit(ctx, e), ctx.getAccumulated())`，在现有 `doFinally` 里先 `TurnStreamContext.close()` 再 `finalizer.finalizeTurn(...)`。
- 涉及文件：`service/agent/pipeline/ChatTurnPipeline.java`
- 完成判据：`ChatTurnPipelineFlowTest` 补一例：mock 模型返回带 reasoning 的响应时，NDJSON 中同时出现 `route` / `thinking_delta` / `step` / `text_delta` / `done`，且 `thinking_delta` 的 `stepId` 与后续 `step` 一致。

### 步骤 9：落库与回放（后端）

- 做什么：
  1. `vo/MessagePartVO.java` 增加 `thinking`（`String`）与 `thinkingTruncated`（`Boolean`）；
  2. `utils/TurnPartsReducer.java`：
     - `TYPE_THINKING_DELTA` 按 `stepId` **追加**到对应 step part 的 `thinking`；
     - 思考可能先于 `step` 事件到达 → 用 `pendingThinking` Map 暂存，`applyStep` 时合并；
     - 单步超过 `maxCharsPerStep` 截断并置 `thinkingTruncated=true`；
     - `stepId` 为空时记到回合级 `snapshot.thinking`（保留该字段语义）；
     - 思考**不写入** `assistantText`，不进入 parts 的 `resultPreview`。
- 涉及文件：`vo/MessagePartVO.java`、`utils/TurnPartsReducer.java`
- 完成判据：`TurnPartsReducerTest` 覆盖「thinking 先于 step」「多步分别归属」「超长截断」「无 stepId 落回合级」「assistantText 不含思考」五组断言。

### 步骤 10：前端协议与归约

- 做什么：
  1. `types/AiModule/streamEvents.ts`：`step` part 增加 `thinking?: string`、`thinkingTruncated?: boolean`；
  2. `utils/agentTimelineReducer.ts`：新增 `thinking_delta` 分支——按 `event.stepId` 找 step part 追加思考；尚未存在时创建 `status:'running'`、`action:'planner'` 的占位 step（id 相同，后续 step 事件 upsert 合并）；`normalizeTimelineParts` 从 `raw.thinking` / `args.thinking` 读回；
  3. `composables/useChatStream.ts`：`thinking_delta` 从空分支改为 `applyTimelineEvent(streamingParts.value, event)`。
- 涉及文件：上面 3 个文件
- 完成判据：`npm run build`（`vue-tsc -b && vite build`）通过；手动用例：思考先到、步骤后到时占位不重复插入。

### 步骤 11：时间线渲染

- 做什么：`components/AgentActivityTimeline.vue` 的 step 行内新增「思考」折叠块：
  - **位置**：步骤标题之下、工具子项之上（思考先于动作发生，顺序与 DeepSeek Harness 一致；已用 `prototype.html` 验证，反过来读会像「先干活后想」）；
  - 标题 `思考过程 · {字数}`，默认收起（避免长推理刷屏）；
  - `status === 'running'` 时标题显示「思考中…」+ `Loading` 图标，此时默认展开；
  - 内容用现有 `.detail-pre` 样式（等宽、`max-height: 240px`、可滚动），加 `.thinking-pre` 微调字色；
  - `thinkingTruncated` 时尾部提示「思考过长，已截断」；
  - 复用现有 `el-collapse`，不引入新组件、不引入新依赖。
- 涉及文件：`components/AgentActivityTimeline.vue`
- 完成判据：手动用例三态（思考中 / 已折叠显示字数 / 展开看全文）均正常；折叠块展开不撑破消息宽度。

### 步骤 12：兼容旧数据与文档

- 做什么：
  1. `components/MessageItem.vue`：若 `message.thinking` 非空且 `parts` 里没有任何 `thinking`，渲染一个整段思考折叠（兼容老接口数据与未来整轮思考）；
  2. `docs/my-chat项目介绍.md` 中「流式响应 + 思考链 … ⚠️ 思考未接线」一行改为已接线，并补一句「工具明细事件已恢复」；
  3. 本文档补「实现与验收记录」。
- 涉及文件：`components/MessageItem.vue`、`docs/my-chat项目介绍.md`、本文件
- 完成判据：`npm run build` 通过；文档改动可检索到。

---

## 5. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定 `app.chat.reasoning.enabled=true` 且模型支持思考，当发送一条会触发工具的消息，则时间线出现「思考」节点，可展开看到该步推理原文 | 本机起服务 + 浏览器发消息，肉眼核对 + Network 里 `thinking_delta` 事件带 `stepId` | 1、2、5、6、11 |
| 2 | 给定同一轮对话，当工具被调用，则对应步骤下出现工具子项（名称 + 参数 + 结果摘要），可折叠查看 | 界面对照 + `tool_call` / `tool_result` 事件里 `parentStepId` 与 `step.stepId` 相等 | 4、7 |
| 3 | 给定已完成的一轮，当刷新页面，则思考与工具明细仍在 | F5 后打开 `GET /ai/history/getMessages/{chatId}`，`parts[].thinking` 与 tool 片段存在 | 9 |
| 4 | 给定 `enabled=false` 或模型为 Ollama，当发送消息，则不请求思考参数、不出现思考节点、不报错 | 关开关发消息；查请求体无 `thinking` / `enable_thinking` | 2 |
| 5 | 给定任意一轮，思考原文不进入正文与 Memory | `chat_assistant_turns.assistant_text` 与 `AI_SESSION_EVENT` 的 ASSISTANT 内容不含思考片段 | 9 |
| 6 | 后端 `.\mvnw.cmd -o test` 全绿；前端 `npm run build` 通过 | 命令退出码 0 | 全部 |

---

## 6. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险 | 各供应商「开启思考」参数名不统一且未逐个实测（DeepSeek 代理的 `thinking.type`、Qwen 的 `enable_thinking`、硅基流动的 `enable_thinking`） | 实施时每家先发 1 次真实请求确认；不支持的 provider 保持「不传」（宁可无思考，不可 400）。规则表集中在一个类里，改一行即可 |
| 风险 | 开启思考后 Planner 的结构化 JSON 输出可能被推理内容干扰，解析失败率上升 | 已有 `MAX_ATTEMPTS=2` 重试 + `StructuredOutputRepairService` 兜底；若实测明显变差，改为「Planner 关闭思考、仅 `general` / `finish` 开启」（策略已按 provider 粒度设计，可加一维） |
| 风险 | 思考可能夹带用户 prompt 片段或内部指令 | 只在本人会话可见；不写日志、不进 `PublicProgressEvent`；单步上限 `maxCharsPerStep` |
| 风险 | 工具事件恢复后单轮事件量上升（可能数十条），`sink` 为 `replay().limit(1024)`，溢出会丢尾部事件 | `preview` 沿用 4096 截断；实现后观察真实轮次事件数，超 800 则下调预览上限或折叠高频工具（如 `ls`） |
| 风险 | ThreadLocal 泄漏导致下一轮串号 | `ChatTurnPipeline` 的 `doFinally` 强制 `close()`；`AgentLoop` 每轮 `finally clearStep()`；单测覆盖 |
| 依赖 | Spring AI 2.1.0 已提供 `AssistantMessage.getReasoning()` 与流式 `StreamingParts`（本地 jar 已核对） | 无需升级、无需新依赖 |
| 依赖 | 真实模型可返回 `reasoning_content`（取决于第 2 步参数是否被服务端接受） | 第 2 步完成判据含一次真实调用验证 |
| 未验证 | `qwen` / `siliconflow` 的思考参数名来自其 OpenAI 兼容文档惯例，未在本项目实测 | 实施时逐个确认，失败则退回「不传」 |

---

## 7. 交付物

- [x] 后端代码：`ReasoningContentExtractor`（重写）、`ReasoningRequestPolicy`、`AgentReasoningProperties`、`TurnStreamContext`、`ReasoningStreamAdvisor`、`ChatStreamEvent`、`AgentLoop`、`GuardedToolCallback`、`ChatClientAssembler`、`ChatModelFactory`、`ChatTurnPipeline`、`TurnPartsReducer`、`MessagePartVO`、`application.yaml`
- [x] 前端代码：`streamEvents.ts`、`agentTimelineReducer.ts`、`useChatStream.ts`、`AgentActivityTimeline.vue`、`MessageItem.vue`
- [x] 测试：5 个测试类 + 1 条跨线程传播验收用例；前端 `npm run build`
- [x] 文档：`docs/my-chat项目介绍.md` 状态行、本文件验收记录
- [x] `requirements.html` 已同步

---

## 8. 第二阶段（本轮不做，仅记录方案）

**目标**：思考与正文逐 token 出现，观感对齐 DeepSeek Harness。

**前置事实**：本轮实现后，全链路已具备「增量」语义——`ReasoningStreamAdvisor.adviseStream` 按分片发、前端按增量拼接。缺的只是**一个流式模型调用**。

**两条候选路径**：

| 路径 | 做法 | 优点 | 代价 |
|---|---|---|---|
| A. 恢复最终答复的二次流式生成 | 编排结束后用 `finish` 的 `finalOutput` 作草稿，再发一次 `.stream().content()`（等价于 `ba24a5b` 的 `streamFinalAnswer`） | 风险最低，答案逐字；思考也能在该次调用里逐字直播 | 多一次模型调用（token 成本 + 首包延迟）；思考出现在步骤之后，不像 DSH 的「每步先思考」 |
| B. Planner 改流式 | `StructuredDecisionEngine` 改 `.stream().chatResponse()`，自行聚合文本后解析 JSON | 最接近 DSH：每步决策时思考逐字出现 | 失去 Spring AI 结构化输出转换器，需自写 JSON 提取 + 校验；10 个共用该引擎的场景都有回归风险 |

**建议**：先 A（低风险、立刻拿回逐字答案与逐字思考），把 B 作为独立实验，用 `agent/eval` 的用例集对比两步的解析失败率与耗时，再决定是否替换。

> 2026-12-13 备注：曾尝试第三条路（主聊天改原生工具调用 `native-tool-loop`，答复即正文、流式免费），
> 因改动面过大（执行边界、Run 预算、工作集读侧、回读动作全部要重接）已**整体回滚**，
> 主聊天回到阻塞式结构化决策。回滚范围：`NativeToolLoopRunner` / `NativeToolLoopStrategy` /
> `ActionToolCallback` 及对应测试删除，`MainChatScenario` 回 `orchestrator-workers`，
> `StreamFinalAnswerStage` 回整段发送。若要再做，必须先补齐 Run 级预算与工作集读侧。

---

## 附录 A：澄清记录

| 轮次 | 问题 | 用户回答 |
|---|---|---|
| 1 | 思考以什么形态出现？A 步骤级一次性 / B 真流式 / C 先 A 后 B | **C**，并要求说明「为什么现在不是流式输出（以前有过）」→ 见 2.3 |
| 1 | 思考开关放哪一层？A 供应商预设 + 全局开关 / B 加 `llm_model.reasoning_mode` 列 / C 一律请求 | **A**（不改表结构，避免 Flyway 迁移与设置页改动） |
| 1 | UI 做到什么程度？A 时间线节点 + 落库回放 / B 只塞折叠区不落库 / C A + 原文抽屉 | **A** |

**分类复核**：澄清后仍为「新增功能」——用户要的是系统行为改变，且思考披露与工具明细都是从未提供过的能力。未出现回退信号。

## 附录 B：本文档与实现的自检

- 覆盖范围与 `requirements.html` 第三节一致；
- 验收标准 6 条与 `requirements.html` 第四节逐条对应；
- `prototype.html` 只描述「思考节点 + 工具子项」的交互，不引入本文档未覆盖的能力；
- 「明确不做」与 `requirements.html` 第三节「明确不包含」一致。

## 附录 C：本轮实现与验收记录（2026-12-12）

**后端**

| 文件 | 改动 |
|---|---|
| `utils/ReasoningContentExtractor.java` | 重写：`AssistantMessage.getReasoning()` → `ReasoningPart`（text 优先、summary 兜底）为主路径，message metadata 的 `reasoningContent`/`reasoning` 兜底；删除失效的 generation-metadata 与反射路径；`nextDelta` 同时兼容累计值与纯增量供应商 |
| `config/ReasoningRequestPolicy.java` | 新增：按 provider 生成思考请求参数（deepseek→`thinking.type`、qwen/siliconflow→`enable_thinking`、openai→`reasoningEffort`、ollama/custom→不加），关闭时不留 `enabled` 残留 |
| `config/AgentReasoningProperties.java` | 新增：`app.chat.reasoning.enabled/max-chars-per-step/prefer-summary` |
| `config/ChatModelFactory.java` | 改为调用策略，删掉写死的 `thinking: disabled`；OpenAI 推理模型额外设 `reasoningEffort` |
| `utils/TurnStreamContext.java` | 新增：回合级 ThreadLocal（turnId/seq/emitter/accumulated/stepId/closing 标记），注册 Micrometer 访问器；`closed` 标记挡住长期线程上的残留引用 |
| `utils/ReasoningStreamAdvisor.java` | 新增：`CallAdvisor` 整段发、`StreamAdvisor` 按分片发；order = `HIGHEST_PRECEDENCE + 410`（工具循环内侧）；无回合上下文静默 |
| `config/ChatClientAssembler.java` | tool / rag / workflow 三个客户端挂上该 Advisor |
| `config/ContextPropagationConfiguration.java` | 注册 `TurnStreamContext` 访问器 |
| `agent/runtime/AgentLoop.java` | 每轮迭代先 `setStep(runId-step-N)` 再 `decide()`，退出时 `clearStep()` |
| `common/ChatStreamEvent.java` | `thinkingDelta(..., stepId, ...)`；`toolCall`/`toolResult` 增加 `parentStepId`（+`elapsedMs`）重载 |
| `agent/tool/GuardedToolCallback.java` | 调用前后发 `tool_call`/`tool_result`，`parentStepId` 指向所属步骤，id 稳定为 `step-N-tool-K`，结果截断 4096 |
| `agent/tool/ToolInvocationContext.java` | 增加每步骤内的工具序号 |
| `service/agent/pipeline/ChatTurnPipeline.java` | `Mono.defer` 内开上下文，`doFinally` 先 `close()` 再 Finalizer |
| `utils/TurnPartsReducer.java`、`vo/MessagePartVO.java` | 思考按 `stepId` 累积、超限截断；只有思考没有 step 事件时补 `planner` 收尾占位；回合完成时把残留 `running` 收成 `done`，取消时收成 `cancelled` |
| `service/chat/impl/ChatAssistantTurnServiceImpl.java` | 落库时按配置的 `max-chars-per-step` 截断 |
| `application.yaml` | 新增 `app.chat.reasoning` 配置块（`CHAT_REASONING_ENABLED` 可关） |

**前端**

| 文件 | 改动 |
|---|---|
| `types/AiModule/streamEvents.ts` | `step` 片段增加 `thinking` / `thinkingTruncated` |
| `utils/agentTimelineReducer.ts` | `thinking_delta` 按 `stepId` 累积；先到先建 `planner` 占位步骤，同 id 与后续 step 事件合并；历史归一化读取 `thinking` |
| `composables/useChatStream.ts` | `thinking_delta` 不再丢弃；`done` 时把残留 running 收成 done |
| `components/AgentActivityTimeline.vue` | 步骤标题下、工具子项上新增「思考过程」折叠（原生 `<details>`，运行中默认展开、完成后收起并显示字数）；新增 `planner` 中文名 |
| `components/MessageItem.vue` | 兼容整轮 `thinking`（步骤级已有思考时不重复展示） |

**验收证据**

- 后端全量 `.\mvnw.cmd -o test`：**574 passed / 0 failed / 1 skipped**，`BUILD SUCCESS`（其中新增 27 项：提取器 5、策略 6、归约 6、Advisor 3、工具事件 1（并入既有类）、跨线程传播 1）；
- 前端 `npm run build`（`vue-tsc -b && vite build`）：通过（20.6s，仅有既存的 chunk 体积告警）；
- 关键技术风险已用测试证伪：`TurnStreamContextPropagationTest` 断言编排线程（`boundedElastic`）能读到回合上下文并产出 `thinking_delta`，且第一条无步骤归属、第二条挂 `run-step-1`，NDJSON 类型序为 `route → thinking_delta ×2 → text_delta → done`；
- 思考不污染正文：`TurnPartsReducerThinkingTest.assistantTextExcludesThinking` 断言 `assistantText` 不含思考文本。

**未验证（需真实环境）**

- 真实模型下 `thinking.type=enabled` 是否被当前 DeepSeek 代理接受、返回的 `reasoning_content` 是否非空；
- 开启思考后 Planner 结构化输出的解析成功率是否变化（若变差，按风险表改为「Planner 关、general/finish 开」）；
- Qwen / 硅基流动的 `enable_thinking` 参数名；
- 单轮事件量是否逼近 sink 的 1024 上限。

**已知限制（本轮有意为之）**

- YAML 兜底模型（`llm_model` 无默认行时直接用的 `spring.ai.openai` 自动配置）不经过 `ReasoningRequestPolicy`，仍带 YAML 的 `thinking.type=disabled`。正常路径由 `LlmModelSeedRunner` 写入默认行，兜底只在建表失败时出现，故未改动 YAML 默认值（保持对 custom 供应商的保守行为）；
- 思考只对主聊天回合可见：后台场景（市场分析、模拟炒股、摘要）共用同一 ChatClient，但无回合上下文，事件静默不产生。

