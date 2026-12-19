# RAG 知识库可开关、可调配置的混合检索

- **类别**：新增功能
- **分类判据**：Gate 3 命中「从未提供」——现有检索链路只有向量召回，系统没有关键词/全文召回与多路融合能力。
- **状态**：可执行
- **关联需求文档**：`requirements.html`
- **关联原型**：`prototype.html`

## 1. 问题陈述

现有知识库检索只有 pgvector 向量召回，问句与文档措辞差异大或用户输入产品型号、法规编号、专有名词、中文短词时，容易漏掉包含精确关键词的片段；召回测试、评估看板与聊天虽然共用检索链路，但没有「关键词 + 向量」双路召回、融合参数调节以及纯向量/混合效果对比能力。

本次为 RAG 知识库引入**可开关、可调配置的混合检索**：每个知识库可持久化混合开关与融合参数，默认开启；召回测试与评估页支持单次临时覆盖；聊天检索自动读取知识库配置；关键词路由 `KeywordRetriever` 扩展点实现，失败自动回退纯向量。

**成功判据**

- 知识库设置弹窗能保存并回读混合开关、融合方式、权重、RRF k、双路候选 topK、关键词最低匹配；关闭混合时行为与现纯向量路径一致。
- 召回测试与评估运行默认读取知识库配置，支持单次覆盖，并在响应/结果中回显实际生效的混合配置、命中来源与双路分数。
- 含精确英文缩写/编号/中文短词的用例在开启混合后可被关键词路召回；评估看板可对比纯向量与混合运行，并记录关键词回退标记。
- 关键词检索异常时检索不失败，自动回退纯向量并标记 `keywordFallback=true`。
- 后端新增/既有测试、前端构建和页面走查全部通过；V1–V30 迁移不被修改。

## 2. 范围

**覆盖**

- **数据与配置**：新增 V31 + V32 迁移，为 `knowledge_base` 增加混合默认配置、为 `rag_eval_run` 增加运行配置快照列与关键词回退计数、为 `rag_eval_case_result` 增加关键词回退标记；为 `document_chunk` 增加 `kb_id` 索引与可选的 `pg_trgm` GIN 索引；更新设置校验、实体、公开 DTO、更新/查询接口。
- **关键词检索**：应用侧中英文查询切词（ASCII 词 + CJK bigram/短词）+ PostgreSQL `document_chunk.content` 参数化 `ILIKE` 词覆盖召回；新增 `KeywordRetriever` SPI、`PostgresKeywordRetriever` 实现与 `NoopKeywordRetriever`（测试/兼容构造）。
- **混合编排**：`DefaultRetrievalPipeline` 在 Query 改写/Multi-Query 之后，对每个有效查询执行向量路与关键词路；支持 `weighted_rrf` / `rrf` 融合、候选 topK、关键词最低匹配、去重、来源合并、融合分、关键词失败回退；保持 `strategyId=vector` 与既有 Query 侧/Multi-Query 语义。
- **接口与评估**：`RetrieveTestCommand/Response`、`StartRagEvalRunCommand`、`RagEvalRunSummaryView`、`RetrievalRequest/Result/Hit` 增量字段；`KnowledgeRetrievalService` 的召回测试/结构化检索/`buildRagContext`；`RagEvaluationService` 配置快照、单次覆盖执行与历史展示。
- **前端**：`KnowledgeStore.vue` 知识库设置弹窗增加混合检索配置区；召回测试增加混合开关与「混合参数」弹层/行，展示来源徽标、双路分、融合分与回退提示；`RagEvaluationPanel.vue` 运行参数、历史、对比、详情与单题命中展示混合配置和来源；相关 TS 类型/API 透传。
- **文档与验证**：更新 `docs/my-chat项目介绍.md`；新增本目录三件套；补齐后端单测、前端构建与本地走查。

**明确不做**

- 不引入 Elasticsearch / OpenSearch / Meilisearch / Lucene，不安装 `zhparser` / `pg_jieba` / `pgroonga`。
- 不实现严格 BM25/IDF/字段权重，不做线性分数融合、自动权重学习、同义词/停用词 UI 配置。
- 不做 Rerank 模型、父子块检索、HyDE、Context 压缩、关键词高亮。
- 不改文档上传/切分/入库流程，不新增路由、不新增顶栏按钮，不改权限/多租户。
- 不修改 V1–V30 已发布迁移；不改既有 Query 改写/Multi-Query 默认行为、评估指标公式与目录兜底策略。

**必须保持不变的既有行为**

- `hybridEnabled=false` 时不查询关键词表、不调用 `KeywordRetriever`，检索结果与现纯向量路径一致（含 Multi-Query RRF 语义）。
- `RetrievalRequest.strategyId` 仍仅支持 `vector`；混合检索是独立配置维度，不新增策略枚举值。
- `RetrievalHit.score` 对纯向量结果仍为向量相似度；旧调用方未传混合字段时走知识库默认（`KnowledgeRetrievalService`）或流水线默认关闭（直接构造请求）。
- 评估指标仍按最终 `hits` 的 `chunkId` 顺序计算，不改变指标口径。

### 方案依据与调查结论

- 网络成熟方案：PostgreSQL 内同时执行全文/关键词与 pgvector 向量召回，使用 **RRF** 等按排名融合的方法，避免异构分数直接相加（[Supabase Hybrid Search](https://supabase.com/docs/guides/ai/hybrid-search)、[Tiger Data BM25+Vector+RRF](https://www.tigerdata.com/blog/elasticsearchs-hybrid-search-now-in-postgres-bm25-vector-rrf)、本地 `E:\Program files\llm-master\docs\llm\app\rag_optimization.md` 混合检索章节）。
- 中文场景：PostgreSQL 18.4 本机已安装 `vector`、`uuid-ossp`，`pg_trgm` 1.6 可用但未安装；没有 `zhparser`/`pg_jieba`/`pgroonga`。
- 实测结论：
  - `to_tsvector('simple', '我们的服务等级协议 SLA 约定…')` 将连续中文切成整段短语（如 `'我们的服务等级协议'`），无法做中文词级全文匹配。
  - `word_similarity('SLA', 中文长文档)=1.0`、`word_similarity('服务等级协议', 文档)=0.7143`，但 `word_similarity('封装', 'Java三大特性封装继承多态')=0.0`，因此不能只依赖 `pg_trgm` 相似度，需要应用侧切词 + `ILIKE` 词覆盖。
- 因此关键词路采用：**应用侧切词 + 参数化 ILIKE 词覆盖打分 + 可选 pg_trgm GIN 索引加速**；`KeywordRetriever` SPI 保留未来替换为严格 BM25/zhparser/外部引擎的扩展点。`pg_trgm` 不可用时 V31 跳过索引并记录 notice，ILIKE 仍可正确工作（仅退化为 `kb_id` 范围扫描）。
- [The Fusion Tax](https://ieeexplore.ieee.org/abstract/document/11738423) 提示混合并非必然增益，因此默认按知识库开启但保留独立开关、权重与评估对比。

## 3. 实施步骤

### 步骤 1：V31 迁移与配置模型

- **做什么**
  - 新增 `my-chat-server/src/main/resources/db/migration/V31__rag_hybrid_search.sql`：
    - `knowledge_base` 增加列（默认值）：
      - `hybrid_enabled BOOLEAN NOT NULL DEFAULT TRUE`
      - `hybrid_fusion VARCHAR(16) NOT NULL DEFAULT 'weighted_rrf'`
      - `hybrid_vector_weight DOUBLE PRECISION NOT NULL DEFAULT 0.6`（V32 调整为默认 0.5）
      - `hybrid_keyword_weight DOUBLE PRECISION NOT NULL DEFAULT 0.4`（V32 调整为默认 0.5）
      - `hybrid_rrf_k INTEGER NOT NULL DEFAULT 60`
      - `hybrid_vector_top_k INTEGER NOT NULL DEFAULT 10`
      - `hybrid_keyword_top_k INTEGER NOT NULL DEFAULT 10`
      - `hybrid_keyword_min_match DOUBLE PRECISION NOT NULL DEFAULT 0.2`
    - `rag_eval_run` 增加同名列，`hybrid_enabled` 默认 `FALSE`（历史评估运行语义为纯向量），其余同默认值。
    - 追加 `V32__rag_hybrid_eval_fallback.sql`：调整 `hybrid_vector_weight`/`hybrid_keyword_weight` 默认值为 0.5/0.5 并回填旧默认值 0.6/0.4 的知识库；`rag_eval_case_result` 增加 `keyword_fallback BOOLEAN NOT NULL DEFAULT FALSE`，`rag_eval_run` 增加 `keyword_fallback_count INTEGER NOT NULL DEFAULT 0`。
    - 约束：`hybrid_fusion IN ('weighted_rrf','rrf')`；权重各自 `0..1` 且两者之和 `> 0`；`hybrid_rrf_k BETWEEN 1 AND 100`；双路候选 topK `BETWEEN 1 AND 50`；`hybrid_keyword_min_match BETWEEN 0 AND 1`。
    - `DO $$` 块尝试 `CREATE EXTENSION IF NOT EXISTS pg_trgm`，失败仅 `RAISE NOTICE` 不阻塞迁移；若 `pg_extension` 存在 `pg_trgm`，执行 `CREATE INDEX IF NOT EXISTS idx_document_chunk_content_trgm ON document_chunk USING GIN (content gin_trgm_ops)`；另建 `CREATE INDEX IF NOT EXISTS idx_document_chunk_kb_id ON document_chunk (kb_id)`。
  - 更新 `KnowledgeBase`、`UpdateKnowledgeBaseCommand`、`KnowledgeBaseView`、`RagEvalRun`、`StartRagEvalRunCommand`、`RagEvalRunSummaryView` 增加上述 8 个字段（Java 命名 `hybridEnabled`、`hybridFusion`、`hybridVectorWeight`、`hybridKeywordWeight`、`hybridRrfK`、`hybridVectorTopK`、`hybridKeywordTopK`、`hybridKeywordMinMatch`）。
  - `KnowledgeBaseSettings` 增加常量、默认值与校验方法 `validateHybridOptions(...)`：融合值 trim/lowercase 后仅允许 `weighted_rrf`/`rrf`（空白按默认 `weighted_rrf`），权重范围/和校验，k/topK/minMatch 范围校验；`applyDefaults`/`validate(KnowledgeBase)` 补齐并**规范化写回** `hybridFusion`（避免 DB CHECK 500）。
  - `KnowledgeBaseServiceImpl.updateKb`、`KnowledgeFacadeImpl.toKnowledgeBaseView` 映射新字段。
- **涉及文件**
  - `my-chat-server/src/main/resources/db/migration/V31__rag_hybrid_search.sql`（新增）
  - `my-chat-server/src/main/java/com/mychat/entity/po/KnowledgeBase.java`
  - `my-chat-server/src/main/java/com/mychat/entity/po/KnowledgeBaseSettings.java`
  - `my-chat-server/src/main/java/com/mychat/entity/po/RagEvalRun.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/UpdateKnowledgeBaseCommand.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/KnowledgeBaseView.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/StartRagEvalRunCommand.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RagEvalRunSummaryView.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/KnowledgeBaseServiceImpl.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/KnowledgeFacadeImpl.java`
- **完成判据**
  - 迁移在 PostgreSQL 18.4 成功应用；已有知识库 `hybrid_enabled=true`/默认参数，历史 `rag_eval_run.hybrid_enabled=false`。
  - `KnowledgeBaseSettingsTest` 覆盖默认值、空白/大小写融合值规范化、非法融合/权重和/范围拒绝；`KnowledgeBaseServiceImplTest` 覆盖 update 规范化与拒绝且不写库。

### 步骤 2：关键词切词与 PostgreSQL 关键词召回

- **做什么**
  - 新增 `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/KeywordTermExtractor.java`（可测试静态工具）：
    - 输入 query 去首尾空白，按 NFKC 归一化并转小写；提取 ASCII 字母数字串（长度 ≥ 2）与 CJK 连续片段；CJK 长度 1 保留单字，长度 ≥ 2 生成重叠 bigram（如「服务等级」→「服务」「务等」「等级」），不额外生成整段长词；合并去重并保持出现顺序；应用最小停用词表（中文疑问/泛词如「我们」「什么」「怎么」「如何」「多少」，英文常见停用词）；最多保留 16 个词；空结果返回空列表。
    - 提供 `escapeLike(String term)`：转义 `\`、`%`、`_`，配合 SQL 的 `ESCAPE '\'`。
  - 新增 SPI `my-chat-server/src/main/java/com/mychat/service/knowledge/api/spi/KeywordRetriever.java`：`List<RetrievalHit> retrieve(RetrievalRequest request)`。
  - 新增 `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/PostgresKeywordRetriever.java`（`@Component`，注入 `JdbcTemplate`）：
    - 从 `RetrievalRequest` 取 `query`、`kbId`、`hybridKeywordTopK`（空默认 10）、`hybridKeywordMinMatch`（空默认 0.2）；切词为空直接返回空列表。
    - 计算 `requiredMatches = max(1, ceil(terms.size() * minMatch))`；用参数化动态 SQL 对 `document_chunk c LEFT JOIN document_meta m ON m.id = c.document_id` 查询：`kb_id=?`、每个词 `c.content ILIKE ? ESCAPE '\'` OR 匹配、按匹配词数过滤 `>= requiredMatches`、`ORDER BY matched_terms DESC, c.position ASC, c.id ASC LIMIT ?`；返回 `matched_terms` 及 `id/document_id/kb_id/content/summary/filename`。
    - 映射 `RetrievalHit`：`text=content`、`summary`、`filename`、`chunkId=id`、`documentId`、`kbId`、`kind=chunk`、`keywordScore=matched_terms/terms.size()`、`score=keywordScore`、`vectorScore=null`、`retrievalSources=["keyword"]`、`rank=1..n`。
    - 数据库异常直接向上抛出（由流水线统一做回退），不吞错；日志只记 kbId、词数、命中数，不输出完整用户问题。
  - 新增 `NoopKeywordRetriever`（实现 `KeywordRetriever`，始终返回空列表），供测试和兼容构造器使用。
- **涉及文件**
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/KeywordTermExtractor.java`（新增）
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/spi/KeywordRetriever.java`（新增）
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/PostgresKeywordRetriever.java`（新增）
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/NoopKeywordRetriever.java`（新增）
- **完成判据**
  - `KeywordTermExtractorTest` 覆盖中英混合切词、bigram、去重、停用词、长度上限、空查询、LIKE 通配符转义。
  - `PostgresKeywordRetrieverTest`（mock `JdbcTemplate`）覆盖参数绑定顺序、空词短路、匹配数阈值过滤、行映射字段、异常向上抛；SQL 不拼接用户输入。

### 步骤 3：检索契约与混合融合流水线

- **做什么**
  - 扩展 `RetrievalHit`：`Double vectorScore`、`Double keywordScore`、`List<String> retrievalSources`（元素 `vector`/`keyword`）；保留 `score` 与 `fusionScore`。
  - 扩展 `RetrievalRequest`：`Boolean hybridEnabled`、`String hybridFusion`、`Double hybridVectorWeight`、`Double hybridKeywordWeight`、`Integer hybridRrfK`、`Integer hybridVectorTopK`、`Integer hybridKeywordTopK`、`Double hybridKeywordMinMatch`。
  - 扩展 `RetrievalResult`：上述 8 个生效配置字段 + `boolean keywordFallback` + `List<String> retrievalChannels`（实际执行通道，正常 `["vector","keyword"]`，回退时 `["vector"]`）。
  - 修改 `VectorCandidateRetriever`：候选 topK 取 `hybridEnabled==true && hybridVectorTopK!=null ? hybridVectorTopK : topKOrDefault(request.topK)`，其余阈值/过滤/映射逻辑不变；映射时 `vectorScore=score`、`retrievalSources=["vector"]`。
  - 修改 `DefaultRetrievalPipeline`：
    - 构造器：新增 `@Autowired` 四参构造 `(CandidateRetriever, KeywordRetriever, Reranker, QueryRewriter)`；保留三参/二参兼容构造（使用 `NoopKeywordRetriever`）；保持既有单测编译。
    - 校验/归一化：`hybridEnabled` 为空按 `false`（流水线直调），`true` 时 `hybridFusion` 默认 `weighted_rrf`、权重默认 `0.5/0.5`、`hybridRrfK=60`、候选 topK `10/10`、最小匹配 `0.2`；校验融合值、权重 0–1 且和 >0、k 1–100、候选 topK 1–50、minMatch 0–1；非法抛 `IllegalArgumentException`。`hybridEnabled=false` 时忽略关键词路并按原流水线行为执行。
    - 编排顺序：Query 改写/Multi-Query 产出 `effectiveQueries` → 对每个有效查询：向量路（`CandidateRetriever`）+ 若混合开启则关键词路（`KeywordRetriever`，单路异常 catch 后 log.warn、跳过该关键词列表、`keywordFallback=true`、`retrievalChannels` 移除 `keyword`；向量路异常继续向上抛出）→ 融合 → 截断 topK → `Reranker` → 重排后 `rank=1..n` 并截断 topK。
    - 融合：
      - 混合关闭：保持原逻辑（单查询直接复制向量 hits；多查询按现有 `1/(60+rank)` 融合，`fusionScore` 仅多查询填充）。
      - 混合开启：
        - 收集所有向量列表与关键词列表；去重键 `chunkId`，缺失用 `documentId + "#" + text` 兜底。
        - `weighted_rrf`：`fusion = hybridVectorWeight * Σ_q 1/(k+rank_vec(q)) + hybridKeywordWeight * Σ_q 1/(k+rank_kw(q))`；`rrf`：两通道等权 `1.0`，忽略权重字段；k 取 `hybridRrfK`。
        - 合并字段：`vectorScore` 取出现过的最大值，`keywordScore` 取最大值，`retrievalSources` 按 `vector` 在前、`keyword` 在后的顺序去重合并；正文/文件信息取非空且原始分更高的命中；`score = vectorScore != null ? vectorScore : keywordScore`；`fusionScore` 写融合分；排序按融合分降序、同分依次按最高原始分降序、首次出现顺序；截断 topK 后进入 Reranker。
        - 关键词路返回空列表属正常空结果（`keywordFallback=false`）；仅异常才置 `keywordFallback=true`。混合开启且只剩向量列表时仍按加权 RRF 计算融合分与排序。
    - 结果填充分支保持 `queryMode`、`multiQueryCount`、`effectiveQueries`、`rewriteFallback` 等既有字段语义不变。
  - 扩展 `RetrieveTestCommand`/`RetrieveTestResponse`、`StartRagEvalRunCommand`、`RagEvalRunSummaryView` 增加混合配置字段（同步骤 1 命名）；`RetrievalHit` 新字段通过既有 JSON 序列化透出。
- **涉及文件**
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RetrievalHit.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RetrievalRequest.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RetrievalResult.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RetrieveTestCommand.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RetrieveTestResponse.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/StartRagEvalRunCommand.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RagEvalRunSummaryView.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/VectorCandidateRetriever.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/impl/DefaultRetrievalPipeline.java`
- **完成判据**
  - `DefaultRetrievalPipelineTest` 既有用例全保持通过；新增覆盖：混合关闭保持原逻辑、加权 RRF 与标准 RRF、双路去重与来源合并、权重影响排序、同分 tie-break、关键词异常回退与 `keywordFallback`、空关键词结果、多查询 + 混合、候选 topK/最终 topK、rank 重排、非法混合配置拒绝。
  - `VectorCandidateRetriever` 既有用例保持通过，新增候选 topK 仅在混合开启时生效的断言。

### 步骤 4：知识库服务、召回测试与聊天接入

- **做什么**
  - `KnowledgeRetrievalService`：
    - 新增解析/校验方法 `resolveHybridOptions(override..., kb)`：单次覆盖优先，否则取知识库配置；`hybridEnabled=false` 时仍保留库内其他参数值（不强制改写）；校验失败抛 `IllegalArgumentException`（由 controller 映射 400）。
    - `retrieveTest`：`RetrieveTestCommand` 读取 8 个混合覆盖字段，解析后写入 `RetrievalRequest`；响应回显生效配置 + `keywordFallback` + `retrievalChannels`；日志记录 kbId/mode/count/hybridEnabled/channels/hits，不全文打印查询。
    - `retrieve(RetrievalRequest)`：请求未传混合字段时用知识库默认填充，传入则校验；结果回填缺失字段，保证自描述。
    - `buildRagContext`：使用知识库默认混合配置构造请求；聊天/`retrieve_kb` 自动生效；`RagContext` 结构与目录兜底不变。
- **涉及文件**
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/KnowledgeRetrievalService.java`
  - 必要时 `my-chat-server/src/main/java/com/mychat/service/knowledge/api/RetrieveTestCommand.java`、`RetrieveTestResponse.java`（步骤 3 已加字段）
- **完成判据**
  - `KnowledgeRetrievalServiceTest` 新增：默认取 KB 混合配置、单次覆盖、非法参数拒绝、响应字段回显、`buildRagContext` 将混合配置传入流水线（用可捕获请求的 pipeline mock 或真实流水线断言）、`hybridEnabled=false` 不触发关键词路；既有召回测试/目录兜底用例全通过。

### 步骤 5：评估看板接入

- **做什么**
  - `RagEvaluationService.startRun`：`StartRagEvalRunCommand` 增加 8 个混合字段，未传取知识库默认，传则校验；写入 `rag_eval_run` 对应列与 `configSnapshot`（`hybridEnabled`、`hybridFusion`、`hybridVectorWeight`、`hybridKeywordWeight`、`hybridRrfK`、`hybridVectorTopK`、`hybridKeywordTopK`、`hybridKeywordMinMatch`）；`keyword_fallback_count` 初始为 0。
  - `evaluateOne`：从运行记录（为空按历史默认）设置 `RetrievalRequest` 的混合字段；保持 `queryMode`/`multiQueryCount`/scope/strategy 不变；单题 `hits` 快照通过既有 JSONB 保存新字段（`vectorScore`/`keywordScore`/`retrievalSources`/`fusionScore`）；记录单题 `keyword_fallback`，运行级聚合 `keyword_fallback_count` 并在历史/详情/对比展示。
  - `toSummaryView`：映射 8 个混合字段；`RagEvalRunSummaryView` 返回；`getRun` 的 `configSnapshot` 自然包含新字段；`compareRuns` 无需改指标公式。
- **涉及文件**
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/eval/RagEvaluationService.java`
  - `my-chat-server/src/main/java/com/mychat/service/knowledge/api/StartRagEvalRunCommand.java`、`RagEvalRunSummaryView.java`（步骤 3）
  - `my-chat-server/src/main/java/com/mychat/entity/po/RagEvalRun.java`（步骤 1）
- **完成判据**
  - `RagEvaluationServiceTest` 新增：startRun 默认取 KB 混合配置、命令覆盖、非法参数 400、`hybridEnabled=false` 保存与执行；`executeRun` 把混合配置透传 `KnowledgeFacade.retrieve`；历史/摘要字段默认值兼容旧运行；既有全部评估测试通过。

### 步骤 6：前端配置与展示

- **做什么**
  - 类型/API：
    - `my-chat-vue3/src/types/knowledgeStore/types.ts`：`KnowledgeBase`、`KnowledgeBaseUpdate`、`KnowledgeRetrieveTestRequest`、`KnowledgeRetrieveTestResponse` 增加混合字段；`KnowledgeRetrieveHit` 增加 `vectorScore`、`keywordScore`、`retrievalSources`（保留 `fusionScore`）。
    - `my-chat-vue3/src/types/knowledgeStore/evaluation.ts`：`StartRagEvalRunPayload`、`RagEvalRunSummary` 增加 8 个混合字段；`RagEvalHit` 增加 `vectorScore`、`keywordScore`、`retrievalSources`、`fusionScore`（补齐既有缺漏）。
    - `api/knowledge.ts`、`api/knowledgeEval.ts` 透传新字段，不新增接口。
  - `KnowledgeStore.vue`：
    - 设置弹窗「检索」区域增加「混合检索」区：开关 `hybridEnabled`；开启时显示融合方式（加权 RRF / 标准 RRF）、向量权重（0–1，step 0.05）、关键词权重、RRF k（1–100）、向量候选 topK（1–50）、关键词候选 topK（1–50）、关键词最低匹配（0–1，step 0.05）；下方提示「关闭时保持纯向量检索；混合开启后 RRF 权重生效」；打开弹窗从 KB 读取，保存提交并回读。
    - 召回测试面板：参数行增加「混合检索」开关；开启时显示「混合参数」按钮/行（弹层或第二行内联，按 1280 宽度自适应，避免挤压）；默认取 `currentKb`，支持本次覆盖；`resetRetrievePanel`/`toggleRetrieveTest` 重置与回填；请求携带字段；结果区显示混合开关/通道/关键词回退警告；命中卡片显示来源徽标（向量/关键词/双路）及 `vectorScore`/`keywordScore`/`fusionScore`。
    - 保存设置后同步刷新召回测试默认值（避免旧默认残留）。
  - `RagEvaluationPanel.vue`：
    - 运行控制区增加「混合检索」开关与「混合参数」弹层（字段同设置页，默认取 `props.kb`，`resetPanel` 重置，`startRun` 提交）。
    - 历史/对比标签 `runLabel` 显示混合配置摘要（如「混合(加权 0.5/0.5)」/「纯向量」）；详情 `configSnapshot` 区域展示混合配置；单题命中行显示来源徽标、双路分与融合分；保持 1280 宽度布局不溢出。
- **涉及文件**
  - `my-chat-vue3/src/types/knowledgeStore/types.ts`
  - `my-chat-vue3/src/types/knowledgeStore/evaluation.ts`
  - `my-chat-vue3/src/api/knowledge.ts`
  - `my-chat-vue3/src/api/knowledgeEval.ts`
  - `my-chat-vue3/src/views/knowledgeStore/KnowledgeStore.vue`
  - `my-chat-vue3/src/views/knowledgeStore/components/RagEvaluationPanel.vue`
- **完成判据**
  - `npm run build`（`vue-tsc -b && vite build`）通过，无 TS 错误。
  - 1280 宽度走查：设置弹窗、召回测试、评估看板控件不溢出/不遮挡；开关关闭时隐藏/禁用混合明细；结果来源徽标/分数正确显示。

### 步骤 7：文档与整链路验证

- **做什么**
  - 更新 `docs/my-chat项目介绍.md`：RAG 章节补充混合检索开关、关键词切词/覆盖规则、RRF 公式、配置默认/范围、V31/V32 迁移、`pg_trgm` 可选索引与降级说明、前端入口。
  - 运行后端全量测试与前端构建；启动后端（加载本机环境，不写密钥）确认 V31 应用成功；创建临时知识库与文档走查：
    1. 设置弹窗确认默认开启混合并修改权重/开关保存回读；
    2. 召回测试分别以混合开启/关闭测试包含 `SLA` 或中文短词的 query，观察来源徽标、双路分、融合分与回退提示（可临时停用关键词或 mock 回退由单测覆盖）；
    3. 评估看板分别以纯向量与混合运行同一评估集并对比指标，确认历史/详情显示混合配置；
    4. 清理临时知识库并停止临时服务。
  - 检查 V1–V30 未被修改、无密钥/内网地址写入文档或日志。
- **完成判据**
  - 后端 `.\mvnw.cmd -q test` EXIT=0；前端 `npm run build` EXIT=0；V31 在本地 PostgreSQL 18.4 应用成功；走查通过并清理临时数据。

## 4. 验收标准

| # | 验收标准（给定…当…则…） | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定新/旧知识库，当应用 V31 并读取知识库设置，则 `hybridEnabled=true` 且融合/权重/k/候选 topK/最低匹配为默认值；历史评估运行 `hybridEnabled=false` | 迁移日志 + `psql`/API `list` 返回字段 + 单测 | 步骤 1 |
| 2 | 给定知识库设置弹窗，当修改混合开关、融合方式、权重等并保存，则 API 返回并回读一致；非法融合/越界参数返回 400 且不写库 | API/页面操作 + `KnowledgeBaseSettingsTest`/`KnowledgeBaseServiceImplTest` | 步骤 1、6 |
| 3 | 给定文档包含精确缩写/编号或中文短词，当以混合开启运行召回测试/单元测试且 query 命中关键词，则结果包含来源为关键词/双路的命中，且 `keywordScore>0`、`fusionScore` 已计算 | 召回测试页面观察 + `PostgresKeywordRetrieverTest`/`DefaultRetrievalPipelineTest`/API 响应 | 步骤 2、3、6 |
| 4 | 给定同一 query 与候选集，当切换 `weighted_rrf`/`rrf` 或调整向量/关键词权重，则融合排序与 `fusionScore` 按公式变化；同一 chunk 在两路命中只出现一次且 `retrievalSources` 合并 | `DefaultRetrievalPipelineTest` + 请求参数对比 | 步骤 3 |
| 5 | 给定混合关闭，当执行召回测试/聊天/评估检索，则不调用关键词路，结果与现纯向量路径兼容（含 Multi-Query RRF 与现有测试） | 既有测试 + 抓取 `KeywordRetriever` 未调用断言 + API 对比 | 步骤 3、4、5 |
| 6 | 给定关键词检索抛出数据库异常，当开启混合执行检索，则仍返回向量结果并置 `keywordFallback=true`、`retrievalChannels=["vector"]`，日志有 warn，不抛给调用方 | `DefaultRetrievalPipelineTest` + 日志/API 走查 | 步骤 3 |
| 7 | 给定 Query 改写/Multi-Query 模式，当混合开启，则每个有效查询分别执行向量+关键词路并统一融合，`effectiveQueries` 与 `rewriteFallback` 语义保持不变 | 单测覆盖 `off/rewrite/multi_query × hybrid on/off` 组合 | 步骤 3、4、5 |
| 8 | 给定评估看板，当分别以纯向量与混合配置运行并对比，则历史/详情展示混合开关与参数，单题命中展示来源与双路分，对比指标可区分两模式 | API/页面走查 + `RagEvaluationServiceTest` | 步骤 5、6、7 |
| 9 | 给定 1280 宽度页面，当打开设置/召回测试/评估并切换混合参数，则控件与结果展示正常无溢出，`npm run build` 通过 | 浏览器走查 + 构建日志 | 步骤 6、7 |
| 10 | 给定后端全量测试与前端构建，当执行 `.\mvnw.cmd -q test` 与 `npm run build`，则均 EXIT=0；V1–V30 未修改 | 命令输出 + `git diff --name-only` 检查迁移目录 | 步骤 7 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险：关键词路非严格 BM25 | 应用侧 CJK bigram + ILIKE 词覆盖没有 IDF/字段权重，短词/同义词召回有限，泛词可能造成误命中 | 通过 `keywordMinMatch`、权重、总开关与评估对比控制；`KeywordRetriever` SPI 保留替换为 BM25/zhparser/外部引擎的扩展点 |
| 风险：pg_trgm 对 2 字 CJK/`ILIKE` 索引效果 | 2 字模式可能无法有效利用 trigram GIN，退化为 kb_id 范围内扫描；数据量大时变慢 | 建 `idx_document_chunk_kb_id`；本期数据量小可接受；后续可引入 zhparser/独立搜索 |
| 风险：生产环境缺少 pg_trgm | V31 尝试安装失败时只 notice，关键词索引缺失但功能仍可用 | 迁移 DO 块不阻塞；文档注明可选依赖；实施前确认生产库 contrib 情况 |
| 风险：混合默认开启改变既有结果/延迟 | 旧知识库默认 `hybrid_enabled=true`，且 Query 改写/Multi-Query × 双路增加查询次数 | 默认权重保守 0.5/0.5；设置页开关可一键回退纯向量；候选 topK/k 可调；日志与评估对比可回滚 |
| 风险：分数语义变化 | 混合命中 `score` 取向量分（无则关键词分），`fusionScore` 为融合分；外部消费者可能假设 `score` 为纯余弦 | 保留 `vectorScore`/`keywordScore` 明确来源；评估只用 `chunkId` 顺序；聊天引用字段向后兼容 |
| 风险：前端控件拥挤 | 现有设置/召回/评估页控件已多，1280 宽度下增加 7 项可能溢出 | 召回/评估用开关 + 「混合参数」弹层/内联行并 `flex-wrap`，原型先验证布局；设置弹窗分组展示 |
| 依赖：PostgreSQL + pgvector + `document_chunk` | 需要现有表与 `JdbcTemplate`；V31 需 Flyway 执行权限 | 沿用现有栈；迁移不改 V1–V30；本地已验证 PG 18.4 与 pg_trgm 可用 |
| 依赖：现有 Query 改写/Multi-Query 与评估链路 | 混合需与 `QueryRewriter`、`Rrf`、`RagEvaluationService` 协作 | 步骤 3/4/5 明确兼容语义；回归测试覆盖组合 |
| 未验证：默认参数收益 | 0.5/0.5、k=60、候选 10/10、最低匹配 0.2 为行业起点，未在真实语料上验证提升 | 实施后通过评估看板对比纯向量/混合并按数据调参；保留开关 |
| 未验证：生产 PG 扩展可用性 | 仅在本地 PG 18.4 验证 `pg_trgm` 1.6 可用 | 迁移降级 + 实施前检查生产 `pg_available_extensions` |

## 6. 交付物

- [ ] `V31__rag_hybrid_search.sql` + `V32__rag_hybrid_eval_fallback.sql`（配置列、约束、可选 pg_trgm 索引、kb_id 索引、默认权重 0.5/0.5 与关键词回退字段）
- [ ] 后端配置校验/API/关键词切词与关键词召回 SPI/流水线混合融合/评估接入
- [ ] 前端设置弹窗、召回测试、评估看板类型与交互
- [ ] 后端单测（切词、关键词召回、流水线、设置校验、服务、评估）与全量回归
- [ ] 前端 `npm run build` 与 1280 页面走查记录
- [ ] `docs/my-chat项目介绍.md` 更新
- [ ] `requirements.html` 已同步（范围、验收、方案依据一致）
- [ ] `prototype.html` 已产出（一次性交互验证物，不进入生产代码）
