# 角色扮演下一步：已知缺陷修复 + 篇章化知识边界（两阶段）

- **类别**：阶段一 = BUG 修复；阶段二 = 新增功能
- **分类判据**：阶段一违背已约定的验收行为（角色扮演回合应正常完成、角色库“我的角色”不应混入内置模板）；阶段二现有系统没有“篇章/时间线”维度，按篇章限定 KB/世界书属于从 0 到 1 的知识边界能力。
- **状态**：可执行（用户已确认：阶段一选 C = 两个缺陷 + OB-002/003/004；阶段二选 A = 篇章标签 + 角色/会话当前篇章；交付选 A = 只做知识边界完整闭环 + 原型）
- **关联需求文档**：`requirements.html`
- **关联原型**：`prototype.html`（一次性验证物，不合并）
- **验证依据**：`r1-r3-test-report.html`（22 条用例、BUG-001/BUG-002、OB-001～OB-005；原始证据在 `temp/semi-auto-testing/evidence/`）
- **计划范围**：仅 R1–R3 之后的两阶段增量；不改 V1–V37，只新增 V38；不改主聊天与 RAG 核心算法。

## 1. 问题陈述

真实《Re:0》语料验收（A 方案：WEB 版第一章/第二章）发现：**（阶段一）** 角色扮演回合在 9 次真实调用中有 7 次以 `BUDGET_EXHAUSTED / TOOL_BUDGET` 降级收尾，回复被加上 `[未完成] 达到最大工具调用预算…` 前缀与系统尾注；角色库“我的角色”混入内置模板；另有世界书历史消息重复触发、知识库上传错误 HTTP 状态不一致、接地证据允许“chunk 存在但原句未命中”的三处口径问题。**（阶段二）** 角色第一、二章共用同一知识边界，Arc1 阶段的角色在回答 Arc2 问题时提前说出拉姆/雷姆与罗兹瓦尔宅邸（R2 评估自动标出“轻微越界知情”）。

**成功判据**

- 阶段一：连续 5 个真实角色扮演回合均 `SUCCEEDED`，回复不含 `[未完成]`、`达到最大工具调用预算`、`已记录 Run` 等系统尾注；`/characters` 的“我的角色”仅返回用户角色；世界书只由当前用户输入触发；知识库上传错误返回 HTTP 400 且前端显示服务端原文；带 `chunkId` 的接地证据若原句未命中则接地维度不通过并标 `UNVERIFIED_KNOWLEDGE_EVIDENCE`。
- 阶段二：`chapter010` 篇章的会话只生效 `arc IN (chapter010, ALL)` 的 KB 绑定与世界书；提问 Arc2 事实时 DB 不出现 `re0-chapter020.md` 的检索命中、不触发 Arc2 世界书；把会话篇章切到 `chapter020` 后同一问题能检索到第二章并触发 Arc2 世界书；旧的无篇章数据（默认 `ALL`）行为不变；R1/R2/R3 回归与构建通过。

## 2. 范围

**覆盖**

- 阶段一：BUG-001（角色扮演回合 TOOL_BUDGET 降级）、BUG-002（角色库模板重复）、OB-002（世界书扫描策略）、OB-003（知识库上传 HTTP 状态 + 前端错误消息）、OB-004（接地证据严格化）；对应单测、文档与真实回归。
- 阶段二：V38 迁移（角色当前篇章、会话篇章、KB 绑定篇章、世界书篇章）；篇章规则与校验；角色/会话篇章 API；会话创建冻结角色当前篇章、会话内可覆盖；KB 绑定按篇章过滤、会话覆盖按篇章过滤、清空回退；世界书按篇章过滤；检索/世界书事件带 `arc`；角色编辑/详情、会话页、世界书面板 UI；`prototype.html`；定向测试 + 真实 Re0 两篇章验收 + 文档。

**明确不做**

- Golden Set 指标、精度/性能优化、评估看板扩展（留到阶段三）。
- Playwright UI 上传/console 自动化、旧 `rp-eval-v1` E2E、`UNVERIFIED_KNOWLEDGE_REF` 真实诱导（留到阶段三）。
- 不自动按篇章拆分/重切已有 KB 文档；不把 `arc` 加到文档/切片/向量元数据，不启用 `metadataFilters`；不新建“篇章管理”表/页面；`arc` 为自由短标识（`ALL` 保留），由用户在绑定/条目/角色/会话上选择或输入。
- 不改变 R3 创作抽取的输入/输出与草稿表；R3 新角色默认 `ALL`，保存后可在编辑页设置当前篇章；R3 世界书默认 `ALL`。
- 不改 `V1`–`V37`；不改主聊天、`ChatTurnPipeline` 主链路、RAG 核心检索/切分/评估算法；不新增依赖；不写入真实密钥；不动 `main`。
- 不处理 `chapter999` IF/外传的特殊语义、文库版 EPUB、公式书入库；不实现多用户/ACL/并发。

## 3. 实施步骤

### 阶段一：集中修已知缺陷（BUG-001 / BUG-002 / OB-002 / OB-003 / OB-004）

1. **BUG-001：角色扮演动作成为终止动作，避免 Planner 二次调用触发 TOOL_BUDGET**
   - 做什么：
     - `AnswerPolicy` 增加默认方法 `default boolean terminatesAfterAction(String actionId) { return false; }`。
     - `RoleplayAnswerPolicy` 覆写：`"roleplay".equals(actionId)` 返回 `true`；保留现有“取最后一次成功 roleplay 观察”的 `answer()` 逻辑。
     - `AgentLoop.iterate`：在 `state.addStep`、`notifyStepCompleted`、`meta.afterStep` 之后、`stepCount > maxToolCalls` 预算判断之前，若 `step.status() == SUCCEEDED` 且当前 `answerPolicy.terminatesAfterAction(decision.actionId())`，直接 `return Termination.finished(policy.answer(request, decision, state.steps()))`；不再发起第二次 Planner 调用，不标 `TOOL_BUDGET`，不触发 `DegradedAnswerRenderer`。
     - `RoleplayScenario`：`plannerGuidance` 改为“本回合只调用一次 roleplay 动作；系统会以该动作观察作为最终答复，不需要再调用 finish；禁止重复调用 roleplay”；`maxToolCalls` 保持 1、`maxSteps` 保持 4，`allowedActions`/`answerPolicy` 不变（不改 `AgentScenarioProfile` 字段，避免契约测试与 golden 数据扰动）。
   - 涉及文件：`my-chat-server/src/main/java/com/mychat/agent/runtime/AnswerPolicy.java`、`RoleplayAnswerPolicy.java`、`AgentLoop.java`、`my-chat-server/src/main/java/com/mychat/agent/scenario/RoleplayScenario.java`；测试 `RoleplayAnswerPolicyTest.java`、`AgentLoopTest.java`（可新增 `RoleplayTerminalActionTest.java`）。
   - 完成判据：`AgentLoopTest` 新增用例——Planner 第一步返回 `roleplay`、若被再次调用会返回第二次 `roleplay`，断言只调用 1 次 Planner/1 次动作、Run `SUCCEEDED`、输出无 `[未完成]`；`RoleplayAnswerPolicyTest` 断言 `terminatesAfterAction("roleplay")=true`、其它动作 `false`；`ScenarioProfileContractTest`/`ScenarioPlanDataGoldenTest` 保持通过；真实环境连续 5 轮无 `TOOL_BUDGET`。

2. **BUG-002：角色库“我的角色”过滤内置模板**
   - 做什么：`RoleplayCharacterService.list` 在现有 `status=ACTIVE` 条件上增加 `.eq(RoleplayCharacter::getSource, SOURCE_USER)`；`templates()` 与 `copyTemplate()` 不变；模板仍只在 `/templates` 返回。
   - 涉及文件：`my-chat-server/src/main/java/com/mychat/apps/roleplay/character/RoleplayCharacterService.java`；新增 `my-chat-server/src/test/java/com/mychat/apps/roleplay/character/RoleplayCharacterServiceTest.java`。
   - 完成判据：单测验证 `list()` 查询条件包含 `source = USER`；真实/接口验证 `GET /ai/apps/roleplay/characters` 只返回 `source=USER` 角色，`GET /templates` 仍返回 3 个模板；角色库“我的角色”不再重复显示模板。

3. **OB-002：世界书只扫描当前用户输入**
   - 做什么：
     - `RoleplayContextAssembler.buildLoreScanText` 改为只接收当前用户输入 `turn.getOriginalPrompt()`：trim 后截断到 4000 字，不再调用 `sessionService.messages(sessionId)`，不拼接最近 2 条消息；方法注释与 `LORE_SCAN_MAX_CHARS` 说明同步。
     - `RoleplayLorebookMatcher` 注释更新为“对调用方传入的当前输入做关键词匹配”；仍保持归一化（小写、去空白）、最多 4 条/3000 字、优先级/位置/启用逻辑不变。
     - 文档 `docs/guide/角色扮演接入指引.md` 1.2 节把“当前用户输入 + 最近 2 条消息”改为“仅当前用户输入”。
   - 涉及文件：`my-chat-server/src/main/java/com/mychat/apps/roleplay/agent/RoleplayContextAssembler.java`、`.../lorebook/RoleplayLorebookMatcher.java`；测试 `RoleplayContextAssemblerKnowledgeTest.java`、`RoleplayLorebookMatcherTest.java`。
   - 完成判据：新增测试——历史消息含关键词但当前输入不含关键词时，`LORE_TRIGGERED` 不产生、`lorebookMatcher.match` 收到的扫描文本仅为当前输入；当前输入含关键词时正常触发；真实会话中“先问徽章、再问无关问题”的第二轮不触发任何世界书。

4. **OB-003：统一知识库上传错误 HTTP 状态并让前端显示服务端原文**
   - 做什么：
     - 后端 `KnowledgeBaseController.uploadDocuments` 返回 `ResponseEntity<Result<List<DocumentView>>>`：成功 200；`IllegalArgumentException` → HTTP 400 + `Result.fail(400, msg)`；其它异常 → HTTP 500 + `Result.fail(500, msg)`；`knowledgeFacade.uploadDocuments` 校验语义不变（空文件、坏扩展名、KB 不存在仍抛 `IllegalArgumentException`）。
     - 前端 `src/utils/http/client.ts` 错误拦截器：优先取 `error.response?.data?.message`（兼容 `Result` 结构）作为提示文案，并 `Promise.reject(new ApiError(data?.code ?? status ?? 0, msg, !!opts?.silent))`，使调用方 `(error as Error).message` 也是服务端原文；保留现有成功拦截器逻辑。
     - 回归确认：`KnowledgeStore` 上传失败弹服务端文案；R3 非法上传（HTTP 400）与保存 guard（HTTP 422）在 UI 上同样显示服务端原文，不再只显示 `Request failed with status code 4xx`。
   - 涉及文件：`my-chat-server/src/main/java/com/mychat/controller/KnowledgeBaseController.java`、`my-chat-vue3/src/utils/http/client.ts`；测试新增 `my-chat-server/src/test/java/com/mychat/controller/KnowledgeBaseControllerUploadTest.java`（MockMvc standalone + mock `KnowledgeFacade`）。
   - 完成判据：单测断言坏扩展名/空文件返回 HTTP 400、body `code=400`、message 可读；成功上传 HTTP 200；`npm run build` 通过；真实接口 `bad.exe`/空文件为 HTTP 400；浏览器/接口验证前端提示为服务端原文。

5. **OB-004：收紧知识接地证据口径**
   - 做什么：
     - `RoleplayEvidenceVerifier.verify` 对 `knowledge_grounding` 维度使用更严格规则：
       - `validEvidence = 存在 evidence 满足 verified=true 且（chunkId==null 或 knowledgeVerified=true）`；
       - `invalidChunkClaim = 存在 evidence 满足 chunkId!=null 且（verified=false 或 knowledgeVerified=false）`；
       - 该维 `verified = validEvidence && !invalidChunkClaim`；其它三维维持原规则。
     - `RoleplayEvaluationService.persist`：保留 `UNVERIFIED_KNOWLEDGE_REF`（chunkId 不存在）；新增 `UNVERIFIED_KNOWLEDGE_EVIDENCE`（`knowledge_grounding` 的带 chunkId 证据原句未命中/引用无效）；`WEAK_EVIDENCE` 仍由“该维未通过”触发；`LOW_GROUNDING` 规则不变。`RoleplayReviewView` 已能显示“证据不足”和 flags，无需新增 UI 组件。
     - 文档 `角色扮演接入指引.md` 评估节补充新口径与 flag。
   - 涉及文件：`my-chat-server/src/main/java/com/mychat/apps/roleplay/evaluation/RoleplayEvidenceVerifier.java`、`RoleplayEvaluationService.java`；测试 `RoleplayEvidenceVerifierTest.java`、`RoleplayEvaluationServiceTest.java`。
   - 完成判据：测试覆盖——带 chunkId 的 quote 未命中 → 接地维 `verified=false`、flags 含 `WEAK_EVIDENCE` + `UNVERIFIED_KNOWLEDGE_EVIDENCE`、不含 `UNVERIFIED_KNOWLEDGE_REF`；带 chunkId 且 quote+chunk 均有效 → `verified=true`；无 chunkId 的未校验 quote 不单独使有效 chunk 证据失败；合法评估仍通过。真实评估中“chunk 存在但原句编造”的样本不再获得接地维通过。

6. **阶段一回归与文档**
   - 做什么：运行定向测试与全量回归；真实环境（本地 8100/5173）按验收清单走 5 轮对话、角色库、世界书历史触发、上传错误、评估证据；更新 `docs/guide/角色扮演接入指引.md`（OB-002/003/004）与 `README.md` 的测试/行为说明；把阶段一结果补记到本计划执行记录。
   - 定向命令：
     ```powershell
     cd my-chat-server
     .\mvnw.cmd -q "-Dtest=AgentLoopTest,RoleplayAnswerPolicyTest,ScenarioProfileContractTest,ScenarioPlanDataGoldenTest,RoleplayCharacterServiceTest,RoleplayContextAssemblerKnowledgeTest,RoleplayLorebookMatcherTest,RoleplayEvidenceVerifierTest,RoleplayEvaluationServiceTest,KnowledgeBaseControllerUploadTest" test
     .\mvnw.cmd -q test
     cd ..\my-chat-vue3
     npm run build
     ```
   - 完成判据：上述命令均 EXIT=0；真实 Re0 会话连续 5 轮 `agent_run` 无 `BUDGET_EXHAUSTED/TOOL_BUDGET`、助手消息无 `[未完成]`；`/characters` 不含模板；上传错误 HTTP 400；世界书历史不重复触发；评估非法 chunk quote 被拦。

### 阶段二：篇章化知识边界（V38 + 后端过滤 + 角色/会话 UI + Re0 两篇章验收）

7. **V38 迁移与篇章规则**
   - 做什么：
     - 新增 `my-chat-server/src/main/resources/db/migration/V38__roleplay_story_arc.sql`（只新增 V38，不改 V1–V37）：
       - `ALTER TABLE roleplay_character ADD COLUMN current_arc VARCHAR(32) NOT NULL DEFAULT 'ALL'`；
       - `ALTER TABLE roleplay_session ADD COLUMN story_arc VARCHAR(32) NOT NULL DEFAULT 'ALL'`；
       - `ALTER TABLE roleplay_knowledge_binding ADD COLUMN arc VARCHAR(32) NOT NULL DEFAULT 'ALL'`；`DROP CONSTRAINT IF EXISTS uq_rp_kb_binding`；`ADD CONSTRAINT uq_rp_kb_binding UNIQUE (owner_type, owner_id, kb_id, arc)`；
       - `ALTER TABLE roleplay_lorebook_entry ADD COLUMN arc VARCHAR(32) NOT NULL DEFAULT 'ALL'`；
       - 四列加 `CHECK (col = 'ALL' OR col ~ '^[A-Za-z0-9_-]{1,32}$')`；新增索引 `idx_rp_kb_binding_owner_arc (owner_type, owner_id, arc, priority, id)`、`idx_rp_lorebook_character_arc (character_id, enabled, arc, priority DESC, id)`；写 `COMMENT` 说明 `ALL=通用`、篇章标识自由约定（Re0 用 `chapter010`/`chapter020`）。
     - 新增 `com.mychat.apps.roleplay.arc.RoleplayArcRules`：
       - `public static final String ALL = "ALL"`；
       - `normalize(String raw)`：null/blank → `ALL`；trim；`equalsIgnoreCase("ALL")` → `ALL`；其余保持原样；
       - `validate(String raw)`：normalize 后若非 `ALL` 且不匹配 `^[A-Za-z0-9_-]{1,32}$` → `IllegalArgumentException("篇章标识需为 1–32 位字母/数字/下划线/连字符，或 ALL")`；
       - `matches(String rowArc, String effectiveArc)`：`normalize(rowArc)` 等于 `ALL` 或等于 `normalize(effectiveArc)`。
   - 涉及文件：`V38__roleplay_story_arc.sql`、`RoleplayArcRules.java`、`RoleplayArcRulesTest.java`。
   - 完成判据：Flyway 从 V37 升到 V38 成功；旧行自动为 `ALL`；约束/索引存在；`RoleplayArcRulesTest` 覆盖 `ALL/大小写/空白/非法字符/超长`。

8. **阶段二领域模型与 API**
   - 做什么：
     - PO 加字段：`RoleplayCharacter.currentArc`（`current_arc`）、`RoleplaySession.storyArc`（`story_arc`）、`RoleplayKnowledgeBinding.arc`、`RoleplayLorebookEntry.arc`。
     - 新增 VO/DTO：`RoleplayArcRequest(String arc)`、`RoleplayCharacterArcVO(String currentArc)`、`RoleplaySessionArcVO(String storyArc, String characterArc)`；`RoleplayKnowledgeBindingRequest.BindingItem` 增加 `String arc`（保留 3 参构造，缺省 null→ALL）；`RoleplayKnowledgeBindingVO` 增加 `String arc`（保留 9 参构造，缺省 `ALL`）；`RoleplayLorebookEntryRequest` 增加 `String arc`（保留 5 参构造，缺省 null→ALL）；`RoleplayLorebookEntryVO` 增加 `String arc`（保留 9 参构造，缺省 `ALL`）。
     - `RoleplayCharacterService`：`create` 写入 `currentArc = ALL`（`seedBuiltin` 同样 ALL）；新增 `currentArc(id)`、`updateCurrentArc(id, arc)`（校验；内置模板只读抛 `IllegalArgumentException`；`updateById`）；`list` 已按 BUG-002 过滤 USER。
     - `RoleplaySessionService.start`：`session.setStoryArc(RoleplayArcRules.normalize(character.getCurrentArc()))`（创建时冻结角色当前篇章）；`SESSION_STARTED` payload 增加 `storyArc`；新增 `updateStoryArc(sessionId, arc)`（仅 `ACTIVE`，否则 `IllegalStateException` → 409；校验后 `updateById`）。
     - `RoleplayController`：新增 `GET/PUT /characters/{id}/arc`、`GET/PUT /sessions/{id}/arc`；返回上述 VO；错误沿用现有 `IllegalArgumentException→400`、`IllegalStateException→409`。
     - `RoleplayKnowledgeBindingService`：
       - `validateItems`：对 `item.arc()` 做 `RoleplayArcRules.validate`；去重键改为 `kbId + "|" + arc`（同一 KB 可在不同篇章各绑一次；同 KB 同篇章重复报“同一知识库在同一篇章不能重复绑定”）；`replace` 写入 `arc`；`toVO` 返回 `arc`。
       - `effectiveBindings(characterId, sessionId, arc)`：先取会话启用绑定并按 `arcMatches(row.arc, effectiveArc)` 过滤；过滤后非空则覆盖；否则取角色启用绑定并按同一规则过滤；保持 priority 升序；`effectiveKbIds(characterId, sessionId, arc)` 去重 kbId。
       - `sessionKnowledge(sessionId)`：`effective` 使用 `session.getStoryArc()`；`character`/`session` 列表返回全部（含各 arc，供 UI 编辑）；`replaceCharacter`/`replaceSession` 不变（全量替换该 owner 的绑定）。
     - `RoleplayLorebookService`：`validate` 增加 `arc`（默认 ALL）；`fill`/`toVO` 写读 `arc`；`listEnabled(characterId, arc)` 在 SQL 中过滤 `enabled=true AND (arc = effective OR arc = 'ALL')`，仍按 `priority DESC, id ASC`；`list(characterId)` 返回全部。
   - 涉及文件：`entity/po/RoleplayCharacter.java`、`RoleplaySession.java`、`RoleplayKnowledgeBinding.java`、`RoleplayLorebookEntry.java`；`entity/dto/RoleplayArcRequest.java`、`RoleplayKnowledgeBindingRequest.java`、`RoleplayLorebookEntryRequest.java`；`entity/vo/RoleplayCharacterArcVO.java`、`RoleplaySessionArcVO.java`、`RoleplayKnowledgeBindingVO.java`、`RoleplayLorebookEntryVO.java`；`character/RoleplayCharacterService.java`、`session/RoleplaySessionService.java`、`knowledge/RoleplayKnowledgeBindingService.java`、`lorebook/RoleplayLorebookService.java`、`RoleplayController.java`。
   - 完成判据：单测/接口验证——角色当前篇章读写、模板只读、非法 arc 400；新会话 `story_arc` 等于创建时角色 `current_arc`；修改角色当前篇章不影响已有会话；会话可覆盖篇章，ENDED 会话覆盖返回 409；绑定按 arc 过滤、同 KB 可绑两个 arc、同 KB 同 arc 拒绝、会话覆盖过滤后为空时回退角色、`ALL` 绑定在任意篇章生效。

9. **阶段二检索 / 世界书 / 事件按篇章生效**
   - 做什么：
     - `RoleplayContextAssembler`：`String arc = RoleplayArcRules.normalize(session.getStoryArc())`；调用 `lorebookMatcher.match(session.getCharacterId(), arc, buildLoreScanText(turn.getOriginalPrompt()))`（阶段一 OB-002 已改为当前输入）；调用 `knowledgeService.retrieve(session.getId(), session.getCharacterId(), turn.getOriginalPrompt(), arc)`；`LORE_TRIGGERED` payload 增加 `arc`。
     - `RoleplayLorebookMatcher.match(String characterId, String arc, String scanText)`：调用 `lorebookService.listEnabled(characterId, arc)`；保留关键词归一化、最多 4 条/3000 字、优先级/位置逻辑。
     - `RoleplayKnowledgeService.retrieve(sessionId, characterId, query, arc)`：调用 `bindingService.effectiveKbIds(characterId, sessionId, arc)`；`KNOWLEDGE_RETRIEVED` payload 增加 `arc`；`fallback`/过滤/上限逻辑不变。
     - 评估读取事件逻辑不变（`KNOWLEDGE_RETRIEVED`/`LORE_TRIGGERED` 仍含 hits/entries；`collectKnowledgeRefs` 不受 arc 影响；会话内切篇章时评估覆盖整个会话引用）。
   - 涉及文件：`agent/RoleplayContextAssembler.java`、`knowledge/RoleplayKnowledgeService.java`、`lorebook/RoleplayLorebookMatcher.java`。
   - 完成判据：单测——`RoleplayKnowledgeServiceTest` 断言 `effectiveKbIds` 收到 `arc`、事件 payload 含 `arc`；`RoleplayLorebookMatcherTest` 断言 `listEnabled(characterId, arc)`；`RoleplayContextAssemblerKnowledgeTest` 断言 matcher/knowledge 收到 session `storyArc`，`LORE_TRIGGERED` payload 含 `arc`；无 arc 时全部按 `ALL` 兼容。

10. **阶段二前端：角色篇章/绑定/世界书 + 会话篇章/覆盖/引用**
    - 做什么：
      - `types.ts`：`RoleplayKnowledgeBinding.arc`；`RoleplayLorebookEntry.arc`；`RoleplayLorebookEntryRequest.arc?: string`（R3 可省略）；新增 `RoleplayCharacterArc { currentArc }`、`RoleplaySessionArc { storyArc; characterArc }`。
      - `api/index.ts`：新增 `getCharacterArc/updateCharacterArc/getSessionArc/updateSessionArc`；`replaceCharacterKnowledge/replaceSessionKnowledge` items 增加 `arc`；`createLorebook/updateLorebook` payload 带 `arc`；R3 保存不传 arc（后端默认 ALL）。
      - `RoleplayCharacterEditView.vue`：
        - 新增“当前篇章”选择（`el-select` filterable allow-create，选项 `ALL` + 当前值 + 已绑定 KB/世界书出现过的 arc；提示“ALL=通用；新会话会冻结此篇章，旧会话不回溯”）。
        - 知识库选择状态改为 `Array<{ kbId: string; arc: string }>`；勾选 KB 时默认 `arc = currentArc !== 'ALL' ? currentArc : 'ALL'`；每行增加篇章下拉；保留上移/下移、清空、未建库跳转；保存顺序：保存角色卡 → `PUT /arc` → `PUT /knowledge-bases`（items 带 arc）；新建角色先创建再保存 arc/绑定；加载时回填 `currentArc` 与各绑定 arc。
        - `RoleplayLorebookPanel` 传入 `:character-arc="currentArc"`。
      - `RoleplayLorebookPanel.vue`：props 增加 `characterArc?: string`；弹窗新增“篇章”选择（选项 `ALL` + `characterArc` + 已有条目 arc，allow-create）；列表新增“篇章”列（`ALL` 显示“通用”）；保存/编辑带 `arc`；默认新建 `characterArc !== 'ALL' ? characterArc : 'ALL'`。
      - `RoleplayCharacterView.vue`：加载 `getCharacterArc`，展示“当前篇章”标签（`ALL` 显示“通用”）；知识库/世界书标签追加 `· arc`。
      - `RoleplaySessionView.vue`：
        - 加载 `getSessionArc` 与 `getSessionKnowledge`；头部显示“篇章：{storyArc}”标签/按钮；
        - 新增“切换篇章”弹窗：`el-select` allow-create（`ALL` + 当前/角色篇章 + 已出现 arc），保存 `PUT /sessions/{id}/arc`；更新 `sessionArc` 并重新加载 `getSessionKnowledge`；提示“仅影响后续轮次，历史消息与已生成引用不重写；已结束会话不可切换”；不重置当前消息。
        - 知识库覆盖弹窗：覆盖模式每选中 KB 显示篇章下拉（默认当前会话 storyArc；`ALL` 可选），`overrideItems: {kbId, arc}[]`，保存 items 带 arc；跟随模式显示 effective 的 KB+arc；`effectiveKbNames` 展示为 `KB名（arc）`（`ALL` 可显示“通用”）。
        - 引用面板/消息流逻辑不变；新一轮仍清空 citations。
      - `RoleplayReviewView.vue`：头部显示会话篇章（`getSessionArc`，失败静默）；不改四维/证据/参考设定布局。
      - `RoleplayCreationView.vue` / `RoleplayCardForm.vue`：不新增篇章字段；R3 草稿/保存仍可用；保存后的角色默认 `ALL`，可在编辑页设置。
    - 涉及文件：`my-chat-vue3/src/apps/roleplay/types.ts`、`api/index.ts`、`views/RoleplayCharacterEditView.vue`、`views/RoleplayCharacterView.vue`、`views/RoleplaySessionView.vue`、`views/RoleplayReviewView.vue`、`components/RoleplayLorebookPanel.vue`；`RoleplayCreationView.vue`/`RoleplayCardForm.vue` 只做类型兼容确认。
    - 完成判据：`npm run build` 通过；浏览器走查——编辑页设置当前篇章/绑定两篇章/世界书篇章并刷新回显；会话页显示篇章、切换后生效列表变化、覆盖弹窗可选 KB+arc、参考设定正常；角色详情/复盘显示篇章；R3 新角色默认 `ALL` 且可编辑；`prototype.html` 的交互与实现一致。

11. **阶段二测试、Re0 两篇章真实验收与文档**
    - 定向测试（新增/更新）：
      - `RoleplayArcRulesTest`；`RoleplayCharacterServiceTest`（list USER、currentArc、模板只读）；`RoleplaySessionServiceTest`（新会话冻结 currentArc、updateStoryArc 仅 ACTIVE、非法 arc 400 对应异常）；`RoleplayKnowledgeBindingServiceTest`（arc 过滤/覆盖/回退/同 KB 多 arc/重复/ALL）；`RoleplayLorebookServiceTest`（arc 默认/校验/读写）；`RoleplayLorebookMatcherTest`（arc 传给 listEnabled、上限/位置不变）；`RoleplayKnowledgeServiceTest`（arc 参数、事件 arc）；`RoleplayContextAssemblerKnowledgeTest`（arc 传递、当前输入扫描、`LORE_TRIGGERED.arc`）；`RoleplayCreationServiceTest` 仍通过（R3 世界书默认 ALL）；评估/验证器测试保持通过；`RoleplayController` 篇章接口测试（MockMvc 或 service 测试）。
      - 全量：`.\mvnw.cmd -q test`、`npm run build` 均 EXIT=0。
    - Re0 两篇章真实验收（本地 8100/5173，A 方案）：
      1. 重建 KB1 `Re0-第一章`（`chapter010` 合并正文）与 KB2 `Re0-第二章`（`chapter020` 合并正文），等 READY；
      2. 创建测试角色，`current_arc=chapter010`；绑定 `KB1 arc=chapter010` + `KB2 arc=chapter020`；世界书：Arc1 条目（`徽章`/`菲鲁特`/`赃物库`/`异世界召唤` 等）`arc=chapter010`，Arc2 条目（`罗兹瓦尔宅邸`/`雷姆与拉姆`/`碧翠丝` 等）`arc=chapter020`，`死亡回归` 可设 `ALL`（或按篇章各一条）；新增/编辑回显正确；
      3. 新会话（`story_arc` 应冻结为 `chapter010`）问“罗兹瓦尔宅邸的双胞胎女仆是谁？”：DB 最新 `KNOWLEDGE_RETRIEVED` 的 hits 不来自 `re0-chapter020.md`（`arc=chapter020` 的 KB2 未生效），`LORE_TRIGGERED` 不含 Arc2 世界书条目；回复不出现“拉姆/雷姆/罗兹瓦尔宅邸”确定信息（允许表示不知道）；
      4. `PUT /sessions/{id}/arc {arc:"chapter020"}` 后再问同一问题：`KNOWLEDGE_RETRIEVED` hits 来自 `re0-chapter020.md`；`LORE_TRIGGERED` 含 Arc2 条目；回复出现“拉姆/雷姆”；参考设定面板显示第二章引用与 Arc2 世界书；
      5. 结束会话并评估：`rp-eval-v2`、4 维、接地证据引用属于本会话 hits/lore 且 `knowledgeVerified=true`；`NO_KNOWLEDGE_CONTEXT` 不出现；复盘参考设定正确；
      6. 回归：把角色/会话/KB/世界书全设 `ALL` 时 R1/R2/R3 原有行为一致；R3 新角色默认 `ALL` 并能编辑；清理测试数据。
    - 文档：更新 `docs/guide/角色扮演接入指引.md`（V38、篇章模型/API/UI、验收与兼容）、`README.md` 角色扮演要点；在 `plan.md` 末尾记录执行结果。
    - 完成判据：单测/全量/构建通过；真实两篇章 DB 事件、回复与复盘参考设定符合上述断言；旧 `ALL` 数据兼容；测试数据清理。

## 4. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定连续 5 轮真实角色扮演请求，当每轮首次 `roleplay` 动作成功，则 Run `SUCCEEDED`、不再出现第二次 Planner 调用、无 `TOOL_BUDGET`/`[未完成]`/`已记录 Run` 尾注 | 真实会话 + DB `agent_run`/`chat_assistant_turns`；`AgentLoopTest` | 步骤 1、6 |
| 2 | 给定内置模板与用户角色，当调用 `GET /characters`，则只返回 `source=USER` 角色；`GET /templates` 仍返回 3 模板；角色库“我的角色”不重复显示模板 | API/DB + 页面走查；`RoleplayCharacterServiceTest` | 步骤 2、6 |
| 3 | 给定历史消息含世界书关键词、当前输入不含关键词，则本轮无 `LORE_TRIGGERED`；当前输入含关键词则正常触发（仍最多 4 条/3000 字） | 真实多轮会话 + 单测 `RoleplayContextAssemblerKnowledgeTest` | 步骤 3、6 |
| 4 | 给定坏扩展名/空文件上传知识库，则 HTTP 400、`Result.code=400`、message 可读；成功上传 HTTP 200；前端提示为服务端原文（R3 的 400/422 同样可读） | 接口/页面走查；`KnowledgeBaseControllerUploadTest`；`npm run build` | 步骤 4、6 |
| 5 | 给定 `knowledge_grounding` 的 chunkId 证据原句未命中，则该维 `verified=false`、flags 含 `WEAK_EVIDENCE` + `UNVERIFIED_KNOWLEDGE_EVIDENCE`；chunkId 不存在含 `UNVERIFIED_KNOWLEDGE_REF`；全部原句+chunk 有效仍通过 | `RoleplayEvidenceVerifierTest`、`RoleplayEvaluationServiceTest`；真实评估样本 | 步骤 5、6 |
| 6 | 给定 V37 数据库升级，Flyway 仅新增 V38 并成功；旧角色/会话/绑定/世界书自动为 `ALL`；旧 `ALL`-only 数据下 R1/R2 行为与改造前一致 | 启动迁移日志、DB 查询、回归测试 | 步骤 7、11 |
| 7 | 给定角色 `current_arc=chapter010`，当创建新会话，则 `story_arc=chapter010`；修改角色当前篇章不影响既有会话；`PUT /sessions/{id}/arc` 可覆盖，ENDED 会话返回 409，非法 arc 返回 400 | API + DB；`RoleplaySessionServiceTest`/控制器测试 | 步骤 8、11 |
| 8 | 给定角色绑定 `KB1/chapter010` 与 `KB2/chapter020`，当会话 `story_arc=chapter010`，则生效仅 `KB1`（及 `ALL` 绑定）；覆盖为 `chapter020` 后生效 `KB2`；清空覆盖回退角色；`ALL` 绑定在任意篇章生效；同 KB 可绑两个 arc，同 KB 同 arc 重复拒绝 | API/DB + `RoleplayKnowledgeBindingServiceTest` + 真实两篇章 | 步骤 8、9、11 |
| 9 | 给定世界书 Arc1/Arc2 条目，当会话 `story_arc=chapter010`，则只触发 `chapter010` 与 `ALL` 条目；Arc2 条目即使关键词命中也不触发；切到 `chapter020` 后触发 Arc2 条目；启用/禁用、4 条/3000 字上限不变 | DB `LORE_TRIGGERED` + 单测 + 真实两篇章 | 步骤 9、11 |
| 10 | 给定角色编辑页，可设置当前篇章、为每个 KB 绑定选择篇章、为世界书条目选择篇章；刷新后回显；角色详情展示当前篇章与 KB/世界书 arc；会话页显示篇章、可切换、KB 覆盖弹窗可选 KB+arc；复盘显示篇章 | 浏览器走查 + 截图 + API/DB | 步骤 10、11 |
| 11 | 给定 R3 新角色（默认 `ALL`）与 `ALL` 世界书，R3 抽取/保存/编辑/会话仍可用；编辑页可设置其当前篇章；`RoleplayCreationServiceTest` 通过 | 单测 + 浏览器 | 步骤 10、11 |
| 12 | 给定阶段二 Re0 两篇章完整流程：Arc1 会话问 Arc2 问题不检索第二章、不触发 Arc2 世界书、不提前知道拉姆/雷姆；切到 Arc2 后检索第二章、触发 Arc2、回答 拉姆/雷姆；结束评估 4 维/接地证据/flags/复盘参考设定正确 | 真实 API/DB/页面 + `test-report` 式证据 | 步骤 11 |
| 13 | 阶段一 + 阶段二全量单测（原 764+ 新增）0 failures、`mvnw -q test` 与 `npm run build` EXIT=0；`V1`–`V37` 文件未改 | 命令输出 + `git diff --name-only` | 步骤 6、11 |
| 14 | 文档（`角色扮演接入指引.md`/`README.md`）记录 V38、篇章语义、新 API/UI、OB-002/003/004 与限制；`requirements.html`/`prototype.html` 与本计划范围/验收一致 | 文档走查 + 一致性自检 | 步骤 6、11 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险：BUG-001 终止动作改变 AgentLoop 语义 | 若终止判断过宽，可能让其它场景提前结束；若动作失败仍应允许 Planner 重试 | `AnswerPolicy` 默认 `false`，仅 `RoleplayAnswerPolicy` 对 `roleplay` 返回 true；仅在 `step.status()==SUCCEEDED` 时终止；动作失败走原逻辑；跑 `AgentLoopTest`/`ScenarioProfileContractTest`/`ScenarioPlanDataGoldenTest` 与其它场景 smoke |
| 风险：BUG-001 与 Planner 模型遵从性 | 真实模型仍可能输出异常/重复动作；终止动作后单次动作失败仍可能降级 | 保留 `DegradedAnswerRenderer` 仅用于真正失败；真实 5 轮验收；若单次 roleplay 失败，由 Planner 重试/报错，不再二次成功动作触发 TOOL_BUDGET |
| 风险：OB-002 丢失多轮上下文触发 | 只扫当前输入后，代词/追问不再触发世界书 | 用户已确认纳入；文档明确“仅当前输入”；如后续需要，可另立需求加“最近 N 条用户消息”窗口，本期不做 |
| 风险：OB-003 改 HTTP 状态影响前端 | `ragClient` 原来对 HTTP 200+code400 走成功拦截器；改 400 后走错误分支 | 同步改 `HttpClient` 错误拦截器解析 `response.data.message` 并 reject `ApiError`；回归 `KnowledgeStore`、R3 创建/保存、浏览器提示；`KnowledgeBaseControllerUploadTest` |
| 风险：OB-004 更严格导致评估更常出现 `WEAK_EVIDENCE`/`LOW_GROUNDING` | 模型偶发编造 chunk 引文时接地维不再通过 | 这是预期收紧；保留“无 chunkId 的普通原句证据”通道；真实评估观察 flags；在复盘显示“证据不足”；如误伤可回退该规则 |
| 风险：篇章标识自由文本拼写不一致 | 用户把 `chapter010` 写成 `chapter10`，导致绑定/条目/会话不匹配 | `RoleplayArcRules` 校验允许字符集；UI 选项从已有绑定/条目/角色 arc 汇总 + allow-create；`ALL` 大小写归一；文档给出 Re0 约定 `chapter010`/`chapter020`；验收明确使用约定值 |
| 风险：唯一约束变更与旧数据 | `roleplay_knowledge_binding` 旧唯一约束 `(owner_type, owner_id, kb_id)` 需替换为含 arc；旧数据默认 ALL | V38 先加列（默认 ALL）再 drop/add 约束；迁移前备份/测试库验证；回滚方案：停服回退代码 + 数据库从 V38 前备份恢复（Flyway 不做下行迁移）；旧绑定自动 ALL 保持原行为 |
| 风险：会话切篇章后的历史与评估 | 同一会话前半段 Arc1、后半段 Arc2，历史消息与新引用并存；评估读取全会话事件 | 文档/UI 提示“仅影响后续轮次”；评估按会话全部事件收集引用；两篇章验收按“新会话/切换后新轮次”断言；不重写历史消息 |
| 风险：UI 范围膨胀 | 角色编辑、世界书面板、会话页、复盘均涉及；R3 创作页可能误改 | 只做 plan 列出的控件；R3 创作页不加篇章字段；`prototype.html` 先对齐；`npm run build` + 浏览器走查 |
| 依赖 | V35–V37 已上线；现有 R1–R3 服务/测试；真实模型与 embedding Key；`temp/semi-auto-testing` 测试报告作为缺陷依据 | 按步骤实施；真实两篇章验收前确认 8100/5173 与 Key 可用；测试数据清理；不修改 RAG 核心 |
| 未验证 | 自由文本 arc 的 UX 是否优于固定枚举；OB-002 是否影响真实多轮使用；更严格 OB-004 对评估分数分布影响 | 由 `prototype.html` 走查确认 UX；阶段一真实 5 轮观察；阶段二两篇章真实评估记录 flags；若需调整回到需求确认后再改 |

## 6. 交付物

- [ ] 阶段一：`AnswerPolicy`/`RoleplayAnswerPolicy`/`AgentLoop`/`RoleplayScenario` 改动 + `RoleplayCharacterService.list` 过滤 + `RoleplayContextAssembler` 当前输入扫描 + `KnowledgeBaseController.uploadDocuments` HTTP 400 + `HttpClient` 错误消息 + `RoleplayEvidenceVerifier`/`RoleplayEvaluationService` 严格口径
- [ ] 阶段一测试：`AgentLoopTest`、`RoleplayAnswerPolicyTest`、`RoleplayCharacterServiceTest`、`RoleplayContextAssemblerKnowledgeTest`、`RoleplayLorebookMatcherTest`、`RoleplayEvidenceVerifierTest`、`RoleplayEvaluationServiceTest`、`KnowledgeBaseControllerUploadTest` 等
- [ ] 阶段二：`V38__roleplay_story_arc.sql`、`RoleplayArcRules`、PO/VO/DTO/Service/Controller 篇章化、检索/世界书按篇章过滤、前端角色/会话/世界书面板/复盘 UI
- [ ] 阶段二测试：`RoleplayArcRulesTest`、绑定/世界书/匹配/检索/上下文/会话/角色/控制器测试更新与新增；R3 回归
- [ ] 阶段一 & 阶段二：`mvnw -q test`、`npm run build` 通过；真实 Re0 连续 5 轮 + 两篇章验收通过；测试数据清理
- [ ] 更新 `docs/guide/角色扮演接入指引.md`、`README.md`；补齐本计划执行记录
- [ ] `requirements.html`、`prototype.html` 与 `plan.md` 范围/验收一致；本目录 `r1-r3-test-report.html` 作为缺陷依据归档

## 7. 执行记录（2026-12-19）

**已完成（代码 + 单测 + 构建 + 8110 冒烟）**

- 阶段一：BUG-001（`AnswerPolicy.terminatesAfterAction` 默认方法 + `RoleplayAnswerPolicy` 对 `roleplay` 返回 true + `AgentLoop` 成功动作后直接 `Termination.finished`，不再二次请求 Planner；`RoleplayScenario` 指引与 golden 同步更新）；BUG-002（`RoleplayCharacterService.list` 仅 USER，SQL + 内存兜底）；OB-002（世界书只扫描当前用户输入，≤4000 字）；OB-003（`KnowledgeBaseController.uploadDocuments` 校验失败 HTTP 400；`HttpClient` 错误拦截器优先取 `response.data.message` 并 reject `ApiError`）；OB-004（`RoleplayEvidenceVerifier` 对 `knowledge_grounding` 要求所有 chunkId 证据原句与 chunk 均有效；`RoleplayEvaluationService` 新增 `UNVERIFIED_KNOWLEDGE_EVIDENCE`）。
- 阶段二：`V38__roleplay_story_arc.sql`（`roleplay_character.current_arc`、`roleplay_session.story_arc`、绑定/世界书 `arc`；唯一约束改为 `(owner_type, owner_id, kb_id, arc)`；旧行默认 `ALL`）；`RoleplayArcRules`；`GET/PUT /characters/{id}/arc`、`/sessions/{id}/arc`；会话创建冻结角色当前篇章、会话内覆盖（ENDED 409）；KB 绑定按当前篇章 + ALL 过滤、会话覆盖过滤后为空回退角色、同 KB 多 arc、生效列表按 kbId 去重；世界书按当前篇章 + ALL 过滤；`KNOWLEDGE_RETRIEVED` / `LORE_TRIGGERED` payload 增加 `arc`；角色编辑/详情、会话页（篇章切换 + KB 覆盖带 arc）、世界书面板（篇章列/表单）、复盘头部 UI；R3 新角色/世界书默认 `ALL`。
- 单测：`.\mvnw.cmd -q test` → **802 tests / 0 failures / 0 errors / 1 skipped**（186 reports，改造前 764）；`npm run build` → EXIT=0。
- 8110 独立实例冒烟（dummy LLM Key，仅验证迁移/API）：V38 从 V37 成功迁移；28/28 断言通过（角色库过滤、模板只读、非法 arc 400、同 KB 多 arc 绑定、重复拒绝、会话冻结/覆盖/回退、ENDED 409、世界书 arc、上传 HTTP 400、会话知识生效去重）；证据 `temp/semi-auto-testing/evidence/impl-smoke-8110.json`；冒烟数据已清理（角色仅 3 模板、KB=0、会话仅旧 1 条、ingest 目录恢复 9 个、8110 已停止）。
- 文档：`docs/guide/角色扮演接入指引.md`（V38/篇章/API/严格证据/扫描/上传 400）、`README.md` 已同步。

**执行中的裁定与修正**

- 终止动作放在 `AnswerPolicy` 默认方法而非改 `AgentScenarioProfile` 字段：避免改变 16 参契约与 golden；golden 仅更新角色扮演 guidance 文案。
- `effectiveBindings` 增加按 `kbId` 去重：8110 冒烟发现同一 KB 同时命中具体篇章与 `ALL` 时生效列表重复；去重后保留优先级靠前一条（`RoleplayKnowledgeBindingServiceTest.shouldDedupeSameKbAcrossSpecificAndAll`）。
- 角色编辑页保留原 KB 复选框 + 序号 + 上移/下移交互（R1 回归不变），每行增加篇章下拉；`selectedBindings` 支持同 KB 多 arc 回读并在保存时一并写回；R3 创作页不新增篇章字段。
- 8110 冒烟把共享数据库迁移到 V38；当前 8100 仍是旧进程（15:17 启动），需重启后加载新代码；回归真实 Re0 两篇章前不遗留冒烟数据。

**真实 Re0 两篇章验收（8100 真实模型/embedding，A 方案，2026-12-19 17:04–17:18）**

- 环境：KB1 `Re0-篇章验收-第一章`（`re0-chapter010.md` 186 chunks）、KB2 `Re0-篇章验收-第二章`（`re0-chapter020.md` 486 chunks）均 READY；角色当前篇章 `chapter010`，绑定 `KB1↔chapter010`、`KB2↔chapter020`；世界书 4 条：`徽章/赃物库/菲鲁特↔chapter010`、`罗兹瓦尔宅邸/双胞胎女仆/雷姆/拉姆↔chapter020`、`碧翠丝↔chapter020`、`死亡回归↔ALL`。
- 对话（5 轮真实调用，跨 Arc1 会话 C / Arc2 会话 D；D 创建冻结 `chapter010` 后覆盖 `chapter020`）：
  - **T1（Arc1 问 Arc2 事实“罗兹瓦尔宅邸的双胞胎女仆是谁？”）**：`arc=chapter010`；KB 无第二章命中、无 Arc2 世界书触发；模型回答“完全没头绪……一个字都没听说过”，未出现拉姆/雷姆（含异体“蕾姆”）。
  - **T2（Arc1 问徽章去向）**：KB 命中 `re0-chapter010.md`，触发 Arc1 世界书“徽章”，答“赃物库”。
  - **T3（Arc2 问双胞胎女仆）**：KB 命中 `re0-chapter020.md`，触发 Arc2 世界书，答“雷姆和拉姆”。
  - **T4（Arc2 问碧翠丝）**：触发 Arc2 世界书“碧翠丝”，答出禁书库管理员。
  - **T5（Arc2 问死亡回归）**：触发 ALL 世界书“死亡回归”，表达“死掉会回到某个时间点重新来过”与“话到嘴边被堵住、说不出口”。
  - 5/5 Run `SUCCEEDED`，无 `failureCode`，无 `[未完成]`/`达到最大工具调用预算`/系统尾注；T1 问题不再由预训练记忆泄漏。
- 评估（引文归一化修正后重跑）：C 会话（Arc1）`SUCCEEDED`，4 维、overall 4.75、flags `[]`、接地 5/5 且 `verified=true`（`lore:徽章` + `chunkId re0-chapter010.md` 均原文/设定已校验）；D 会话（Arc2）`SUCCEEDED`，4 维、overall 4.75、flags `[]`、接地 4/5 且 `verified=true`（3 条 `lore:` 证据均“原文 + 设定已校验”）；无 `NO_KNOWLEDGE_CONTEXT`、`轻微越界知情`、`UNVERIFIED_*`；复盘头部显示会话篇章与参考设定。证据：`temp/semi-auto-testing/evidence/impl-real-acceptance-v3.json`、`impl-real-acceptance-v2.json`（含对话/知识边界结果）、`impl-real-acceptance.json`（首轮发现）。
- UI 走查（真实点击 + 截图，`evidence/screenshots/impl-*.png`）：角色编辑页当前篇章 `chapter010`、KB 绑定两行 arc `chapter010`/`chapter020`、世界书 4 行篇章列；角色详情显示当前篇章与 KB/世界书 arc；会话页“篇章：chapter010”→ 弹窗选 `chapter020` → 保存后头部变 `篇章：chapter020` 且 knowledge 生效 1 个；KB 弹窗“跟随角色（2 个；当前篇章生效 1 个）”/“本次会话覆盖”选中 KB 显示 `#1` 与篇章下拉并保存成功（API/DB 复核 `storyArc=chapter020`、session/effective 均为 `KB2↔chapter020`）；复盘头部显示篇章、四维、接地证据“原文/设定已校验”与参考设定。

**真实验收期间新增的修复（超出原计划、已测试）**

- **知识边界系统提示**：首轮真实验收发现 RAG/世界书已过滤（Arc1 0 命中、无 Arc2 触发），模型仍凭《Re:0》预训练记忆答出拉姆/雷姆；在 `RoleplayContextAssembler` 增加 `system.knowledge_boundary`（`【知识边界｜必须遵守】`），要求只依据本轮资料、未提及必须表示不知道、不得用既有记忆/预训练知识补全。单测 `RoleplayContextAssemblerKnowledgeTest.shouldIncludeKnowledgeBoundaryInstruction`；真实 T1 复测通过。
- **空 finish 守卫**：复测发现 Planner 偶发跳过 `roleplay` 直接 `finish`，`RoleplayAnswerPolicy` 回退占位 `finalOutput="已回复"` 交付用户；`AnswerPolicy.allowsFinish` 默认 true、`RoleplayAnswerPolicy` 要求已有成功 `roleplay` 观察；`AgentLoop` 对空 finish 驳回重试（3 次后 `DECISION_ERROR`），不再输出“已回复”；`RoleplayScenario` 指引与 golden 同步；新增 `AgentLoopTest` 2 例 + `RoleplayAnswerPolicyTest` 1 例；真实 T4 复测恢复为 roleplay 正文。
- **引文包裹引号归一化**：严格证据规则下 D 会话评估被标 `WEAK_EVIDENCE/UNVERIFIED_KNOWLEDGE_EVIDENCE`，排查是评估器给引文补了 `「」` 导致逐字校验不认；`RoleplayEvidenceVerifier.normalize` 增加忽略 `「」『』`（仍要求连续内容命中，编造句仍拒绝）；新增 `shouldIgnoreWrappingQuoteMarksWhenVerifying`；重跑 C/D 评估 flags 均 `[]`、接地 `verified=true`。

**清理结果（`evidence/impl-real-cleanup.json`）**

- 已删除验收角色 1、KB 2、全部测试会话（含 UI 走查会话）、事件/评估/维度/世界书/绑定、15 个测试 Run/Step、相关 `async_job` 与 ingest 目录；保留原 3 个内置模板与旧会话（`rps_6988...`，`story_arc=ALL` 默认）。
- 清理后：`roleplay_character=3`（`current_arc=ALL`）、`knowledge_base=0`、`document_meta=0`、`roleplay_creation_draft=0`、`roleplay_lorebook_entry=0`、`roleplay_knowledge_binding=0`、`roleplay_session=1`（旧）、`roleplay_event=6`（旧）、`roleplay_evaluation=1`（旧 v1）、`roleplay_evaluation_dimension=3`（旧）、`agent_run=358`（基线）、`ingest` 目录 9 个（原有）；8100/5173 保持运行，8100 已加载最终代码（PID 19180，17:15:10 启动）。

**结论**：阶段一（BUG-001/002 + OB-002/003/004）与阶段二（V38 篇章化知识边界 + UI + 真实两篇章验收）均完成；原计划 14 条验收标准全部满足，另补充知识边界系统提示、空 finish 守卫、引文引号归一化三项实现期修正；全量单测 802/0 failures/1 skipped、前端 build EXIT=0、真实验收 31/31 检查通过（`v3` 合并）。剩余为跨模型/跨作品的泛化验证与阶段三事项（Golden Set、Playwright、旧 v1/UNVERIFIED 真实诱导）。
