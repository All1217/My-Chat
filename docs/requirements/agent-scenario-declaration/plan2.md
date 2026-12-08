# Plan 2：场景声明化、硬收口与新场景验证

- **类别**：业务调整
- **分类判据**：同 plan1——能力已存在，改的是场景的声明方式与校验/评测方式，并顺带修复 plan1 登记的 known gap。
- **状态**：可执行
- **关联需求文档**：`requirements.html`
- **关联原型**：无（唯一前端改动是监控页筛选器改读接口，不属于页面开发）
- **目录**：`docs/requirements/agent-scenario-declaration/`
- **前置**：plan1 全部完成且仓库全绿。**不设中间验收**，plan2 做完后由用户长期试用验收。

---

## 1. 问题陈述

plan1 铺好了地基：Profile 有三个可承载场景知识的字段、启动期能拦 8 类引用错误、评测有真实 Profile 的装配冒烟、动作不再写死场景。但场景知识仍然散在 3 个地方：

- 8 个 Profile 以 12 个位置参数写在 `AgentRuntimeConfiguration.java:21-171`；
- 7 条系统约束写在 `ScenarioContextFactory` 的 `EnumMap` 字面量里；
- 4 个 PAPER 场景的 planner 规则写在 `StructuredDecisionEngine.paperRules()` 的条件分支里（`validate()` 里还有第二份 4 连判）。

新增第 9 个场景仍要改 3 个既有 Java 文件，第 10 个也没有递减。plan2 要把「一个场景 = 一个声明文件」落成事实，并删掉旧路径，让「新增场景」只剩：枚举 +1 行、写 1 个声明、加 1 条 smoke。

**成功判据**：8 个既有场景的 16 份黄金快照逐字不变、25 条评测基线只允许新增行；新增第 10 个场景的提交只包含 1 个声明文件 + 1 条 smoke + 1 行枚举；旧路径 grep 为空；启动日志显示 10 个声明、8 类校验、0 违规。

---

## 2. 范围

**覆盖**

| 文件 / 模块 | 动作 |
|---|---|
| `agent/api/AgentScenarioDeclaration.java` | 改：加 `default Optional<AnswerPolicy> additionalAnswerPolicy()` |
| `agent/scenario/*.java` | 新建 10 个声明类：`MainChatScenario`、`RoleplayScenario`、`MarketAnalysisScenario`、`InterviewerScenario`、`PaperResearchScenario`、`PaperTraderScenario`、`PaperWarehouseAnalystScenario`、`PaperTradeEvaluatorScenario`、`WorkspaceAuditScenario`、`ContractReviewScenario` |
| `agent/runtime/ScenarioProfileRegistry.java` | 改：单一入口收 `List<AgentScenarioDeclaration>`；保留接收 `List<AgentScenarioProfile>` 的测试构造器 |
| `agent/runtime/AnswerPolicyRegistry.java` | 改：合并声明提供的附加策略；保留单参测试构造器 |
| `agent/runtime/AgentRuntimeConfiguration.java` | 改：删 8 个 Profile bean 与 7 个 AnswerPolicy bean，只留 4 个 QualityPolicy bean |
| `agent/context/ScenarioContextFactory.java` | 改：删 `EnumMap`，约束只读 `profile.systemConstraint()`，空则用默认句 |
| `agent/runtime/ScenarioPlanRules.java` | 改：删旧 PAPER 条件分支，guidance/limit 只读 Profile 字段 |
| `agent/runtime/StructuredDecisionEngine.java` | 改：确认 `validate()` 的 finish 长度已无第二份 4 连判；删残留常量 |
| `agent/runtime/AgentProfileConsistencyChecker.java` | 改：枚举覆盖改为对声明集校验；错误信息带声明类名 |
| `agent/api/AgentScenarioId.java` | 改：加 `WORKSPACE_AUDIT`、`CONTRACT_REVIEW` 两个值 |
| `agent/controller/AgentRuntimeController.java` | 改：新增 `GET /ai/agent/scenarios`（只读） |
| `my-chat-vue3/src/views/settings/components/AgentMonitorView.vue:134-143` | 改：`scenarioOptions` 改为从新接口拉取，失败回落静态列表 |
| `my-chat-vue3/src/api/agentMonitor.ts`、`src/types/agentMonitor.ts` | 改：新增 `listScenarios()` 与 `AgentScenarioOption` 类型 |
| `src/test/java/com/mychat/agent/runtime/AgentProfileIsolationTest.java` | 改：从声明读 Profile，断言内容逐字不变 |
| `src/test/java/com/mychat/agent/api/ScenarioProfileContractTest.java`、`src/test/java/com/mychat/agent/runtime/AgentProfileConsistencyTest.java` | 改：契约测试改为「前 12 字段不变 + 新字段等于声明值」；一致性测试正向用例改用声明集 |
| `src/test/java/com/mychat/agent/eval/RealScenarioProfiles.java` | 改：从声明读 Profile，不再依赖 `AgentRuntimeConfiguration` 的 bean 方法 |
| `src/test/java/com/mychat/agent/eval/ScenarioAssemblySmokeTest.java` | 改：`KNOWN_GAPS` 清空，断言 10 个场景全部 `SUCCEEDED` |
| `src/test/java/com/mychat/agent/scenario/ScenarioDeclarationCoverageTest.java` | 新建：枚举 ↔ 声明 ↔ smoke 用例三向齐全 |
| `src/test/java/com/mychat/agent/scenario/ScenarioDeclarationContractTest.java` | 新建：10 个声明产出的 Profile 与 plan1 的 16 份黄金快照逐字一致 |
| `src/test/resources/agent-eval/cases/*.json` + `baseline.json` | 改：新增 2 条 smoke；baseline 只允许新增行 |
| `docs/场景接入指引.md` | 新建：三步接入清单与反例 |
| `docs/Agent Runtime运维与Profile规范.md`、`src/test/resources/agent-eval/README.md` | 改：场景表、校验说明、评测分工 |
| `docs/requirements/agent-scenario-declaration/试用验收清单.md` | 新建：长期试用的观察项与回滚开关 |

**明确不做**

- 不做完整的 `ActionBinding`（动作与场景的显式绑定、可见工具编译期求交）——那是 plan1 步骤 3 的轻量修复之外的下一阶段，单独评估。
- 不把 `AgentScenarioId` 换成 String；不动 `agent_run.scenario`、checkpoint 的 `valueOf` 恢复路径、指标 tag、评测 JSON 的 `scenario` 字段。
- 不改 `AgentLoop` 的预算语义（`maxToolCalls` 仍按动作步数计数）；只修正 `ROLEPLAY` / `INTERVIEWER` 两个场景的配置值。
- 不接通也不删除 `outputType` / `memoryPolicy` / `contextPolicy`；保持 `@Deprecated` + 审计。
- 不统一 `MainChatContextAssembler` 与 `ScenarioContextFactory` 两条上下文路径；不给其余 7 个场景接槽位预算。
- 不改 papertrade 业务侧（`PaperAgentRuntimeAdapter`、salvage、软成功、业务完成契约）。
- 不新增依赖、不新增 Flyway 迁移（`agent_run.scenario` 是 `VARCHAR(64)`，新枚举值不需要 DDL）。

---

## 3. 实施步骤

### 步骤 0：基线确认（0.25 人天）

- **做什么**：确认 plan1 的 8 条工程判据全满足；记录 `baseline.json` 与 16 份黄金快照的哈希。
- **完成判据**：`mvnw test` 绿、baseline 零 diff、黄金快照零 diff。

### 步骤 1：声明模型 + 8 个声明类 + 删旧装配（2.5 人天）

- **做什么**
  1. `AgentScenarioDeclaration` 增加 `default Optional<AnswerPolicy> additionalAnswerPolicy() { return Optional.empty(); }`；`smokeCaseId()` 保留。**默认不提供策略**，避免与 `@Component` 的 `MainChatAnswerPolicy`（`main-chat`）/ `DirectAnswerPolicy`（`direct`）撞 id；需要具名策略的声明自己覆写。
  2. 新建 8 个声明类（放 `agent/scenario/`），每个只做三件事：用 `AgentScenarioProfile.builder(...)` 产出 Profile；把 plan1 黄金快照里的 `systemConstraint` / `plannerGuidance` / `finalOutputLimit` **逐字复制**进来；覆写 `smokeCaseId()`。PAPER 四场景的 guidance 整段复制，不重写模板；`ROLEPLAY` / `MARKET_ANALYSIS` / `INTERVIEWER` / `PAPER_WAREHOUSE_ANALYST` / `PAPER_TRADE_EVALUATOR` 覆写 `additionalAnswerPolicy()` 返回 `ObservationAnswerPolicy`，`PAPER_RESEARCH` / `PAPER_TRADER` 返回 `PaperBatchAnswerPolicy`；`MAIN_CHAT` 不覆写（复用 `@Component` 的 `MainChatAnswerPolicy`）。
  3. `ScenarioProfileRegistry` 改为单一 `@Autowired` 构造器收 `List<AgentScenarioDeclaration>`，用 `putIfAbsent` 拒绝重复；保留一个接收 `List<AgentScenarioProfile>` 的测试构造器（内部包装成匿名声明，供既有单测使用）。
  4. `AnswerPolicyRegistry` 增加接收 `List<AnswerPolicy>` + `List<AgentScenarioDeclaration>` 的 `@Autowired` 构造器，把声明提供的附加策略并入；重复 id 直接抛错。保留单参构造器给测试。
  5. 删除 `AgentRuntimeConfiguration` 的 8 个 Profile bean 与 7 个 AnswerPolicy bean（保留 4 个 QualityPolicy bean）；删除 `ScenarioContextFactory` 的 `EnumMap`，`render` 的【系统约束】改为 `profile.systemConstraint()` 非空用它、否则 `"遵守 Profile 白名单。"`；删除 `ScenarioPlanRules` 的旧条件分支与 `paperRules()` 残留。
  6. `AgentProfileIsolationTest`、`RealScenarioProfiles`、`ScenarioProfileContractTest`、`AgentProfileConsistencyTest` 改为从声明读 Profile：隔离断言逐字不变；契约测试改为「前 12 字段不变 + 新字段等于声明值」；一致性测试的正向用例改用声明集。
- **涉及文件**：`agent/api/AgentScenarioDeclaration.java`、`agent/scenario/*.java`（8 个新）、`agent/runtime/ScenarioProfileRegistry.java`、`agent/runtime/AnswerPolicyRegistry.java`、`agent/runtime/AgentRuntimeConfiguration.java`、`agent/context/ScenarioContextFactory.java`、`agent/runtime/ScenarioPlanRules.java`、`agent/runtime/StructuredDecisionEngine.java`、上述 4 个测试类。
- **完成判据**：`ScenarioPlanDataGoldenTest` 16 份快照逐字不变；`AgentEvalBaselineTest` 零 diff；`mvnw spring-boot:run` 启动成功；`git grep "new AgentScenarioProfile(" -- src/main` 只命中声明类与 Builder。

> 迁移安全网：本步一次提交完成「加声明 + 删 bean」，靠 golden + baseline + 启动冒烟兜底；失败则整体 `git revert`，不存在半迁移状态。

### 步骤 2：新场景 9/10 + 预算修复（1.5 人天）

- **做什么**
  1. `AgentScenarioId` 加 `WORKSPACE_AUDIT`、`CONTRACT_REVIEW`。
  2. `WorkspaceAuditScenario`：`allowedActions={general, file}`、`allowedTools={file}`、`maxSteps=3`、`maxToolCalls=2`、`answerPolicy="direct"`、`qualityPolicy="none"`、`systemConstraint="只读审计工作区；禁止写入、删除或执行命令。"`。复用 `FileActionHandler`（plan1 已改为按请求场景取 Profile），不新建 handler。
  3. `ContractReviewScenario`：`allowedActions={general}`、`allowedTools={}`、`maxSteps=3`、`maxToolCalls=2`、`answerPolicy="direct"`、`systemConstraint="逐条对照合同条款给出风险等级与修改建议；不得编造未提供的条款。"`。**只写声明，不新建 handler**——这是「第 10 个场景边际成本」的直接证据。
  4. 修 `ROLEPLAY` 的 `maxToolCalls` 0→1、`INTERVIEWER` 0→4；在 `docs/场景接入指引.md` 建 `KNOWN_DIVERGENCE` 表，写明旧值/新值/原因/影响（两者均无生产调用方）。
  5. `ScenarioAssemblySmokeTest` 的 `KNOWN_GAPS` 清空，断言 10 个场景全部 `SUCCEEDED`。
  6. 新增 2 条 eval smoke（`workspace-audit-smoke-001.json`、`contract-review-smoke-001.json`），重新生成 baseline；`diff` 只允许新增 2 行。
  7. **分两个提交，保证「第 10 个场景」的 diff 可度量**：
     - 提交 2a：`WORKSPACE_AUDIT` 声明 + 枚举 + smoke + `ROLEPLAY`/`INTERVIEWER` 预算修复 + `KNOWN_DIVERGENCE`；
     - 提交 2b：`CONTRACT_REVIEW` 声明 + smoke + 枚举 1 行（不接受任何其他文件改动）。
     验收时对 2b 跑 `git show --stat`，它必须只含 3 个文件。
- **涉及文件**：`agent/api/AgentScenarioId.java`、`agent/scenario/WorkspaceAuditScenario.java`（新）、`agent/scenario/ContractReviewScenario.java`（新）、`agent/scenario/RoleplayScenario.java`、`agent/scenario/InterviewerScenario.java`、`ScenarioAssemblySmokeTest.java`、`cases/*.json`（2 个新）、`baseline.json`、`docs/场景接入指引.md`。
- **完成判据**：装配冒烟 10/10 成功；`git show --stat` 中 `ContractReviewScenario` 的提交只含 1 个声明 + 1 条 smoke + 1 行枚举（可用 `git diff --stat` 复核）；`mvnw test` 绿。

### 步骤 3：硬收口与闸门（1.0 人天）

- **做什么**
  1. 新增 `ScenarioDeclarationCoverageTest`：每个枚举值有且仅有一个声明；`smokeCaseId()` 非空且对应 `cases/*.json` 存在；case 的 `scenario` 与声明一致；声明产出的 `scenarioId` 与枚举一致。
  2. 新增 `ScenarioDeclarationContractTest`：10 个声明产出的 Profile 与 plan1 的黄金数据逐字一致（guidance / context / limit）。
  3. 收口 grep 门（写进验收单）：
     - `git grep "new AgentScenarioProfile(" -- my-chat-server/src/main` 只允许出现在 `agent/scenario/` 与 `AgentScenarioProfile.Builder`；
     - `git grep "paperRules\|legacyPaperRules\|PAPER_FINAL_OUTPUT_MAX" -- my-chat-server/src/main` 为空；
     - `git grep "EnumMap<AgentScenarioId" -- my-chat-server/src/main` 为空；
     - `git grep "AgentScenarioId.MAIN_CHAT" -- my-chat-server/src/main/java/com/mychat/agent/action my-chat-server/src/main/java/com/mychat/apps/papertrade/agent/action` 为空（plan1 步骤 3 的结果）。
  4. 启动日志改为一行：`scenario catalog: 10 declarations, 8 checks, 0 violations`。
- **涉及文件**：`agent/scenario/ScenarioDeclarationCoverageTest.java`（新）、`ScenarioDeclarationContractTest.java`（新）、`AgentProfileConsistencyChecker.java`、`ScenarioProfileRegistry.java`。
- **完成判据**：两个新测试绿；4 条 grep 门全部为空；启动日志一行正确。

### 步骤 4：只读端点 + 前端筛选器 + 文档（1.5 人天）

- **做什么**
  1. `GET /ai/agent/scenarios` 返回数组，每项：`id` / `version` / `allowedActions` / `allowedTools` / `maxSteps` / `maxToolCalls` / `answerPolicy` / `qualityPolicy` / `workflowStrategy` / `hasSystemConstraint` / `hasPlannerGuidance` / `smokeCaseId`。不返回约束与规则的正文，避免把内部 prompt 暴露到无鉴权端点。
  2. `AgentMonitorView.vue` 的 `scenarioOptions` 改为 `onMounted` 调新接口；失败时回落当前静态 8 项并加 2 个新场景。
  3. 新建 `docs/场景接入指引.md`：三步（枚举 +1 行 → 写 1 个声明 → 加 1 条 smoke）、`KNOWN_DIVERGENCE` 表、反例（"不要改引擎加 if"）。
  4. 更新 `docs/Agent Runtime运维与Profile规范.md`：场景表 10 行、声明模型、8 类校验、端点说明（仅本机/内网，无鉴权）。
  5. 更新 `agent-eval/README.md`：机制评测与装配冒烟分工、known gap 已清空。
- **涉及文件**：`controller/AgentRuntimeController.java`、`my-chat-vue3/src/views/settings/components/AgentMonitorView.vue`、`my-chat-vue3/src/api/agentMonitor.ts`、`my-chat-vue3/src/types/agentMonitor.ts`、`docs/场景接入指引.md`（新）、`docs/Agent Runtime运维与Profile规范.md`、`agent-eval/README.md`。
- **完成判据**：`curl http://localhost:8100/ai/agent/scenarios` 返回 10 行；`cd my-chat-vue3; npm run build` 通过；文档与代码一致。

### 步骤 5：全量回归 + 试用清单（1.0 人天）

- **做什么**
  1. `.\mvnw.cmd test`；`AgentEvalBaselineTest` 的 diff 只允许新增 2 行。
  2. 启动应用，确认日志 `10 declarations, 8 checks, 0 violations` 与端点 10 行。
  3. 手工触发 papertrade 五条定时工作流各一次（搜集员/交易员/票仓分析员/票仓清理/交易评估员；未配置的跳过并记录），核对 `agent_run.failure_code` 分布与改造前一致；`ROLEPLAY` / `INTERVIEWER` 无生产调用方，只做装配冒烟。
  4. 写 `试用验收清单.md`：试用期观察项（启动失败、`failure_code` 新增分布、`agent_run` 场景分布、token 中位数）、回滚方式（`git revert` plan2 两个提交；无 DB 变更）、异常上报口径。
- **涉及文件**：`docs/requirements/agent-scenario-declaration/试用验收清单.md`（新）。
- **完成判据**：全量测试绿；手工触发记录附在提交说明；试用清单可独立阅读执行。

**合计约 7.25 人天**（含缓冲约 8）。按单人节奏约 1.5–2 周。

---

## 4. 验收标准

| # | 验收标准（给定…当…则…） | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定 plan2 完成，当跑黄金数据测试，则 16 份快照与 plan1 逐字相同 | `-Dtest=ScenarioPlanDataGoldenTest` | 1 |
| 2 | 给定 25 条既有评测，当跑 baseline 闸门，则既有行零变化、只多 2 行 | `git diff -- src/test/resources/agent-eval/baseline.json` | 2 |
| 3 | 给定 10 个真实 Profile，当跑装配冒烟，则 10 个全部 `SUCCEEDED`、known gap 为空 | `-Dtest=ScenarioAssemblySmokeTest` | 2 |
| 4 | 给定新增 `ContractReviewScenario`（提交 2b），当看该提交 diff，则源码为 1 声明 + 1 smoke + 1 行枚举；另含 `baseline.json`（+1 记录）、`ScenarioDeclarations`（测试清单）、`ScenarioWiringSpringTest`（计数改为枚举派生） | `git show --stat <commit 2b>` | 2 |
| 5 | 给定旧路径已删，当跑 4 条收口 grep，则全部为空 | 见步骤 3 的 4 条命令 | 3 |
| 6 | 给定应用启动，当日志输出，则为 `10 declarations, 8 checks, 0 violations` | 启动日志 | 3 |
| 7 | 给定调用端点，当 `GET /ai/agent/scenarios`，则返回 10 行且字段齐全 | `curl` + 人工核对 | 4 |
| 8 | 给定 papertrade 五条工作流，当各触发一次，则 `failure_code` 分布与改造前一致（除 KNOWN_DIVERGENCE） | `agent_run` 查询 + 改造前快照对比 | 5 |
| 9 | 给定连续试用 2 周，当每周看板复盘，则无启动失败、无新增失败码类别、无场景错配 | 看板 + `agent_run` 按 scenario 分组 | 交付后 |

> 第 9 条是用户声明的最终验收方式：**长期试用**。前 8 条是工程完成判据，全部满足才交付试用。

---

## 5. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险：声明搬迁改了 prompt 一个字 | guidance / constraint 是长字符串，最容易手抖 | 黄金快照逐字比对；整段复制，不重写；`ScenarioDeclarationContractTest` 兜底 |
| 风险：删 8 个 Profile bean 后启动失败 | Spring 装配错误、AnswerPolicy 重复 id | 一次提交完成加声明与删 bean；先跑 `spring-boot:run` 再提交；失败整体 `git revert` |
| 风险：`AnswerPolicyRegistry` 双构造器被 Spring 选错 | 选到单参构造器会丢声明提供的策略 | 双参构造器标 `@Autowired`；启动期 A5 校验会在启动时失败而不是运行期 |
| 风险：新场景复用 `file` 越权 | 依赖 plan1 步骤 3 的修复；若 plan1 未做则该场景会借 MAIN_CHAT 白名单 | `ActionScenarioBindingTest` + 新场景 smoke 的 `forbiddenActions` 断言 |
| 风险：`ROLEPLAY` / `INTERVIEWER` 行为变化被当成回归 | `maxToolCalls` 0→1/4 是真实行为变更 | `KNOWN_DIVERGENCE` 表逐条签字；两者无生产调用方；装配冒烟显式断言 |
| 风险：端点无鉴权被暴露 | `/ai/agent` 现状即无鉴权 | 文档标注仅本机/内网；只读、不返回 prompt 正文；不新增写操作 |
| 风险：双轨长期化 | 本计划选择硬收口，不留开关 | 4 条 grep 门 + `ScenarioDeclarationCoverageTest`；收口后旧路径不存在 |
| 依赖 | 无新增依赖、无 Flyway、无外部服务；`spring-boot-starter-test` 已在 `pom.xml:142` | — |
| 未验证 | `ROLEPLAY`/`INTERVIEWER` 预算缺陷由 plan1 测试判定；若 plan1 实测未复现，则本计划删除对应修复与 KNOWN_DIVERGENCE | 以 plan1 测试结果为准 |

---

## 6. 交付物

- [ ] `AgentScenarioDeclaration` + 10 个声明类
- [ ] `ScenarioProfileRegistry` / `AnswerPolicyRegistry` 收口到声明
- [ ] 删除 8 个 Profile bean、7 个 AnswerPolicy bean、`EnumMap`、旧 planner 分支
- [ ] `WORKSPACE_AUDIT`、`CONTRACT_REVIEW` 两个新场景 + 2 条 smoke
- [ ] `ROLEPLAY` / `INTERVIEWER` 预算修复 + `KNOWN_DIVERGENCE` 文档
- [ ] `ScenarioDeclarationCoverageTest`、`ScenarioDeclarationContractTest`
- [ ] `GET /ai/agent/scenarios` + 监控页筛选器改造
- [ ] `docs/场景接入指引.md`、Profile 规范更新、试用验收清单
- [ ] `requirements.html` 已同步（与 plan1 共用一份）
