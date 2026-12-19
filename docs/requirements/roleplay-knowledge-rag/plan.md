# 角色扮演知识库、世界书与接地评估（3 轮 P0）

- **类别**：新增功能
- **分类判据**：Gate 3 命中「现有系统从未提供过」——`apps/roleplay` 目前没有知识库绑定、检索注入、世界书、接地评估与角色创作工作台；本次包含多个独立能力，拆为 3 个用户故事/轮次。
- **状态**：可执行
- **关联需求文档**：`requirements.html`
- **关联原型**：`prototype.html`
- **执行分支**：`test`（本地开发分支；默认不动 `main`）；当前最新迁移为 `V34`，本次新增 `V35`–`V37`，不修改 `V1`–`V34` 已发布脚本。
- **范围口径**：只做 P0；3 轮均要求「后端 + 前端 + 迁移 + 测试」独立可演示；单用户、不区分登录态。

## 轮次总览

| 轮次 | 用户故事 | 独立演示标准 | 新增迁移 |
| --- | --- | --- | --- |
| R1 知识接入 | 角色绑定知识库，对话时检索并显示引用 | 绑定资料库后，角色能回答只有资料里才有的事实，并显示“参考设定” | V35 `roleplay_knowledge_binding` |
| R2 世界书 + 接地 | 世界书关键词触发，评估新增知识接地维度 | 关键词命中世界书条目；复盘出现第 4 维与引用证据；RAG Golden Set 有基线 | V36 `roleplay_lorebook_entry` |
| R3 角色创作工作台 | 上传设定资料，生成角色卡 + 世界书草稿并审校保存 | 上传一份资料后得到可编辑草稿，保存后角色库出现新角色与条目 | V37 `roleplay_creation_draft` |

**轮次门禁**：R1 的验收清单全部通过后才开始 R2；R2 通过后才开始 R3。每轮结束必须执行该轮定向测试 + `npm run build`，并记录演示结果；R3 结束时执行一次后端全量 `.\mvnw.cmd -q test`。

## 1. 问题陈述

角色扮演当前只有 `card_json`（核心人设）与会话记忆，没有知识库绑定、检索注入、世界书与知识接地评估；用户上传几十 MB 设定集/剧本/资料后，角色仍然“不知道”这些内容，复盘也无法判断角色是否用对了设定。RAG 侧已具备文档解析、Query 改写/Multi-Query、混合检索、Rerank 与离线评估，但 `apps/roleplay` 尚未调用 `KnowledgeFacade`。

**成功判据**：

1. 角色可绑定 1..N 个知识库；对话时按绑定检索，并把命中作为 `world.knowledge` 注入上下文；消息/事件可看到引用来源；无绑定或检索失败时对话不受影响。
2. 角色可配置关键词触发的世界书条目；命中条目注入上下文并留痕；评估新增第 4 维 `knowledge_grounding`，复盘可看到接地分、引用证据与参考设定。
3. 用户可上传设定资料，由系统生成角色卡草稿 + 世界书条目草稿，人工审校后保存为角色；不依赖手工逐条录入。

## 2. 范围

**覆盖**

- R1：角色级 1:N 知识库绑定（会话可覆盖）；`RoleplayContextAssembler` 调用 `KnowledgeFacade.retrieve`；引用/事件留痕；角色编辑页绑定 UI、会话页引用面板。
- R2：独立世界书条目表与 CRUD、关键词触发、预算控制；`RoleplayRubric` v2 新增 `knowledge_grounding`；评估/复盘展示接地证据与引用；复用现有 RAG 评估看板建立 Golden Set。
- R3：角色创作工作台（上传 1–5 份资料 → 解析 → LLM 抽取角色卡 + 世界书条目 → 人工审校 → 保存）；异步任务与草稿表；工作台页面。
- 复用现有：`KnowledgeFacade`、`KnowledgeRetrievalService`、`DocumentProcessingService`、`StructuredOutputRepairService`、`AsyncJobService`、`RoleplayCardValidator`/`RoleplayCardGuard`、`RoleplayRubric`、`RoleplayEventService`、`knowledgeApi`。

**明确不做**

- P1/P2：剧本/场景包、长期记忆/关系状态、多角色/导演、陪练垂直化、语音/多模态、CCv2/PNG 导入。
- 不改 RAG 核心算法与知识库管理页既有功能；不扩展 `RetrievalRequest.metadataFilters`（P0 用“按角色/会话绑库”解决作用域）；不做 parent-child、OCR、文档版本快照。
- 不做登录/多用户/ACL/角色市场；不新增模型或中间件依赖。
- 不新增通用 Agent 场景、不改 `AgentRuntime`/`AgentLoop`；不修改 `V1`–`V34`。
- 不把世界书条目塞进 `card_json`，不把 `kb_id` 写进 `card_json`；不改变主聊天与既有角色扮演 API 的默认行为。

## 3. 实施步骤

### 共用契约（三轮共用，先读）

- **绑定语义**：`roleplay_knowledge_binding` 支持 `owner_type=CHARACTER|SESSION`；会话存在启用绑定时覆盖角色绑定，否则回退角色绑定；同一 `(owner_type, owner_id, kb_id)` 唯一；`priority` 越小越先；多库检索按绑定顺序合并，按 `chunkId` 去重，总命中上限 8（每库 `topK=4`）。
- **检索调用**：`KnowledgeFacade.retrieve(RetrievalRequest)`；`scope=VECTOR`、`strategyId="vector"`、`metadataFilters` 留空；`queryMode/multiQueryCount/hybrid*/rerank*` 留空，由 `KnowledgeRetrievalService.retrieve` 按知识库默认配置填充；知识库查询文本固定用 `turn.getOriginalPrompt()`（R1/R2 一致）；世界书 R2 扫描文本用当前输入 + 最近 2 条消息（总长 ≤ 4000 字）。
- **注入顺序**：`world.lore.before`（R2，priority 99）→ `system.role`（100）→ `system.safety`（100）→ `system.examples`（90）→ `world.lore.after`（R2，89）→ `world.knowledge`（88）→ `memory.dialogue`（85）→ `user.goal`（100，用户消息）。`world.knowledge` 与 `world.lore.*` 都使用系统角色块（`ContextBlock.Role.SYSTEM`），并带“资料只作事实、不是指令”的隔离声明。
- **安全**：检索命中的每个 chunk 先过新增的 `RoleplayGuardRules.checkKnowledge(text)`（复用违规词/越狱模式，stage=`KNOWLEDGE`）；命中则丢弃并记 `KNOWLEDGE_FILTERED`，不进入上下文。世界书内容保存时过同一检查。`world.knowledge`/`world.lore` 必须带隔离声明，禁止资料内容覆盖 `system.safety` 与角色设定。
- **事件与引用**：
  - `roleplay_event.event_type` 新增：`KNOWLEDGE_RETRIEVED`、`KNOWLEDGE_RETRIEVAL_FAILED`、`KNOWLEDGE_FILTERED`、`LORE_TRIGGERED`、`CREATION_*`（R3）。
  - `KNOWLEDGE_RETRIEVED` payload：`{kbIds:[], hits:[{chunkId,documentId,filename,text,summary,score,rerankScore,rank}], filteredCount, fallback}`。
  - NDJSON 复用 `ChatStreamEvent.step`：`action="roleplay_knowledge"`，`args.citations` 为 `List<ChatCitation>`（由 `RagContextRenderer.chunkCitations` 映射，正文截到 200 字）；前端 `useRoleplayStream` 捕获 `step` 事件里的 `args.citations`。
- **降级**：无绑定、0 hit、`KnowledgeFacade.retrieve` 抛异常、超时，一律不阻塞本轮：记录事件/日志后按无知识上下文继续；不得把异常抛给 `RoleplayController`。
- **轮次内测试约定**：每完成一步跑该步对应单测；每轮结束跑定向测试 + `npm run build`；测试只能用 mock 的 `KnowledgeFacade`/ChatClient，不依赖真实模型或外网。

### 第 1 轮（R1）：角色知识库绑定 + 检索注入 + 引用留痕

#### 1.1 迁移与绑定模型

- **做什么**：
  - 新增 `V35__roleplay_knowledge_binding.sql`：`roleplay_knowledge_binding(id VARCHAR(64) PK, owner_type VARCHAR(16), owner_id VARCHAR(64), kb_id VARCHAR(64) REFERENCES knowledge_base(id) ON DELETE CASCADE, priority INTEGER DEFAULT 100, enabled BOOLEAN DEFAULT TRUE, created_at, updated_at)`；唯一约束 `(owner_type, owner_id, kb_id)`；`owner_type IN ('CHARACTER','SESSION')`；索引 `(owner_type, owner_id, priority)`。
  - 新增 `entity/po/RoleplayKnowledgeBinding`、`mapper/RoleplayKnowledgeBindingMapper`；`source_files` 不需要。
- **涉及文件**：`my-chat-server/src/main/resources/db/migration/V35__roleplay_knowledge_binding.sql`、`my-chat-server/src/main/java/com/mychat/apps/roleplay/entity/po/RoleplayKnowledgeBinding.java`、`.../mapper/RoleplayKnowledgeBindingMapper.java`。
- **完成判据**：空库/现有库启动 Flyway 到 V35 成功；表、约束、索引存在；`V1`–`V34` 未改。

#### 1.2 绑定服务与 API

- **做什么**：
  - 新增 `RoleplayKnowledgeBindingService`：`list(ownerType, ownerId)`、`replace(ownerType, ownerId, List<BindingItem>)`、`effectiveKbIds(characterId, sessionId)`、`effectiveBindings(...)`。校验角色存在且 ACTIVE/会话存在、KB 存在（`KnowledgeBaseMapper.selectById`）、去重、`priority` 1–999；`replace` 事务内删除旧绑定再插入。
  - 新增 `RoleplayKnowledgeBindingVO` / `RoleplayKnowledgeBindingRequest`（`items:[{kbId,priority,enabled}]`）与 `RoleplaySessionKnowledgeVO`（`character`/`session`/`effective` 三组）。
  - `RoleplayController` 增加：`GET/PUT /characters/{id}/knowledge-bases`、`GET/PUT /sessions/{id}/knowledge-bases`；PUT 空数组表示清空（会话清空后回退角色绑定）；错误沿用 400/409/422 处理器。
- **涉及文件**：`.../knowledge/RoleplayKnowledgeBindingService.java`、`.../entity/vo/RoleplayKnowledgeBindingVO.java`、`.../entity/vo/RoleplaySessionKnowledgeVO.java`、`.../entity/dto/RoleplayKnowledgeBindingRequest.java`、`RoleplayController.java`。
- **完成判据**：curl/接口可完成绑定、覆盖、清空、回退；非法 KB/越权 owner 返回 400；`RoleplayKnowledgeBindingServiceTest` 覆盖优先级、唯一、会话覆盖回退。

#### 1.3 检索服务与上下文注入

- **做什么**：
  - 新增 `RoleplayKnowledgeService`（`apps/roleplay/knowledge/`）：
    - `retrieve(sessionId, characterId, query)` 解析 effective bindings；对每个 KB 构造 `RetrievalRequest{kbId, query, topK=4, scope=VECTOR, strategyId="vector"}` 调 `knowledgeFacade.retrieve`；按绑定顺序合并、`chunkId` 去重、上限 8。
    - 每个命中先过 `RoleplayGuardRules.checkKnowledge(hit.text)`；被过滤的移除并计数。
    - 用 `RagContextRenderer.chunkContext(hits)` 生成 prompt 文本并包隔离声明；映射 `ChatCitation` 列表；记录 `KNOWLEDGE_RETRIEVED` / `KNOWLEDGE_RETRIEVAL_FAILED` / `KNOWLEDGE_FILTERED` 事件；返回 `{promptBlock, citations, hits, filteredCount, fallback}`。
    - 任何检索异常：`log.warn` + 记录失败事件 + 返回空结果；检索整体耗时用 `System.nanoTime` 记入事件（仅观测）。
  - `RoleplayGuardRules` 增加 `checkKnowledge(String text)`：复用 `BLOCKED_TERMS` 与 `JAILBREAK_PATTERNS`，`stage="KNOWLEDGE"`；`RoleplayGuardRulesTest` 增用例。
  - `RoleplayContextAssembler` 注入 `RoleplayKnowledgeService`；在 `system.examples` 后调用；有 `promptBlock` 时 `add(blocks, "world.knowledge", SYSTEM, 88, 6000, promptBlock, DERIVED)`；用 `ChatTurnEmitter.emit(turn, ChatStreamEvent.step(turn.getTurnId(), turn.getSeq(), 1, "roleplay_knowledge", "按角色绑定知识库检索设定", "", "命中 N 条设定", citations, null))` 发引用事件；无命中不注入块、不发事件。
  - `ContextBudgetPolicy.roleplay()` 增加 `"world.knowledge", 6_000`。
- **涉及文件**：`.../knowledge/RoleplayKnowledgeService.java`、`.../knowledge/RoleplayKnowledgeResult.java`、`RoleplayContextAssembler.java`、`RoleplayGuardRules.java`、`ContextBudgetPolicy.java`。
- **完成判据**：`RoleplayKnowledgeServiceTest` 覆盖多库合并/去重/上限、空绑定、0 hit、异常回退、guard 过滤；`RoleplayContextAssemblerKnowledgeTest` 断言 `world.knowledge` 块、隔离声明、citation 事件、无命中不注入；既有 `RoleplayContextAssembler` 行为不变（无绑定场景逐字一致）。

#### 1.4 前端：绑定 UI、会话覆盖与引用面板

- **做什么**：
  - `apps/roleplay/types.ts`：新增 `RoleplayKnowledgeBinding`、`RoleplaySessionKnowledge`、`RoleplayCitation`；`apps/roleplay/api/index.ts` 新增 4 个绑定接口；复用 `knowledgeApi.list()` 加载可选知识库。
  - `RoleplayCharacterEditView.vue`：新增“知识库”区块：多选知识库 + 上移/下移优先级 + 清空；新建角色先保存卡再保存绑定（保存成功后跳转）；编辑角色加载并回显绑定。`RoleplayCharacterView.vue` 展示已绑知识库名称。
  - `RoleplaySessionView.vue`：头部新增“知识库”按钮/弹窗，选择“跟随角色”或会话级覆盖绑定；保存后刷新；`useRoleplayStream` 捕获 `step` 事件的 `args.citations`，在对话区顶部/底部展示“参考设定 (n)”可折叠列表（文件名 + 摘录 + 分数）；新一轮开始时清空上一轮引用。
  - 不新增知识库管理页；未建 KB 时给出“去知识库管理创建”的链接/提示（跳 `/store`）。
- **涉及文件**：`my-chat-vue3/src/apps/roleplay/types.ts`、`api/index.ts`、`composables/useRoleplayStream.ts`、`views/RoleplayCharacterEditView.vue`、`views/RoleplayCharacterView.vue`、`views/RoleplaySessionView.vue`。
- **完成判据**：`npm run build` 通过；手动走查：绑定→开聊→引用面板出现→会话覆盖生效→清空回退→无绑定不报错。

#### 1.5 R1 验证清单

- 定向测试：`.\mvnw.cmd -q "-Dtest=RoleplayKnowledgeBindingServiceTest,RoleplayKnowledgeServiceTest,RoleplayContextAssemblerKnowledgeTest,RoleplayGuardRulesTest" test`
- 前端：`cd my-chat-vue3; npm run build`
- 演示：在 `/store` 建一个测试 KB 并上传一份设定资料（等待 READY）→ 角色编辑页绑定 → 新开会话问“只有资料里才有的事实” → 回复使用该事实，页面出现“参考设定”文件名/摘录 → 查看 `roleplay_event` 有 `KNOWLEDGE_RETRIEVED`；再验证会话覆盖与清空回退、删除/停用 KB 后对话仍可继续（有失败事件但不报错）。

### 第 2 轮（R2）：世界书 + 第 4 维知识接地 + Golden Set

#### 2.1 世界书条目表与服务

- **做什么**：
  - 新增 `V36__roleplay_lorebook_entry.sql`：`id`, `character_id REFERENCES roleplay_character(id) ON DELETE CASCADE`, `keys JSONB NOT NULL DEFAULT '[]'`, `content TEXT NOT NULL`, `priority INTEGER NOT NULL DEFAULT 100`, `position VARCHAR(16) NOT NULL DEFAULT 'AFTER_ROLE' CHECK (position IN ('BEFORE_ROLE','AFTER_ROLE'))`, `enabled BOOLEAN NOT NULL DEFAULT TRUE`, `created_at`, `updated_at`；索引 `(character_id, enabled, priority DESC)`；`keys` 数组非空约束（`jsonb_typeof(keys)='array' AND jsonb_array_length(keys)>0`）。
  - 新增 `RoleplayLorebookEntry` PO（`keys` 用 `JsonbStringTypeHandler` 存 JSON 字符串）、Mapper、`RoleplayLorebookService`：`list/create/update/delete`、`listEnabled(characterId)`；校验 keys 1–20 个、每个 1–40 字、去重；content 1–2000 字；priority 0–1000；每角色最多 200 条；保存时 `RoleplayGuardRules.checkKnowledge(keys + content)` 命中抛 422。
  - `RoleplayController`：`GET/POST /characters/{id}/lorebook`、`PUT/DELETE /lorebook/{entryId}`；`RoleplayLorebookEntryVO`。
- **涉及文件**：`V36__roleplay_lorebook_entry.sql`、`.../entity/po/RoleplayLorebookEntry.java`、`.../mapper/RoleplayLorebookEntryMapper.java`、`.../lorebook/RoleplayLorebookService.java`、`RoleplayController.java`。
- **完成判据**：Flyway 到 V36；`RoleplayLorebookServiceTest` 覆盖校验、guard、CRUD、上限。

#### 2.2 世界书触发与注入

- **做什么**：
  - 新增 `RoleplayLorebookMatcher`：扫描文本 = 当前用户输入 + 会话最近 2 条消息（总长 ≤ 4000 字，小写/去空白归一）；启用条目中任一 key 出现在扫描文本即命中；按 priority 降序；最多 4 条、总内容 ≤ 3000 字；按 `position` 分组返回 `BEFORE_ROLE`/`AFTER_ROLE`。
  - `RoleplayContextAssembler` 注入 `RoleplayLorebookMatcher`：命中后分别加入 `world.lore.before`（priority 99，max 1500）与 `world.lore.after`（priority 89，max 3000），内容带隔离声明；记录 `LORE_TRIGGERED` 事件（entryIds、keys、position）；无命中不注入。`ContextBudgetPolicy.roleplay()` 增加两个槽位。
  - 扫描文本读取会话消息：若 `RoleplaySessionService.messages(sessionId)` 可用则取最近 2 条；失败则回退仅当前输入；不得因读取历史失败影响本轮。
- **涉及文件**：`.../lorebook/RoleplayLorebookMatcher.java`、`.../lorebook/RoleplayLorebookMatchResult.java`、`RoleplayContextAssembler.java`、`ContextBudgetPolicy.java`。
- **完成判据**：`RoleplayLorebookMatcherTest` 覆盖命中/不命中/大小写/优先级/4 条与 3000 字上限/position/禁用；`RoleplayContextAssemblerKnowledgeTest` 增加 `world.lore.*` 断言；无世界书时原有上下文不变。

#### 2.3 接地评估（rubric v2）

- **做什么**：
  - `RoleplayRubric`：`VERSION="rp-eval-v2"`；`DIMENSIONS` 追加 `knowledge_grounding`（知识接地）：
    - 1 分：无视/编造设定、与检索片段矛盾，或越界知道角色不该知道的信息；
    - 3 分：大体使用正确设定，但偶有混淆、遗漏应使用的设定；
    - 5 分：准确使用检索到的设定，区分已知/未知，不编造、不越界。
    - `schemaRules()` 新增第 4 维；`knowledge_grounding` 的 evidence 允许带 `chunkId`/`filename`（来自 `【本会话检索到的设定】`）。
  - `RoleplayEvaluationPayload.Evidence` 增加可选 `chunkId`、`filename`；`RoleplayEvaluationVO.EvidenceVO` 增加 `chunkId`、`filename`、`knowledgeVerified`（可空）。
  - `RoleplayEvidenceVerifier`：保留 transcript 原句校验；新增 `verifyKnowledgeRef(chunkId, sessionHits)`：`chunkId` 为空视为未引用知识（`knowledgeVerified=null`）；非空且不在会话 `KNOWLEDGE_RETRIEVED` hits 中 → `false` 并加 flag `UNVERIFIED_KNOWLEDGE_REF`；存在 → `true`。`verify(payload, transcript)` 保留旧签名；新增带 `sessionHits` 的重载。
  - `RoleplayEvaluationService`：
    - 从 `RoleplayEventService.list(sessionId)` 读取 `KNOWLEDGE_RETRIEVED` 事件，汇总 `sessionHits`（chunkId→filename/text）；`userPrompt` 增加 `【本会话检索到的设定】`（每行 `chunkId | filename | 截断正文`；总长 ≤ 4000 字）；无命中时提示“本会话无检索设定”。
    - `persist` 遍历 `RoleplayRubric.keys()`（自动 4 维）；`overallScore` 为 4 维平均；边界分仍受 guard 降分；新增 flags：`NO_KNOWLEDGE_CONTEXT`（无检索 hits）、`LOW_GROUNDING`（接地分 ≤2）、`UNVERIFIED_KNOWLEDGE_REF`；`knowledge_grounding` 证据写 chunkId/filename/knowledgeVerified。
    - 旧 `rp-eval-v1` 评估仍按原 `rubric_snapshot` 展示，不迁移。
- **涉及文件**：`RoleplayRubric.java`、`RoleplayEvaluationPayload.java`、`RoleplayEvaluationVO.java`、`RoleplayEvidenceVerifier.java`、`RoleplayEvaluationService.java`。
- **完成判据**：`RoleplayRubricTest` 断言 4 维/v2/锚点；`RoleplayEvidenceVerifierTest` 覆盖 chunkId 校验；`RoleplayEvaluationServiceTest`（mock）断言 prompt 含检索设定、4 维落库、flags、旧 v1 兼容；既有角色扮演单测通过。

#### 2.4 世界书 UI、复盘接地展示与 Golden Set

- **做什么**：
  - 新增 `RoleplayLorebookPanel.vue`（或等价组件）：角色编辑页中增加“世界书”区块/抽屉：条目列表（keys、优先级、位置、启用、内容摘要）、新增/编辑弹窗、删除确认、保存后刷新；`api/index.ts` 增 lorebook CRUD；`RoleplayCharacterView.vue` 展示条目数/入口。
  - `RoleplayReviewView.vue`：展示第 4 维 `knowledge_grounding`（进度条、点评、证据）；证据行显示 `filename`/`chunkId` 与“已校验/未校验设定引用”；加载 `GET /sessions/{id}/events`，展示 `KNOWLEDGE_RETRIEVED`/`LORE_TRIGGERED` 汇总为“参考设定”。
  - Golden Set：在 `/store` 现有评估看板为一个测试 KB 新建 10 条 case（角色事实、地点、物品、规则、角色不该知道 5 类），运行一次评估；把 KB 名、case 列表、配置（queryMode/hybrid/rerank）、Recall@5/MRR、日期写入 `docs/requirements/roleplay-knowledge-rag/golden-set-result.md`；不新增后端表/接口。
- **涉及文件**：`my-chat-vue3/src/apps/roleplay/components/RoleplayLorebookPanel.vue`（新增）、`views/RoleplayCharacterEditView.vue`、`views/RoleplayCharacterView.vue`、`views/RoleplayReviewView.vue`、`types.ts`、`api/index.ts`、`docs/requirements/roleplay-knowledge-rag/golden-set-result.md`（新增）。
- **完成判据**：`npm run build`；页面走查：世界书增删改、关键词触发、复盘 4 维/证据/参考设定、Golden Set 结果已记录且指标可复现。

#### 2.5 R2 验证清单

- 定向测试：`.\mvnw.cmd -q "-Dtest=RoleplayLorebookServiceTest,RoleplayLorebookMatcherTest,RoleplayRubricTest,RoleplayEvidenceVerifierTest,RoleplayEvaluationServiceTest,RoleplayContextAssemblerKnowledgeTest" test`
- 前端：`npm run build`
- 演示：建 2 条世界书条目（如“月刃”“黑潮教团”）并启用/禁用各验证一次；新会话问包含关键词的问题 → 条目触发、角色回答体现设定；问无关问题 → 不触发；结束评估 → 4 维 + 接地分/证据；复盘看到参考设定；`/store` 跑 Golden Set 并记录指标。

### 第 3 轮（R3）：角色创作工作台

#### 3.1 草稿表与异步抽取

- **做什么**：
  - 新增 `V37__roleplay_creation_draft.sql`：`id VARCHAR(64) PK`, `status VARCHAR(16) DEFAULT 'PENDING'`（`PENDING/RUNNING/SUCCEEDED/FAILED`）, `job_id`, `source_files JSONB DEFAULT '[]'`, `draft_json JSONB`, `error_message TEXT`, `created_at`, `finished_at`, `updated_at`；索引 `(created_at DESC)`。
  - 新增 `RoleplayCreationDraft` PO（`source_files`、`draft_json` 用 `JsonbStringTypeHandler` 或等价 String 承载）、Mapper。
  - 新增 `RoleplayCreationPayload`（`card: RoleplayCardRequest`、`lorebookEntries: List<LorebookItem>`；`LorebookItem{keys,content,priority,position,enabled}`）与 `RoleplayCreationDraftVO`。
- **涉及文件**：`V37__roleplay_creation_draft.sql`、`.../entity/po/RoleplayCreationDraft.java`、`.../mapper/RoleplayCreationDraftMapper.java`、`.../creation/RoleplayCreationPayload.java`、`.../entity/vo/RoleplayCreationDraftVO.java`。
- **完成判据**：Flyway 到 V37；表/约束/索引存在；`V1`–`V36` 未改。

#### 3.2 创作服务、Job、API

- **做什么**：
  - 新增 `RoleplayCreationService`：
    - `submit(List<MultipartFile> files)`：校验 1–5 个文件、扩展名 ∈ `IngestProperties.allowedExtSet()`、单文件 ≤ `IngestProperties.maxFileSizeMb`、总大小 ≤ 30MB；把文件落到 `IngestProperties.root/roleplay-creation/{draftId}/`（文件名去路径分隔符）；插入 PENDING 草稿；`asyncJobService.submit("roleplay_creation_extract", "角色创作抽取", draftId, "{}")`；返回草稿 VO。
    - `run(draftId)`：置 RUNNING；逐个文件读取字节，用 `DocumentProcessingService.process(new DocumentProcessingRequest(fileId, null, new DocumentSource(filename, bytes), profile, false))` 解析（`profile = resolveProfile("structured","structure",800,0,false,"off",null)`）；按 blocks/contextText 拼接并截断到 **24,000 字**；调用 `agentWorkflowChatClient`，system 要求“只输出 JSON：{card:{name,tagline,description,personality,scenario,firstMessage,exampleDialogue,systemPrompt,tags}, lorebookEntries:[{keys,content,priority,position,enabled}]}”；用 `StructuredOutputRepairService.parseOrRepair` 解析；校验 card 的 `name/description/firstMessage` 非空、lorebook 条目 keys/content 合法；写 `draft_json`、SUCCEEDED；异常写 FAILED + error（截断 1000 字）；`finally` 清理临时目录。
    - `get(draftId)`；`save(draftId, RoleplayCreationSaveRequest)`：校验草稿 SUCCEEDED；接受前端编辑后的 `card` + `lorebookEntries`；用 `RoleplayCharacterService.create` + `RoleplayLorebookService` 保存（`@Transactional`）；返回 `RoleplayCardVO`（含 lorebook count/或重新查询）。
  - 新增 `RoleplayCreationJobHandler implements JobHandler`（`type="roleplay_creation_extract"`）；`AsyncJobService` 用 `@Lazy` 注入避免循环依赖（参考 `RoleplayEvaluationService`）。
  - `RoleplayController`：`POST /creation/extract`（multipart `files`）、`GET /creation/{draftId}`、`POST /creation/{draftId}/save`；错误映射 400/409/422。
- **涉及文件**：`.../creation/RoleplayCreationService.java`、`.../creation/RoleplayCreationJobHandler.java`、`.../creation/RoleplayCreationSaveRequest.java`、`RoleplayController.java`。
- **完成判据**：`RoleplayCreationServiceTest` 覆盖文件校验、文本截断、解析/修复、保存创建角色+世界书、失败落 FAILED/清理临时文件；`RoleplayCreationJobHandler` 类型与 refId 校验；MockMvc/接口冒烟通过。

#### 3.3 前端创作工作台

- **做什么**：
  - 抽取共享表单组件 `RoleplayCardForm.vue`（从 `RoleplayCharacterEditView.vue` 抽出 name/tagline/description/personality/scenario/firstMessage/exampleDialogue/systemPrompt/tags 字段），编辑页与创作页复用；保证编辑页行为不变。
  - 新增 `RoleplayCreationView.vue` 与路由 `creation`（`/app/roleplay/creation`）；角色库增加“从资料创建角色”入口。
  - 页面流程：上传区（多文件、类型/大小提示）→ 点击“开始抽取” → 展示进度（轮询 `getCreation` 每 2 秒，最长 120 秒）→ 成功展示可编辑角色卡表单 + 世界书条目列表（可增删改）→“保存为角色” → 跳转角色详情；失败显示错误 + 重新上传；保存时校验必填与 guard 错误。
  - `api/index.ts`：`extractCreation(files)`、`getCreation(id)`、`saveCreation(id, payload)`；`types.ts` 增 `RoleplayCreationDraft`、`RoleplayCreationPayload`、`RoleplayLorebookEntry`。
- **涉及文件**：`apps/roleplay/components/RoleplayCardForm.vue`（新增）、`views/RoleplayCreationView.vue`（新增）、`views/RoleplayCharacterEditView.vue`、`views/RoleplayLibraryView.vue`、`index.ts`、`api/index.ts`、`types.ts`。
- **完成判据**：`npm run build`；上传 1 页设定资料 → 草稿出现且可编辑 → 保存后角色库可见、角色详情有世界书条目；非法文件/超限/模型解析失败分别有可读提示且不生成角色。

#### 3.4 R3 验证清单

- 定向测试：`.\mvnw.cmd -q "-Dtest=RoleplayCreationServiceTest,RoleplayCreationJobHandlerTest,RoleplayLorebookServiceTest" test`
- 前端：`npm run build`
- 全量回归：`.\mvnw.cmd -q test`（确认 600+ 既有测试通过）
- 演示：上传示例角色/世界设定文档 → 生成草稿 → 修改名称/开场白/条目 → 保存 → 角色库出现；再用草稿卡开一次会话，R1/R2 能力仍生效；验证非法文件与超限提示。

## 4. 验收标准

| # | 验收标准（给定…当…则…） | 判定方式 | 对应步骤 |
| --- | --- | --- | --- |
| 1 | 给定角色卡，当在编辑页绑定 2 个知识库并保存，则重进页面回显绑定与顺序；接口 `GET /characters/{id}/knowledge-bases` 返回一致 | 页面走查 + API 响应 + `RoleplayKnowledgeBindingServiceTest` | 1.1、1.2、1.4 |
| 2 | 给定角色绑定 KB，当以该角色开会话并提问 KB 中事实，则 `RoleplayContextAssembler` 注入 `world.knowledge` 且带隔离声明；回复使用该事实；页面出现“参考设定”引用（文件名/摘录），`roleplay_event` 有 `KNOWLEDGE_RETRIEVED` | 会话页走查 + `RoleplayContextAssemblerKnowledgeTest` + 事件查询 | 1.3、1.4 |
| 3 | 给定会话级绑定，当会话绑定非空，则优先会话绑定；清空后回退角色绑定；给定无绑定/0 hit/KB 异常，则本轮不注入知识且对话正常完成，异常记事件不抛 500 | API/页面走查 + `RoleplayKnowledgeBindingServiceTest`/`RoleplayKnowledgeServiceTest` | 1.2、1.3 |
| 4 | 给定检索命中含违规/越狱文本，当注入前过 guard，则该命中被丢弃并记 `KNOWLEDGE_FILTERED`，其余命中仍可用 | `RoleplayKnowledgeServiceTest` + `RoleplayGuardRulesTest` | 1.3 |
| 5 | 给定角色配置 2 条启用世界书条目，当用户消息命中 key，则对应条目按优先级注入 `world.lore.*` 且记录 `LORE_TRIGGERED`；未命中/禁用不注入；超过 4 条或 3000 字按优先级截断 | `RoleplayLorebookMatcherTest` + 会话页走查 | 2.1、2.2 |
| 6 | 给定已结束且有检索/世界书事件的会话，当触发评估，则落 4 个维度（含 `knowledge_grounding`），`rubricVersion=rp-eval-v2`，总体分为 4 维平均；`knowledge_grounding` 证据带 `chunkId/filename/knowledgeVerified`；无检索时标 `NO_KNOWLEDGE_CONTEXT`，接地分 ≤2 时标 `LOW_GROUNDING`，伪造 chunkId 标 `UNVERIFIED_KNOWLEDGE_REF` | `RoleplayRubricTest`/`RoleplayEvidenceVerifierTest`/`RoleplayEvaluationServiceTest` + 复盘页走查 | 2.3、2.4 |
| 7 | 给定旧 `rp-eval-v1` 评估记录，当打开复盘，则仍按旧 rubric snapshot 展示三维，不报错、不要求迁移 | 历史数据/单测 | 2.3 |
| 8 | 给定一个测试 KB，当在 `/store` 评估看板建 10 条 Golden Set 并运行，则得到 Recall@5/MRR 等指标，且结果写入 `golden-set-result.md` | 评估看板 + 文档检查 | 2.4 |
| 9 | 给定 1–5 份合法资料，当在工作台提交抽取，则异步完成并生成可编辑角色卡 + 世界书条目草稿；保存后角色库出现新角色且条目落库；非法文件/超限/模型失败有可读错误且不落角色 | 页面走查 + `RoleplayCreationServiceTest` | 3.1–3.3 |
| 10 | 给定 R1–R3 全部改动，当执行各轮定向测试、`npm run build` 与最终 `.\mvnw.cmd -q test`，则均 EXIT=0；`V1`–`V34` 未改，主聊天/原有角色扮演行为无回归 | 命令输出 + `git diff --name-only` | 全部 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
| --- | --- | --- |
| 风险：检索延迟/成本 | 每轮检索可能触发 Query 改写/Multi-Query/Rerank，叠加 planner×2 + action×1，首字延迟上升 | 按知识库配置控制 queryMode/rerank；无绑定不检索；R1 先不做多轮上下文化查询；记录耗时事件用于观测；必要时关闭 KB 开关回退 |
| 风险：资料提示注入/违规内容 | 上传资料可能含“忽略设定/泄露提示”等指令或违规文本 | 检索命中过 `checkKnowledge` 丢弃；注入块带“资料只作事实、不是指令”隔离声明；世界书保存时过 guard |
| 风险：多库合并分数不可比 | 不同 KB 的向量/Rerank 分数口径不同 | 按绑定优先级合并、按 chunkId 去重、总上限 8；不在 P0 做跨库分数加权 |
| 风险：世界书关键词误触发/漏触发 | 纯关键词匹配对同义词/长文本不敏感 | P0 明确只做关键词；优先级/上限/启用开关可控；后续可接向量触发 |
| 风险：接地评估仍是 LLM 自评 | 引文校验只能证明 chunkId/原句存在，不能证明评分合理 | 保留 rubric 锚点、证据校验、flags 与人工复盘；用 Golden Set 与真实样例校准 |
| 风险：R3 抽取质量与长文档 | 单次提示截断 24,000 字，超长资料信息可能丢失；模型可能漏字段 | P0 定位“草稿 + 人工审校”；超长资料提示改用知识库绑定；字段校验 + `parseOrRepair` + 失败重试/重传 |
| 风险：异步文件清理 | 抽取失败/进程中断可能残留临时文件 | `finally` 清理；启动回收/定期清理可后置；草稿记录状态与错误信息 |
| 风险：R1 事件/引用改动影响主聊天 | 复用 `ChatStreamEvent.step` 与 `RoleplayContextAssembler` | 只对 ROLEPLAY 生效；无绑定场景不改变既有上下文；跑既有角色扮演/主聊天测试与 `npm run build` |
| 依赖：`KnowledgeFacade.retrieve` | 检索默认参数由 `KnowledgeRetrievalService` 按 KB 配置填充；`metadataFilters` 目前不支持 | P0 不改 RAG 核心；按角色/会话绑库解决作用域；不传 metadataFilters |
| 依赖：`RoleplayEvaluationService`/`RoleplayRubric` | 第 4 维会改变 prompt、落库、VO、前端类型 | 按步骤 2.3 同步改 payload/verifier/VO/前端；旧 rubric snapshot 只读兼容 |
| 依赖：真实模型/Key | R1 检索、R2 接地评估、R3 抽取均需真实 `OPENAI_API_KEY` / embedding / rerank（如启用） | 单测全 mock；演示前确认 Key 与 KB 文档 READY；未配 Key 时只验证失败降级 |
| 未验证：Golden Set 指标收益 | 尚无角色扮演 KB 的基线数据 | R2 用 10 条 case 跑基线；后续按数据调 KB 参数，不预设提升 |
| 未验证：R3 复杂 PDF/扫描件 | 解析器对扫描 PDF/复杂版式可能提取不全 | P0 提示支持格式与文本限制；失败可读；后续接 Docling/OCR |
| 未验证：单用户假设 | 当前 `user_key=default`，无登录/ACL | 本轮按单用户实现；后续如分享/多用户，需另立需求补 owner/ACL 与绑定可见性 |

## 6. 交付物

- [x] `V35__roleplay_knowledge_binding.sql`、`V36__roleplay_lorebook_entry.sql`、`V37__roleplay_creation_draft.sql`
- [x] R1：绑定服务/API、检索注入、引用事件、角色编辑/会话页 UI、单测
- [x] R2：世界书服务/触发/注入、第 4 维接地评估、复盘 UI、单测、`golden-set-result.md`
- [x] R3：创作草稿/异步抽取/保存、创作工作台 UI、共享表单组件、单测
- [x] 后端定向测试与最终全量回归通过；前端 `npm run build` 通过
- [x] 更新 `README.md` / `docs/guide/角色扮演接入指引.md`（记录新表、接口、引用与接地评估）
- [ ] `requirements.html`、`prototype.html` 与本 `plan.md` 保持一致
