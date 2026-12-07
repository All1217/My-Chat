# Plan 1：场景承载面地基（顺手修 + 声明模型骨架，行为不变）

- **类别**：业务调整
- **分类判据**：命中判别树 Gate 3——场景 Profile、注册表、启动校验都已经存在，这次换的是「场景怎么写、怎么校验、怎么被评测」的做法，不是从 0 到 1 新增能力。
- **状态**：可执行
- **关联需求文档**：`requirements.html`
- **关联原型**：无（纯后端与测试改造；唯一的前端改动是 plan2 里监控页筛选器改读接口，不属于页面开发，按 skill 规则不出 prototype.html）
- **目录**：`docs/requirements/agent-scenario-declaration/`
- **与 plan2 的关系**：本计划是两步中的第一步，**不设用户验收**；结束后仓库必须全绿、可单提交回退，plan2 直接在其上继续。

> **不设中间验收的含义**：本计划不产出面向用户的新能力，只把「行为不变的地基」和「能提前暴露错误的测试」铺好。plan1 结束时允许存在 2 个已知缺陷（`ROLEPLAY` / `INTERVIEWER` 的动作预算），它们被测试显式登记为 known gap，由 plan2 修复。

---

## 1. 问题陈述

新增一个 Agent 场景，今天要在 3 个既有 Java 文件里登记、在 2 处引擎里手写规则，共约 9 处改动落 8 个文件；更麻烦的是 9 类典型漏改里只有 1 类会在启动期报错，其余要么跑完整个循环才炸（`answerPolicy`、`qualityPolicy`），要么永不报错（上下文约束、planner 规则、评测 smoke 与真实 Profile 不一致）。

同时，承载面有三个既有缺陷会让「新增场景」的收益失真：

1. 评测 harness 用 JSON 自建 Profile（`EvalHarness.java:71-79`，answerPolicy 固定 `"direct"`），「8 场景各有 smoke」不能证明真实装配可用。
2. `outputType` / `memoryPolicy` / `contextPolicy` 三个字段没有任何运行时消费者，却在 12 参 record 里以「开关」的姿态出现。
3. 7 个工具型 Action 把自己的场景写死（如 `FileActionHandler.java:44` 传 `AgentScenarioId.MAIN_CHAT`），任何场景复用这些动作都会借用 MAIN_CHAT 的工具白名单——新增场景一复用动作就越权或错权。

**成功判据**：plan1 结束时，`mvnw test` 全绿；8 个既有场景的 Profile 字段、上下文文本、planner 规则、25 条评测基线**逐字不变**；启动期对 8 个场景执行 8 类引用校验且 0 违规；「真实 Profile 装配冒烟」能跑通 6 个场景，并把 2 个不可用场景登记为显式 known gap。

---

## 2. 范围

**覆盖**

| 文件 / 模块 | 动作 |
|---|---|
| `agent/api/AgentScenarioProfile.java` | 加 3 个字段（`systemConstraint` / `plannerGuidance` / `finalOutputLimit`）+ 8 参/12 参兼容构造器 + Builder；3 个旧字段标 `@Deprecated` |
| `agent/runtime/ScenarioPlanRules.java` | 新建：把 `StructuredDecisionEngine` 里的 PAPER 规则渲染抽成纯函数，支持「Profile 字段优先、旧逻辑回落」 |
| `agent/runtime/StructuredDecisionEngine.java` | 改：`paperRules()` 与 finish 长度上限改读 `ScenarioPlanRules`；模板与文案一字不改 |
| `agent/context/ScenarioContextFactory.java` | 改：`render` 优先读 `profile.systemConstraint()`，为空时回落现有 `EnumMap` |
| `agent/runtime/AgentProfileConsistencyChecker.java` | 改：校验从 3 类补到 8 类（见步骤 2） |
| `agent/runtime/AnswerPolicyRegistry.java` | 改：加 `contains(String)` |
| `agent/quality/AgentQualityPolicyRegistry.java` | 改：加 `contains(String)` |
| `agent/runtime/WorkflowRunner.java` | 改：加 `supports(String)` |
| `agent/api/AgentScenarioDeclaration.java` | 新建：`profile()` + `smokeCaseId()` 两个方法的接口（plan2 的单一写点，plan1 无实现类） |
| `agent/runtime/ScenarioProfileRegistry.java` | 改：加一个收集 `List<AgentScenarioDeclaration>` 的 `@Autowired` 构造器；plan1 该列表为空，行为不变 |
| `agent/action/FileActionHandler.java`、`SearchActionHandler.java`、`ShellActionHandler.java`、`PaperResearchActionHandler.java`、`PaperWarehouseAnalyzeActionHandler.java`、`PaperTradeEvaluateActionHandler.java`、`apps/papertrade/agent/action/PaperTraderActionHandler.java` | 改：把写死的 `AgentScenarioId.XXX` 换成 `request.context().scenarioId()` |
| `agent/runtime/ScenarioFieldUsage.java`、`agent/runtime/ScenarioFieldAudit.java` | 新建：声明「哪些字段有用、哪些是已登记未接线」，启动打印一行审计 |
| `src/test/java/com/mychat/agent/eval/RealScenarioProfiles.java` | 新建：测试内按枚举取真实 Profile |
| `src/test/java/com/mychat/agent/eval/ScenarioAssemblySmokeTest.java` | 新建：真实 Profile + 桩动作跑通装配冒烟，登记 known gap |
| `src/test/java/com/mychat/agent/api/ScenarioProfileContractTest.java` | 新建：8 个 Profile 的旧字段逐字快照 |
| `src/test/java/com/mychat/agent/runtime/AgentProfileConsistencyTest.java` | 新建：8 类校验正向 + 5 个反向 |
| `src/test/java/com/mychat/agent/runtime/ScenarioPlanDataGoldenTest.java` | 新建：guidance / context / limit 三类黄金数据 |
| `src/test/java/com/mychat/agent/runtime/AgentRegistryTest.java` | 改：3 处 `new AgentProfileConsistencyChecker(...)` 补 mock 依赖 |
| `src/test/resources/agent-scenario-golden/*.txt` | 新建：8 个场景的 guidance 与 context 渲染快照 |
| `src/test/resources/agent-eval/README.md` | 改：写清「机制评测用 JSON Profile / 装配冒烟用真实 Profile」的分工 |
| `docs/Agent Runtime运维与Profile规范.md` | 改：补 plan1 新增字段与 8 类校验；把「新增场景 3 步」标注为 plan2 生效 |

**明确不做**

- 不动 `AgentLoop` 的循环语义、预算语义、失败码、审批与 checkpoint 恢复路径。
- 不迁 8 个场景到声明类，不删 `AgentRuntimeConfiguration` 的 8 个 Profile bean / 7 个 AnswerPolicy bean，不删 `ScenarioContextFactory` 的 `EnumMap`（全部留给 plan2）。
- 不让 `systemConstraint` / `plannerGuidance` / `finalOutputLimit` 在 plan1 生效出任何行为差异：8 个既有 Profile 这三个字段保持空/0，走旧逻辑。
- 不删除 `outputType` / `memoryPolicy` / `contextPolicy`，也不接通它们；只标 `@Deprecated` + 审计。
- 不改评测的 25 条既有用例与 `baseline.json`。
- 不改 `paper` 业务侧（`PaperAgentRuntimeAdapter`、salvage、软成功、`PaperTradeCompletionPolicy`）。
- 不改表结构，不新增依赖（`spring-boot-starter-test` 已在 `pom.xml:142`，无需新增）。

---

## 3. 实施步骤

> 顺序即依赖顺序。每步完成后跑 `.\mvnw.cmd test`；任何一步红，先修到绿再进下一步。

### 步骤 0：基线确认（0.25 人天）

- **做什么**：在干净工作树跑一次全量测试与评测基线，记录结果与 `baseline.json` 的 SHA-256；确认 25 条用例当前全绿。
- **涉及文件**：无。
- **完成判据**：`.\mvnw.cmd test` 退出码 0；`.\mvnw.cmd -Dtest=AgentEvalBaselineTest test` 绿；把基线哈希记进提交说明。

### 步骤 1：Profile 契约扩展 + 双源消费（1.0 人天）

- **做什么**
  1. `AgentScenarioProfile` 追加 3 个 record 组件：`String systemConstraint`、`String plannerGuidance`、`int finalOutputLimit`；compact 构造器把 null 归一为空串、负数归一为 0。
  2. 保留 8 参与 12 参构造器（委托到 15 参 canonical），保证 23 个既有 `new AgentScenarioProfile(...)` 调用点零改动；新增 `Builder`（只强制 `scenarioId`，其余有默认值）。
  3. 新建 `ScenarioPlanRules`：`static String guidance(AgentScenarioProfile p)` 与 `static int finalOutputLimit(AgentScenarioProfile p)`。前者字段非空则返回字段，否则原样调用从 `StructuredDecisionEngine` 搬来的旧 PAPER 渲染逻辑；后者字段 >0 则返回字段，否则 PAPER 四场景返回 200、其余返回 0（表示不限）。
  4. `StructuredDecisionEngine.paperRules()` 改为 `ScenarioPlanRules.guidance(profile)`；`validate()` 的 finish 长度判断改为 `limit > 0 && output.length() > limit`。模板、动作名映射、200 字上限一字不改。
  5. `ScenarioContextFactory.render` 的【系统约束】改为：`profile.systemConstraint()` 非空用它，否则 `policies.getOrDefault(...)` 原逻辑。
- **涉及文件**：`agent/api/AgentScenarioProfile.java`、`agent/runtime/ScenarioPlanRules.java`（新）、`agent/runtime/StructuredDecisionEngine.java`、`agent/context/ScenarioContextFactory.java`。
- **完成判据**：`mvnw test` 绿；`ScenarioProfileContractTest` 断言 8 个 Profile 的旧 12 字段逐字等于当前值、新字段为空串/0；`AgentEvalBaselineTest` 零 diff。

### 步骤 2：启动期校验 3 类 → 8 类（1.5 人天）

- **做什么**
  1. `AnswerPolicyRegistry` / `AgentQualityPolicyRegistry` 各加 `boolean contains(String id)`；`WorkflowRunner` 加 `boolean supports(String strategyId)`。
  2. `AgentProfileConsistencyChecker` 改为 7 参构造（新增 3 个注册表），依次校验：
     - A1 每个 `AgentScenarioId` 都有 Profile（枚举全覆盖）；
     - A2 `allowedActions` 非空且全部已注册；
     - A3 动作声明的 `toolGroups` 全部在 `ToolCatalog`；
     - A4 `allowedTools` 全部在 `ToolCatalog`；
     - A5 `answerPolicy` 可解析；
     - A6 `qualityPolicy` 可解析；
     - A7 `workflowStrategy` 可解析；
     - A8 `ask-tools` 全部在 `ToolCatalog`（保留原逻辑）。
  3. 错误信息统一带场景 id 与字段名，例如 `场景 PAPER_TRADER 的 allowedTools 引用未登记工具组 paper-trade-exe`。
  4. 更新 `AgentRegistryTest` 的 3 处构造调用，用 Mockito mock 三个注册表并 `when(...).thenReturn(true)`。
- **涉及文件**：`agent/runtime/AgentProfileConsistencyChecker.java`、`agent/runtime/AnswerPolicyRegistry.java`、`agent/quality/AgentQualityPolicyRegistry.java`、`agent/runtime/WorkflowRunner.java`、`src/test/java/com/mychat/agent/runtime/AgentRegistryTest.java`、`src/test/java/com/mychat/agent/runtime/AgentProfileConsistencyTest.java`（新）。
- **完成判据**：用 `new AgentRuntimeConfiguration()` 的 8 个 Profile + 真实 AnswerPolicy/QualityPolicy 注册表构造 checker 不抛异常；5 个反向用例（漏注册枚举、`allowedTools` 写错、`answerPolicy` 写错、`qualityPolicy` 写错、`workflowStrategy` 写错）各自抛 `IllegalStateException` 且消息含场景 id。

> 启动期验证方式：本仓库没有 `@SpringBootTest`（全仓 0 处），所以必须在验收单里保留一次 `.\mvnw.cmd spring-boot:run` 手工启动；测试只做「同一段检查逻辑」的单测。

### 步骤 3：动作按请求场景取 Profile（0.5 人天）

- **做什么**：7 个工具型 handler 把写死的场景常量改为 `request.context().scenarioId()`；同时把类注释里点名 `MAIN_CHAT` 的字样改为「按请求场景受限执行」，否则收口 grep 会命中注释。现有 8 个场景的 `request.context().scenarioId()` 与各自写死的值一致，因此行为逐字不变；新场景复用动作时会拿到自己的 Profile，而不是 MAIN_CHAT 的。
- **涉及文件**：`agent/action/FileActionHandler.java:44`、`SearchActionHandler.java:44`、`ShellActionHandler.java:46`、`PaperResearchActionHandler.java:54`、`PaperWarehouseAnalyzeActionHandler.java:52`、`PaperTradeEvaluateActionHandler.java:54`、`apps/papertrade/agent/action/PaperTraderActionHandler.java:89`。
- **完成判据**：新增 `ActionScenarioBindingTest`，用 mock 的 `ProfileToolCapability` 捕获 `execute` 第一参，断言等于 `request.context().scenarioId()`；现有 papertrade 相关测试全绿。

### 步骤 4：评测装配冒烟（1.0 人天）

- **做什么**
  1. 新建 `RealScenarioProfiles`：按 `AgentScenarioId` 调 `new AgentRuntimeConfiguration()` 的对应方法取真实 Profile；遇到未覆盖的枚举直接抛错。
  2. 新建 `ScenarioAssemblySmokeTest`：对 8 个场景各跑一次真实 `AgentLoop` + 真实 `StructuredDecisionEngine` + 桩模型/桩动作：
     - 桩动作覆盖 `profile.allowedActions()`；
     - 第 1 轮决策调第一个允许动作，第 2 轮 `finish=true`；
     - AnswerPolicyRegistry 按 Profile 的 id 注册（`MainChatAnswerPolicy` / `DirectAnswerPolicy` / `ObservationAnswerPolicy` / `PaperBatchAnswerPolicy`）；
     - 完成契约与输出契约注册表传空（本测试只验证 Profile/预算/白名单能否跑通，不验证业务契约）。
  3. 断言：6 个场景 `SUCCEEDED`（1 个动作 step + 1 次 finish 决策）；`ROLEPLAY` 与 `INTERVIEWER` 当前为 `BUDGET_EXHAUSTED` / `TOOL_BUDGET`，写入 `KNOWN_GAPS` 常量并在测试名与注释里写明原因（`maxToolCalls=0`，动作后必然超预算）。
  4. 更新 `agent-eval/README.md`：机制评测（JSON Profile，用于构造失败场景）与装配冒烟（真实 Profile）分工写清。
- **涉及文件**：`src/test/java/com/mychat/agent/eval/RealScenarioProfiles.java`（新）、`ScenarioAssemblySmokeTest.java`（新）、`src/test/resources/agent-eval/README.md`。
- **完成判据**：测试绿，报告里能看到 6 成功 + 2 known gap；把 `KNOWN_GAPS` 改成空集会让测试红——这是 plan2 收口的开关。

> 这一步同时是「评测不再只是第二份真相」的证据：它第一次用生产 Profile 跑真实循环。若实测发现 `ROLEPLAY` / `INTERVIEWER` 并未超预算（与静态推导不符），删除对应 known gap 并在交付说明里更正，不影响后续步骤。

### 步骤 5：装饰字段弃用 + 审计（0.5 人天）

- **做什么**
  1. `outputType` / `memoryPolicy` / `contextPolicy` 的访问器加 `@Deprecated`，Javadoc 写明「当前无运行时消费者，字段值只进 checkpoint/prompt 标签」。
  2. 新建 `ScenarioFieldUsage`：显式列出 `USED_FIELDS` 与 `DECLARED_UNUSED_FIELDS`，提供 `audit()` 返回两者的对称差。
  3. 新建 `ScenarioFieldAudit`（`@Component`，构造期执行）：用 `AgentScenarioProfile.class.getRecordComponents()` 校验「组件集合 == USED ∪ UNUSED」，不一致直接启动失败；一致则打印一行 `scenario profile fields: 12 used, 3 declared-unused [outputType, memoryPolicy, contextPolicy]`。
  4. 新增 `ScenarioFieldUsageTest`：断言三个未接线字段都有 `@Deprecated`，且没有新的 record 组件落在两个清单之外。
- **涉及文件**：`agent/api/AgentScenarioProfile.java`、`agent/runtime/ScenarioFieldUsage.java`（新）、`agent/runtime/ScenarioFieldAudit.java`（新）、`src/test/java/com/mychat/agent/runtime/ScenarioFieldUsageTest.java`（新）。
- **完成判据**：测试绿；启动日志出现上述一行；故意加一个无消费者的新字段会让测试与启动同时失败。

### 步骤 6：黄金数据快照（0.5 人天）

- **做什么**：对 8 个 Profile 各生成三份快照并逐字断言：
  1. `ScenarioPlanRules.guidance(profile)`；
  2. `new ScenarioContextFactory().render(profile, "GOAL", "", Map.of())`；
  3. `ScenarioPlanRules.finalOutputLimit(profile)`（可内联断言，不必落文件）。
  快照文件放 `src/test/resources/agent-scenario-golden/{scenario}.guidance.txt` 与 `{scenario}.context.txt`。
- **涉及文件**：`src/test/java/com/mychat/agent/runtime/ScenarioPlanDataGoldenTest.java`（新）、`src/test/resources/agent-scenario-golden/*.txt`（新）。
- **完成判据**：8×2 份快照稳定；`mvnw test` 绿；后续 plan2 搬迁时这些文件一个字节都不许变。

### 步骤 7：文档与收尾（0.5 人天）

- **做什么**：更新 `docs/Agent Runtime运维与Profile规范.md`：补新字段、8 类校验、known gap；把「新增场景三步」标注为「plan2 完成后生效」；在 `docs/requirements/agent-scenario-declaration/` 下保留 plan1/plan2 与需求文档的互相引用。
- **涉及文件**：`docs/Agent Runtime运维与Profile规范.md`、`my-chat-server/src/test/resources/agent-eval/README.md`。
- **完成判据**：文档里的类名、字段名、命令与实际代码一致；没有「已实现」但代码里不存在的描述。

**合计约 6.25 人天**（含 0.25 缓冲则 6.5）。按单人节奏约 1 周。

---

## 4. 验收标准

| # | 验收标准（给定…当…则…） | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定 plan1 完成，当跑 `.\mvnw.cmd test`，则全绿且 25 条评测 baseline 零 diff | `git diff --exit-code -- src/test/resources/agent-eval/baseline.json` | 0–6 |
| 2 | 给定 8 个既有 Profile，当跑 `ScenarioProfileContractTest`，则旧 12 字段逐字不变、新 3 字段为空/0 | `-Dtest=ScenarioProfileContractTest` | 1 |
| 3 | 给定 plan1 完成，当启动应用，则 8 个场景通过 8 类引用校验、无异常 | `.\mvnw.cmd spring-boot:run`，日志无 `IllegalStateException` | 2 |
| 4 | 给定任一策略 id 拼错，当构造 checker，则抛错且消息含场景 id 与字段名 | `-Dtest=AgentProfileConsistencyTest` 的 5 个反向用例 | 2 |
| 5 | 给定新场景复用 `file`/`search`，当执行动作，则 `ProfileToolCapability.execute` 收到的是请求场景而非 `MAIN_CHAT` | `-Dtest=ActionScenarioBindingTest` | 3 |
| 6 | 给定 8 个真实 Profile，当跑装配冒烟，则 6 个 `SUCCEEDED`、2 个按 known gap 断言 `BUDGET_EXHAUSTED` | `-Dtest=ScenarioAssemblySmokeTest` | 4 |
| 7 | 给定 plan1 完成，当启动应用，则日志出现 `scenario profile fields: 12 used, 3 declared-unused` | 启动日志 | 5 |
| 8 | 给定 plan1 完成，当跑黄金数据测试，则 16 份快照逐字相等 | `-Dtest=ScenarioPlanDataGoldenTest` | 6 |

> plan1 不设用户验收；以上 8 条是工程完成判据，全部满足即可进入 plan2。

---

## 5. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险：Profile 加字段后 23 个调用点编译失败 | record 组件变化会改 canonical 构造器签名 | 保留 8 参/12 参重载并优先验证编译；`ScenarioProfileContractTest` 兜底 |
| 风险：抽 `ScenarioPlanRules` 时改了文案/空行 | 真模型对 prompt 敏感，桩模型测不出 | 黄金快照逐字比对；搬迁时整段字符串复制，不重写 |
| 风险：8 类校验误伤现有场景导致启动失败 | 现有 8 个 Profile 的 `allowedTools`/策略 id 若有一处漂移就会炸 | 已逐个核对 15 个工具组、9 个 answerPolicy id、4 个 qualityPolicy id、2 个 workflowStrategy；先跑单测再启动 |
| 风险：动作场景绑定改动影响 papertrade | 7 个 handler 都是生产路径 | 现有场景 `request.context().scenarioId()` 与写死值一致，行为等价；papertrade 单测全跑 |
| 风险：装配冒烟暴露的 known gap 被误当成新 bug | `ROLEPLAY`/`INTERVIEWER` 无生产调用方 | 测试内显式命名 `KNOWN_GAPS` 并在 `docs` 记录，由 plan2 修复后清空 |
| 风险：没有 `@SpringBootTest`，启动校验在 CI 里不执行 | 全仓 0 处 `@SpringBootTest` | 验收单保留手工 `spring-boot:run`；单测覆盖同一段检查逻辑 |
| 依赖 | 无新增依赖、无 Flyway 迁移、无外部服务 | — |
| 未验证 | `ROLEPLAY`/`INTERVIEWER` 的预算缺陷是静态推导，未真跑 | 步骤 4 的测试即验证；若结论相反则更正 known gap |

---

## 6. 交付物

- [ ] `AgentScenarioProfile` 15 组件契约 + 兼容构造器 + Builder
- [ ] `ScenarioPlanRules`、`ScenarioFieldUsage`、`ScenarioFieldAudit`、`AgentScenarioDeclaration`
- [ ] `AgentProfileConsistencyChecker` 8 类校验 + 3 个注册表 `contains/supports`
- [ ] 7 个 handler 改为按请求场景取 Profile
- [ ] `ScenarioProfileContractTest`、`AgentProfileConsistencyTest`、`ActionScenarioBindingTest`、`ScenarioAssemblySmokeTest`、`ScenarioFieldUsageTest`、`ScenarioPlanDataGoldenTest`
- [ ] `agent-scenario-golden/*.txt` 16 份快照
- [ ] `AgentRegistryTest` 适配、`agent-eval/README.md` 更新、Profile 规范文档更新
- [ ] `requirements.html` 已同步（与 plan2 共用一份）
