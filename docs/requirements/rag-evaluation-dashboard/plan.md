# RAG 离线检索评估机制与知识库评估看板

- **类别**：新增功能
- **分类判据**：知识库已有入库、召回测试与结构化检索能力，但 RAG 评估集、指标计算、运行历史/对比与评估看板均从未提供，属于从 0 到 1 新增。
- **状态**：可执行
- **关联需求文档**：`requirements.html`
- **关联原型**：`prototype.html`（一次性交互/视觉验证物，不进入生产代码）

## 1. 问题陈述

当前知识库升级前只有人工“召回测试”，缺少可复现的 Golden Set、检索侧量化指标（Recall@K / Precision@K / MRR / NDCG@K）、异步运行历史与基线对比能力，也没有前端看板。知识库即将承接多场景并进行父子块、混合检索、Rerank 等优化；没有评估基线就无法判断优化是否有效或造成场景退化。

**成功判据**：在知识库管理页 `/store` 的“评估”视图中，用户可以维护/导入导出评估用例、从当前知识库分段中选择期望 chunk、按指定 topK/阈值异步运行检索评估、查看汇总指标与单题命中明细、选择两次历史运行对比指标变化；结果落库可复现，生成侧仅预留字段，现有知识库与召回测试行为不受影响。

## 2. 范围

**覆盖**

- 新增 Flyway `V27__rag_evaluation.sql`：`rag_eval_case`、`rag_eval_run`、`rag_eval_case_result` 三张表，不改现有表。
- 在 `com.mychat.service.knowledge.api` 增加评估公开契约与 `RagEvaluationFacade`；在 `service.knowledge.eval` 增加评估服务、纯指标计算器、异步任务 Handler；新增适配器 Controller。
- 扩展 `DocumentChunkItemView` 增加 `chunkId`，供前端选择期望命中 chunk。
- 实现用例 CRUD、JSON 导入导出、异步评估运行、运行历史/详情、同知识库两次运行对比、失败/过期运行回收。
- 前端在知识库管理页 `/store` 内新增“评估”主视图与 `RagEvaluationPanel` 看板组件，不新增路由/大厅入口。
- 后端指标与接口单测、前端 `npm run build`、页面走查。

**明确不做**

- 不计算或展示生成侧 RAGAS 四维指标（仅建可空预留字段）。
- 不做线上采样、聊天反馈/采用率、定时自动评估、邮件通知。
- 不做多知识库联合评估或跨库对比。
- 不实现父子块、混合检索、Rerank 等检索算法改造；评估复用当前结构化向量检索路径。
- 不修改现有知识库/文档/向量表结构，不改现有召回测试、聊天、Agent 行为；不升级依赖；不做登录态/租户/权限隔离。
- 不修改其他前端页面、路由或大厅卡片。

## 3. 实施步骤

1. **扩展公开契约与评估接口定义**
   - 做什么：
     - `DocumentChunkItemView` 增加 `String chunkId`；`DocumentChunkService.listByDocumentId` 填充 `row.getId()`。
     - `KnowledgeJobs` 增加 `RAG_EVAL_RUN = "rag_eval_run"`。
     - 在 `com.mychat.service.knowledge.api` 新增：
       - `RagEvaluationFacade`：`listCases(kbId)`、`createCase(command)`、`updateCase(id, command)`、`deleteCase(id)`、`exportCases(kbId)`、`importCases(command)`、`startRun(command)`、`listRuns(kbId)`、`getRun(runId)`、`compareRuns(baseRunId, targetRunId)`、`failStaleRunsForFailedJobs()`。
       - DTO/命令：`RagEvalExpectedChunk`（`chunkId` 必填，`documentId/filename/position` 由后端回填）、`SaveRagEvalCaseCommand`（`kbId`、`query`、`groundTruthAnswer`、`expectedChunks`）、`RagEvalCaseView`、`RagEvalCaseImportItem`（`query`、`groundTruthAnswer`、`expectedChunks`）、`RagEvalCaseExportView`（`kbId/kbName/metricVersion/exportedAt/cases`）、`RagEvalCaseImportCommand`（`kbId/cases`）、`RagEvalImportResultView`、`StartRagEvalRunCommand`（`kbId/topK/similarityThreshold`）、`RagEvalRunSummaryView`、`RagEvalCaseResultView`、`RagEvalRunDetailView`（`run/configSnapshot/results`）、`RagEvalMetricDelta`（`base/target/delta`）、`RagEvalRunCompareView`。
     - 指标版本常量 `RagRetrievalMetrics.VERSION = "rag-eval-v1"`（放在内部分析组件）。
   - 涉及文件：`service/knowledge/api/**`、`service/knowledge/DocumentChunkService.java`。
   - 完成判据：契约类可编译；现有 `DocumentChunkServiceTest` 仍通过且分段响应新增 `chunkId`。

2. **新增评估表与持久层**
   - 做什么：
    - 新建 `V27__rag_evaluation.sql`（位于 `src/main/resources/db/migration/`），按 V22 的 `TIMESTAMP` 口径与 V1 风格编写：
       - `rag_eval_case`：`id VARCHAR(64) PK`、`kb_id VARCHAR(64) NOT NULL REFERENCES knowledge_base(id) ON DELETE CASCADE`、`query TEXT NOT NULL`、`ground_truth_answer TEXT`、`expected_chunks JSONB NOT NULL DEFAULT '[]'::jsonb`、`created_at/updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`；索引 `(kb_id, created_at)`；约束 query 非空。
       - `rag_eval_run`：`id PK`、`kb_id` 外键级联、`job_id VARCHAR(64)`、`status VARCHAR(16) NOT NULL DEFAULT 'PENDING'`（CHECK `PENDING/RUNNING/SUCCEEDED/FAILED`）、`strategy_id VARCHAR(32) NOT NULL DEFAULT 'vector'`、`top_k INTEGER NOT NULL`、`similarity_threshold DOUBLE PRECISION NOT NULL`、`metric_version VARCHAR(32) NOT NULL DEFAULT 'rag-eval-v1'`、`config_snapshot JSONB NOT NULL DEFAULT '{}'::jsonb`、`case_count INTEGER NOT NULL DEFAULT 0`、`recall_at_k/precision_at_k/mrr/ndcg_at_k DOUBLE PRECISION`、生成侧预留可空列 `faithfulness/answer_relevancy/context_relevancy/context_recall DOUBLE PRECISION`、`error_message TEXT`、`created_at/started_at/finished_at/updated_at TIMESTAMP`；索引 `(kb_id, created_at DESC)`、`job_id`。
       - `rag_eval_case_result`：`id PK`、`run_id VARCHAR(64) NOT NULL REFERENCES rag_eval_run(id) ON DELETE CASCADE`、`case_id VARCHAR(64)`（逻辑引用、不建外键）、`sequence_no INTEGER NOT NULL DEFAULT 0`、`query TEXT NOT NULL`、`ground_truth_answer TEXT`、`expected_chunks JSONB NOT NULL DEFAULT '[]'::jsonb`、`hits JSONB NOT NULL DEFAULT '[]'::jsonb`、`hit_count INTEGER NOT NULL DEFAULT 0`、`matched_chunk_ids JSONB NOT NULL DEFAULT '[]'::jsonb`、`missed_chunk_ids JSONB NOT NULL DEFAULT '[]'::jsonb`、`recall_at_k/precision_at_k/reciprocal_rank/ndcg_at_k DOUBLE PRECISION NOT NULL DEFAULT 0`、`generation_scores JSONB NOT NULL DEFAULT '{}'::jsonb`（生成侧预留）、`error_message TEXT`、`created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`；索引 `(run_id, sequence_no)`。
     - 新建 `V28__rag_eval_run_active_index.sql`：为 `rag_eval_run` 增加部分唯一索引 `uq_rag_eval_run_active_kb (kb_id) WHERE status IN ('PENDING','RUNNING')`，保证同库并发提交不会产生多个进行中运行。
     - 新增实体 `com.mychat.entity.po.RagEvalCase`、`RagEvalRun`、`RagEvalCaseResult`，使用 `JsonbListTypeHandler`（列表列）与 `JsonbMapTypeHandler`（`config_snapshot` / `generation_scores`），时间字段按项目 `@JsonFormat` / MyBatis-Plus fill 约定。
     - 在 `com.mychat.mapper` 新增 `RagEvalCaseMapper`、`RagEvalRunMapper`、`RagEvalCaseResultMapper`（`@Mapper extends BaseMapper<>`，复用现有 `@MapperScan`，不改 `Application.java`）。
   - 涉及文件：`src/main/resources/db/migration/V27__rag_evaluation.sql`、`entity/po/RagEval*.java`、`mapper/RagEval*Mapper.java`。
   - 完成判据：新实体/Mapper 可编译；迁移 SQL 可在本地 PostgreSQL/Flyway 启动时成功执行，旧表结构无变化。

3. **实现检索侧指标计算与测试**
   - 做什么：新增 `com.mychat.service.knowledge.eval.RagRetrievalMetrics`：
     - `CaseMetrics` record（`recallAtK/precisionAtK/mrr/ndcgAtK`）。
     - `evaluate(Collection<String> expectedChunkIds, List<RetrievalHit> hits, int k)`：`matched` 为 top-K 命中中 `chunkId ∈ expected` 的数量；`recall = matched / |expected|`；`precision = matched / k`；`mrr = 首个命中位置倒数`；`ndcg = DCG / IDCG`（相关度二值 1/0；DCG=Σ rel_i/log2(i+1)，i 从 1 计；IDCG 取 `min(|expected|, k)` 个理想位置）；`k<=0` 或期望为空返回全 0；命中列表不足 K 时仍按 K 计算 precision/IDCG。
     - `average(List<CaseMetrics>)` 算术平均；全部相同约束。
   - 涉及文件：`service/knowledge/eval/RagRetrievalMetrics.java`、`src/test/java/com/mychat/service/knowledge/eval/RagRetrievalMetricsTest.java`。
   - 完成判据：单测覆盖全命中、部分命中、排序/MRR、NDCG 排序折扣、K 截断/命中不足 K、无命中、空输入，全部通过。

4. **实现评估服务、异步任务与启动回收**
   - 做什么：
     - 新增 `com.mychat.service.knowledge.eval.RagEvaluationService implements RagEvaluationFacade`（`@Service`），注入 `RagEvalCaseMapper/RagEvalRunMapper/RagEvalCaseResultMapper`、`KnowledgeBaseMapper`、`DocumentChunkMapper`、`DocumentMetaMapper`、`KnowledgeFacade`、`AsyncJobMapper`、`ObjectMapper`、`@Lazy AsyncJobService`（避免与 JobHandler 形成构造循环）。
     - 用例管理：
       - `listCases(kbId)` 校验 kbId 非空，按 `created_at ASC, id ASC` 返回；`createCase`/`updateCase` 校验知识库存在、query 去空白非空且 ≤1000 字、`expectedChunks` 至少 1 个、`chunkId` 不重复且每个 chunk 存在于 `document_chunk` 且属于该 kb；通过 `DocumentMetaMapper` 补全 filename，基于 `document_chunk.position` 保存规范 `expectedChunks` JSON；update 不允许改变 kbId（若命令带不同 kbId 报 400）。
       - `deleteCase` 不存在报“评估用例不存在”；用例删除不影响历史运行结果（快照保存在 result 表）。
       - `exportCases(kbId)` 校验库存在，返回含 `kbId/kbName/metricVersion/exportedAt/cases` 的导出对象；`importCases(command)` 先校验库存在、cases 非空、逐条按 create 规则校验（任一条非法整体 400，不落库），全部通过后 `@Transactional` 批量插入并返回 `{kbId, imported}`。
     - 运行提交/执行：
       - `startRun(command)` 校验库存在、用例非空（否则“评估集为空，请先添加评估用例”）；topK/阈值未传用库设置，调用 `KnowledgeBaseSettings.validate(DEFAULT_CHUNK_SIZE, DEFAULT_CHUNK_OVERLAP, topK, threshold)`；若该库已有 `PENDING/RUNNING` 运行则拒绝“该知识库已有评估任务进行中”；构造 `configSnapshot`（`kbId/kbName/topK/similarityThreshold/strategyId/scope/metricVersion/caseCount`）；插入 `rag_eval_run` PENDING，提交异步任务 `KnowledgeJobs.RAG_EVAL_RUN`（title `RAG 评估：<kbName>`，refId=runId，payload `{}`），保存 jobId 返回摘要；提交失败则把运行标 FAILED 并抛错。
       - 新增 `RagEvalJobHandler implements JobHandler`（位于 `service.knowledge.eval`），`type()` 返回 `KnowledgeJobs.RAG_EVAL_RUN`，`execute` 校验 `refId` 并调用 `service.executeRun(runId)`。
       - `executeRun(runId)`：不存在抛错；终态直接返回；标 RUNNING + startedAt；加载该库用例（顺序 `created_at ASC, id ASC`）；为空则标 FAILED“评估集为空”；否则逐题构造 `RetrievalRequest`（`kbId/query/topK/similarityThreshold/scope=VECTOR/strategyId="vector"`）调用 `knowledgeFacade.retrieve(request)`（不走向量 0 hit 的目录兜底），计算 `RagRetrievalMetrics.evaluate`；写入 `rag_eval_case_result`（题目/答案/期望 chunk/hits 快照、`hitCount`、`matchedChunkIds`、`missedChunkIds`、四项指标、`sequenceNo`、`generationScores={}`）；全部完成后求平均写回 `rag_eval_run` 的 4 项汇总指标、`caseCount`、`status=SUCCEEDED`、`finishedAt`、`updatedAt`；任一步异常则把运行标 FAILED（错误信息截断至 1000 字）并抛出异常，使异步任务 FAILED 以触发 SSE 失败通知。
       - `listRuns(kbId)` 按 `created_at DESC`；`getRun(runId)` 返回摘要 + 解析后的 `configSnapshot` + 按 `sequence_no ASC` 的单题结果（hits 转回 `RetrievalHit` 列表）；`compareRuns(baseRunId,targetRunId)` 校验两者存在、同 kbId、均为 SUCCEEDED，计算四项 `delta = target - base`（空值按 0 计）。
       - `failStaleRunsForFailedJobs()`：参考 `DocumentIngestService.failDocumentsForFailedIngestJobs()`，查询 `async_job` 中 `job_type=rag_eval_run AND status=FAILED` 的 refId，将对应 `rag_eval_run` 中 `PENDING/RUNNING` 标为 FAILED（错误“任务超时或进程中断”，补 finishedAt/updatedAt），返回更新条数。
       - `failInterruptedRunsOnStartup()`：启动时把所有残留 PENDING/RUNNING 运行直接标为 FAILED（覆盖进程重启或 `job_id` 为空等任务表无法回收的情况）；`startRun` 在活跃运行检查前先回收已无有效任务的运行，并通过唯一索引冲突映射为业务错误。
     - 扩展 `StaleJobRecovery` 注入 `RagEvaluationFacade` 并调用 `failInterruptedRunsOnStartup()`，日志输出回收数量。
   - 涉及文件：`service/knowledge/eval/RagEvaluationService.java`、`service/knowledge/eval/RagEvalJobHandler.java`、`job/StaleJobRecovery.java`、测试 `RagEvaluationServiceTest.java`。
   - 完成判据：单测覆盖用例校验/导入导出一致性、异步提交（mock AsyncJobService）、executeRun 结果与聚合指标、失败标记、对比校验与差值、过期回收；相关测试通过。

5. **新增评估 HTTP 适配器接口**
   - 做什么：新增 `com.mychat.controller.RagEvaluationController`，`@RequestMapping("/ai/knowledge-base/eval")`，只依赖 `RagEvaluationFacade`：
     - `GET /cases?kbId=`
     - `POST /cases`（body `SaveRagEvalCaseCommand`）
     - `PUT /cases/{id}`（body `SaveRagEvalCaseCommand`）
     - `DELETE /cases/{id}`
     - `GET /cases/export?kbId=`
     - `POST /cases/import`（body `RagEvalCaseImportCommand`）
     - `POST /runs`（body `StartRagEvalRunCommand`）
     - `GET /runs?kbId=`
     - `GET /runs/{runId}`
     - `GET /runs/compare?baseRunId=&targetRunId=`
     - 统一 `Result` 包装：`IllegalArgumentException` 返回 `Result.fail(400, msg)`；其他异常记录日志并返回 500；与现有 Controller 风格一致。
   - 涉及文件：`controller/RagEvaluationController.java`、测试 `controller/RagEvaluationControllerTest.java`（或评估接口测试，覆盖成功与 400 映射）。
   - 完成判据：Controller 编译、测试通过；接口路径与请求/响应字段与前端契约一致。

6. **前端评估看板与知识库页接入**
   - 做什么：
     - 类型扩展：`types/knowledgeStore/types.ts` 的 `DocumentChunkItem` 增加 `chunkId: string`；`KnowledgeRetrieveHit` 增加可选 `chunkId/kbId/parentId/kind/rank` 以匹配现有后端新增字段。新建 `types/knowledgeStore/evaluation.ts` 对齐评估 API 类型。
     - 新建 `api/knowledgeEval.ts`：用 `ragClient` 封装上述 10 个评估接口（GET/POST/PUT/DELETE、params/body）。
     - 修改 `views/knowledgeStore/KnowledgeStore.vue`：
       - `mainView` 改为 `'docs' | 'retrieve' | 'eval'`；顶栏“召回测试”旁新增“评估”按钮（Element Plus 图标如 `DataAnalysis`），未选知识库禁用，激活时高亮；切库仍回到文档表并清理评估状态。
       - 内容区新增 `mainView === 'eval'` 分支渲染 `<RagEvaluationPanel :kb="currentKb" />`；其余文档表/召回测试模板与逻辑不变。
     - 新建 `views/knowledgeStore/components/RagEvaluationPanel.vue`（可拆子组件，如评估用例弹窗/运行详情抽屉），实现：
       - **评估集区**：用例表（问题、标准答案、期望 chunk 标签、更新时间、编辑/删除）、新增/编辑弹窗（query 上限 1000；标准答案可选；文档下拉加载当前库文档，按文档加载分段并勾选期望 chunk，支持跨文档保留已选集合，展示 filename/position/摘要/正文预览；保存前至少选 1 个 chunk）、导出 JSON（下载 `rag-eval-<kbName>.json`，格式与导入一致）、导入 JSON（读取文件内容解析并调用导入接口，成功后刷新列表并提示导入数量，失败提示后端校验信息）。
       - **运行与控制区**：topK（1–20）/阈值（0–1）输入，默认取当前知识库设置并在切库时重置；显示当前库是否已有进行中运行；“运行评估”调用启动接口，PENDING/RUNNING 时轮询 `getRun`（约 2s）并在终态刷新历史/详情；监听 `notifyStore.onJobTerminal` 中 `jobType === 'rag_eval_run'` 触发刷新，组件卸载时清理轮询与订阅。
       - **指标看板区**：最新/选中运行的四项 KPI 卡片（Recall@K、Precision@K、MRR、NDCG@K）与用例数/状态；运行历史表（时间、状态、topK/阈值、用例数、四项指标、操作：查看详情/选择对比）；支持勾选两次已完成运行后调用对比接口，展示基准/目标/差值（正负变化用颜色区分）；仅允许同知识库对比。
       - **运行详情**：抽屉/弹窗展示配置快照（topK、阈值、策略、指标版本、任务 ID）、汇总指标、单题结果列表（问题、命中数、四项指标、命中/遗漏期望 chunk）；展开单题查看按 rank 排序的命中（文件名、chunkId、分数、摘要/片段文本）与期望 chunk 对照。
       - 复用 Element Plus 组件与 `src/styles` 主题风格（简洁、高信息密度、少留白）；不引入新依赖；不使用新路由。
   - 涉及文件：`views/knowledgeStore/KnowledgeStore.vue`、`views/knowledgeStore/components/RagEvaluationPanel.vue`（及可选子组件）、`api/knowledgeEval.ts`、`types/knowledgeStore/types.ts`、`types/knowledgeStore/evaluation.ts`。
   - 完成判据：`cd my-chat-vue3; npm run build` 通过；页面走查完成核心闭环且无控制台错误、顶栏在 1280 宽度下不严重挤压/溢出。

7. **文档更新与整体验证**
   - 做什么：在 `docs/my-chat项目介绍.md` 增加 RAG 评估模块说明（三张表/API/指标口径/前端入口），把 Flyway 历史补充 V27；执行后端新增测试 + 现有知识库/相关测试、前端构建与浏览器走查。
   - 涉及文件：`docs/my-chat项目介绍.md`、上述代码与测试。
   - 完成判据：文档与实现一致；后端测试命令通过、`npm run build` 通过；走查步骤全部通过。

## 4. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
| --- | --- | --- | --- |
| 1 | 给定知识库与已就绪文档分段，当新增/编辑/删除评估用例并选择期望 chunk，则用例持久化且列表返回规范 chunk 快照；query 为空/超长、期望 chunk 为空、chunk 不属于该库或重复时返回 400 且不落库 | 后端单元测试 + curl/页面操作 | 步骤 1、2、4、5 |
| 2 | 给定已有评估用例，当导出 JSON 后删除并重新导入，则用例内容可恢复；导入中存在非法用例时整体失败且不新增任何用例 | 后端单元测试 + 页面导出/导入走查 | 步骤 4、5、6 |
| 3 | 给定评估用例与 topK/阈值，当启动评估，则创建 PENDING 运行并异步执行；完成后历史/详情展示四项指标与单题命中；运行保存实际参数快照；指标计算符合公式（如期望 2 chunk、topK=5、命中位于第 2/4 位时 Recall=1、Precision=0.4、MRR=0.5，NDCG 符合 DCG/IDCG） | `RagRetrievalMetricsTest`、`RagEvaluationServiceTest`、接口测试/SQL 检查 | 步骤 2、3、4、5 |
| 4 | 给定同知识库两次已完成运行，当调用/使用运行对比，则返回四项指标基准值、目标值与 `target-base` 差值；跨知识库或未完成运行对比返回 400 | 后端单元测试 + 页面选择两次运行对比 | 步骤 4、5、6 |
| 5 | 给定 `rag_eval_run` 异步任务失败/进程中断，当执行启动回收，则仍处于 PENDING/RUNNING 的运行被标为 FAILED 并记录错误，页面不再永久转圈 | `RagEvaluationServiceTest` 针对回收逻辑测试 + 代码检查 `StaleJobRecovery` 调用 | 步骤 4 |
| 6 | 给定知识库管理页 `/store`，当选择知识库并点击“评估”，则可在页内完成“维护/导入评估集 → 选择 chunk → 异步运行 → 查看汇总与单题明细 → 两次运行对比”；未选知识库时按钮禁用；现有文档表/召回测试/其他页面不变 | 浏览器走查 + `cd my-chat-vue3; npm run build` | 步骤 6、7 |
| 7 | 给定后端代码，新增指标/服务/接口单测通过，现有知识库与相关模块测试不回归 | `cd my-chat-server; .\mvnw.cmd -q -Dtest=RagRetrievalMetricsTest,RagEvaluationServiceTest,RagEvaluationControllerTest,KnowledgeRetrievalServiceTest,DocumentChunkServiceTest test`；并执行现有相关回归测试/编译 | 步骤 1–5、7 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
| --- | --- | --- |
| 风险 | 历史向量段 ID 与 `document_chunk.id` 不一致时，期望 chunk 无法命中 | 评估走 `KnowledgeFacade.retrieve` 返回的 `chunkId`（向量段 ID）；走查确认旧文档需重新向量化；在文档/评估提示中说明 |
| 风险 | 评估应用相似度阈值导致 0 命中，用户误以为是 bug | 界面明确展示每次运行的 topK/阈值与快照；默认取知识库设置且允许覆盖 |
| 风险 | 用例编辑/删除影响历史结果可复现性 | 结果表保存题目/答案/期望 chunk/hits 快照，历史只读快照；不依赖当前用例表 |
| 风险 | JSONB 与 TypeHandler 序列化类型不一致（List<Map> 转 DTO） | 服务层统一用 Jackson `ObjectMapper.convertValue` 做 List<Object>/Map 与契约 DTO 转换；单测覆盖往返 |
| 风险 | 异步提交与 JobHandler 形成 Spring 循环依赖 | `RagEvaluationService` 使用 `@Lazy AsyncJobService`（与 `DocumentIngestService`/`RoleplayEvaluationService` 同模式）；`SpringBeanConstructorContractTest`/启动冒烟验证 |
| 风险 | 任务失败或进程中断导致运行长期 PENDING/RUNNING | 执行异常标记 FAILED；`StaleJobRecovery` 调用 `failStaleRunsForFailedJobs` |
| 风险 | `/store` 顶栏按钮增多在 1280 宽度挤压 | 走查截图；必要时调整 `.top-actions` flex-wrap/gap 或按钮样式，不改其他页面 |
| 依赖 | 现有 `KnowledgeFacade.retrieve`、`RetrievalHit.chunkId`、文档/分段接口 | 已具备；仅扩展分段 `chunkId` 字段 |
| 依赖 | 现有异步任务机制 `AsyncJobService/JobHandler/JobEventHub` 与前端 `notifyStore` | 复用 `rag_eval_run`，不新建任务系统 |
| 依赖 | Flyway V26 为当前最新，PostgreSQL 启动时自动执行 V27 | 实施后重启后端使迁移生效；走查前确认知识库有 READY 文档与向量（必要时上传测试文档并清理） |
| 未验证 | 当前运行实例中暂无知识库数据 | 页面走查前创建临时知识库/文档或使用已有数据，完成后可清理 |

## 6. 交付物

- [ ] `V27__rag_evaluation.sql` 与 3 个实体/Mapper
- [ ] 评估契约/指标计算/服务/JobHandler/Controller/回收接入
- [ ] `DocumentChunkItemView` 增加 `chunkId`（含现有测试兼容）
- [ ] 前端评估 API/类型/`RagEvaluationPanel`/知识库页接入
- [ ] 新增后测与现有回归验证
- [ ] `docs/my-chat项目介绍.md` 已更新
- [ ] `requirements.html`、`prototype.html` 已同步
