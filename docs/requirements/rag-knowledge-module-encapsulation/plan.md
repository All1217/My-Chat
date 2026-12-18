# RAG 知识库模块封装与扩展地基

- **类别**：业务调整
- **分类判据**：知识库的增删改查、入库、检索与召回测试能力均已存在，本次是对现有实现做模块边界整理与扩展点铺设，不新增用户可见能力。
- **状态**：可执行
- **关联需求文档**：`requirements.html`

## 1. 问题陈述

RAG 知识库的核心逻辑虽集中在 `com.mychat.service.knowledge`，但 Controller、Job、Agent Action、聊天附件与公共流事件直接依赖知识库内部 Service、Entity/Mapper 与 DTO，且 metadata key、检索过滤条件与提示词拼装散落在模块各处。后续知识库要承接多场景应用，并引入评估机制与父子块、混合检索、Rerank 等检索优化；若不在现有基础上固定对外契约与扩展点，每次升级都会同时波及多个调用方和公共协议。

**成功判据**：外部调用方只通过知识库公开门面与公开契约工作；内部具备入库切分、候选召回、重排、检索流水线的可替换接口，默认实现保持现有行为；现有 HTTP 接口、数据结构和前端行为保持兼容，后端编译与现有受影响测试全部通过。

## 2. 范围

**覆盖**

- 在 `com.mychat.service.knowledge.api` 建立唯一公开门面 `KnowledgeFacade` 与公开契约（视图、命令、检索请求/结果、`RagContext`、`KbScope`、metadata/任务常量）。
- 在 `com.mychat.service.knowledge.api.spi` 定义入库切分与检索阶段扩展接口，并提供保持现有行为的默认实现。
- 新增 `KnowledgeFacadeImpl`，统一委托现有内部 Service/Mapper，保留既有校验、排序、错误信息和日志语义。
- 改造 Controller、Job、Agent Action、聊天附件与 `ChatStreamEvent`，使其不再直接依赖知识库内部实现或内部 DTO。
- 抽取共享文本解析能力 `DocumentTextExtractor`，由知识库解析与聊天附件共同使用。
- 收敛知识库 metadata key 常量与检索过滤条件构造。
- 同步更新因入口迁移导致的现有测试 import/Mock/构造参数；断言与行为预期不变。

**明确不做**

- 不实现父子块、混合检索、Rerank、RAG 评估集/指标/评估器。
- 不修改前端页面、前端类型、HTTP 路径和既有字段语义；只允许响应中新增向后兼容字段。
- 不新增或修改数据库迁移，不迁移历史数据。
- 不把 Entity/Mapper/Controller 物理迁移为新的功能包，不拆分 Maven 子模块。
- 不实现多知识库联合检索、场景绑定 UI、运行时开关或登录态/租户/权限隔离。
- 不升级依赖，不调整模型、向量库、异步任务配置，不做无关代码清理。

## 3. 实施步骤

1. **建立公开契约与常量**
   - 做什么：新增 `com.mychat.service.knowledge.api` 包，定义：
     - `KnowledgeFacade` 接口；
     - 公开视图/命令：`KnowledgeBaseView`、`DocumentView`、`DocumentChunkListView`、`DocumentChunkItemView`、`UpdateKnowledgeBaseCommand`；
     - 检索契约：`RetrievalRequest`、`RetrievalResult`、`RetrievalHit`、`RagContext`、`RetrieveTestCommand`、`RetrieveTestResponse`；
     - `KbScope` 迁入 `api` 包，保持 `from(String)` 与 `wireValue()` 行为；
     - `KnowledgeMetadataKeys`（`kbId`、`documentId`、`filename`、`summary`、`original`、`score`、`distance` 等常量）与 `KnowledgeJobs.KB_INGEST = "kb_ingest"`。
     - `RetrievalRequest` 预留 `kbId`、`query`、`topK`、`similarityThreshold`、`scope`、`metadataFilters`、`strategyId`（默认 `vector`）。
     - `RetrievalHit` 字段包含 `text`、`score`、`filename`、`documentId`、`kbId`、`chunkId`、`parentId`、`summary`、`kind`、`rank`；保留 `KIND_CHUNK`、`KIND_CATALOG` 常量与 `@JsonInclude(NON_NULL)`。
     - `KnowledgeFacade` 方法覆盖：知识库 `list/create/update/delete`，文档 `list/upload/reindex/delete`，`listDocumentChunks`，`retrieveForTest`，`retrieve`，`buildRagContext`，`ingestDocument`，`failStaleIngestDocuments`。
   - 涉及文件：`my-chat-server/src/main/java/com/mychat/service/knowledge/api/**`、`my-chat-server/src/main/java/com/mychat/service/knowledge/api/spi/**`。
   - 完成判据：所有公开类与接口可编译；`KbScope` 行为与迁移前一致；公开视图字段与既有 JSON 字段（含日期格式）一致，不暴露 `storagePath`。

2. **定义阶段扩展接口与默认实现**
   - 做什么：
     - 入库切分扩展点：`ChunkingStrategy`（入参文档 ID、正文、`ChunkingOptions`，返回 `List<ChunkDraft>`），默认实现 `DefaultChunkingStrategy` 复用现有 `TokenTextSplitter`（overlap=0）与 `TokenSlidingSplitter`（overlap>0）逻辑；`DocumentService` 通过构造注入使用，保留现有无参构造供现有测试使用。
     - 检索扩展点：`CandidateRetriever`、`Reranker`、`RetrievalPipeline`；默认 `VectorCandidateRetriever`（复用 `KbSearchRequests` 与 `VectorStore` 查询）、`NoopReranker`、`DefaultRetrievalPipeline`。
     - `DefaultRetrievalPipeline` 当前只接受单 `kbId`、默认策略 `vector`、空 `metadataFilters`；传入其他策略/过滤条件抛 `IllegalArgumentException`，不影响现有输入。
     - 抽取内部 `RagContextRenderer`，承接 `formatCatalog`、`formatChunks`、引用截断与上下文拼装，保持现有文案、截断长度与返回顺序。
     - 抽取共享 `com.mychat.service.document.DocumentTextExtractor`，迁移 `DocumentService` 中解析方法；`DocumentService.extractPlainText` 委托它，保持方法行为和签名。
   - 涉及文件：`service/knowledge/api/spi/**`、`service/knowledge/impl/DefaultChunkingStrategy.java`、`service/knowledge/impl/VectorCandidateRetriever.java`、`service/knowledge/impl/NoopReranker.java`、`service/knowledge/impl/DefaultRetrievalPipeline.java`、`service/knowledge/impl/RagContextRenderer.java`、`service/knowledge/DocumentService.java`、`service/knowledge/KnowledgeRetrievalService.java`、`service/document/DocumentTextExtractor.java`。
   - 完成判据：默认实现运行结果与改造前一致；`KnowledgeRetrievalService` 的现有构造方式仍可用（通过默认组装 pipeline），检索测试无需修改行为断言即可通过。

3. **建立门面实现并收口知识库管理逻辑**
   - 做什么：
     - 新增 `KnowledgeFacadeImpl`，委托 `KnowledgeBaseService`、`DocumentIngestService`、`DocumentChunkService`、`KnowledgeRetrievalService` 和 `DocumentMetaMapper`，完成公开模型与内部实体的映射。
     - 将 `KnowledgeBaseController.create` 中 UUID 生成、默认值补齐、校验和保存逻辑移入门面；`listDocuments` 的 `createdAt` 降序查询移入门面，保持当前排序。
     - `updateKnowledgeBase` 接受 `UpdateKnowledgeBaseCommand`，映射到现有更新逻辑；错误信息保持中文原文。
     - 文档删除同时兼容知识库控制器与旧文件控制器的入口，统一调用门面。
   - 涉及文件：`service/knowledge/impl/KnowledgeFacadeImpl.java`、`service/knowledge/impl/KnowledgeBaseServiceImpl.java`、`controller/KnowledgeBaseController.java`、`entity/dto/*Knowledge*`、`entity/dto/DocumentChunk*`。
   - 完成判据：Controller 不再直接调用 `DocumentMetaMapper`、内部 Service 或使用 Entity 作为响应；`retrieveForTest` 返回 `kbId/topK/similarityThreshold/hits`，命中保留原有字段并新增 `chunkId`、`kbId`（如适用）、`rank`、`parentId` 为可空字段；原 `KnowledgeRetrieveTestRequest/Response/Hit`、`DocumentChunk*` DTO 可移除且无残留引用。

4. **改造外部调用方，切断跨模块内部依赖**
   - 做什么：
     - `KnowledgeBaseController` 只依赖 `KnowledgeFacade` 和 `api` 模型；HTTP 路径、请求参数名与响应字段保持兼容。
     - `FileController` 的 `/ai/file/upload`、`/ai/file/delete` 保留为薄适配器，改用门面，返回 `DocumentView`（JSON 字段与 `DocumentMeta` 一致）。
     - `KbIngestJobHandler` 使用 `KnowledgeJobs.KB_INGEST` 与门面 `ingestDocument`；`StaleJobRecovery` 使用门面 `failStaleIngestDocuments`。
     - `RetrieveKbActionHandler` 依赖 `KnowledgeFacade`、`KbScope` 与公开 `RagContext`，保持“原始输入作为 query、动作层调用 `ragChatClient`、写入 `kbScope` 与 `citations` 元数据”的行为。
     - `ChatUploadEnrichment` 改用 `DocumentTextExtractor`，不再依赖知识库 `DocumentService`；同步更新其测试构造。
     - 在 `com.mychat.common` 新增 `ChatCitation`（字段与现有 `KnowledgeRetrieveHit` JSON 字段兼容，可含新增检索字段），`ChatStreamEvent` 改为使用它；`RetrieveKbActionHandler` 负责把公开命中映射为 `ChatCitation`。
   - 涉及文件：`controller/KnowledgeBaseController.java`、`controller/FileController.java`、`job/KbIngestJobHandler.java`、`job/StaleJobRecovery.java`、`agent/action/RetrieveKbActionHandler.java`、`service/agent/ChatUploadEnrichment.java`、`common/ChatStreamEvent.java`、`common/ChatCitation.java`。
   - 完成判据：上述外部类不再 import `com.mychat.service.knowledge` 下除 `api` 以外的类型，也不再 import 知识库 PO/Mapper/内部 DTO；NDJSON `args.citations` 字段形态与旧版一致（仅允许新增字段）。

5. **收敛 metadata 常量与兼容清理**
   - 做什么：在知识库内部用 `KnowledgeMetadataKeys` 替换 `kbId`、`filename`、`documentId`、`summary`、`original`、`score`、`distance` 字符串字面量；`KbSearchRequests` 构造过滤条件时使用统一常量；保留 `DocumentIngestService.JOB_TYPE` 作为内部兼容常量或改为委托 `KnowledgeJobs.KB_INGEST`，确保现有引用可编译。
   - 涉及文件：`service/knowledge/*.java`、`service/knowledge/impl/*.java`、`service/knowledge/KbSearchRequests.java` 等模块内文件。
   - 完成判据：模块内 metadata key 不再散落重复字面量；过滤表达式输出与改造前一致（`kbId == '...'`）。

6. **测试与兼容验证**
   - 做什么：
     - 更新现有测试的 import、Mock 目标与构造参数：`KnowledgeRetrievalServiceTest` 改用公开 `RetrievalHit`/`RagContext`；`RetrieveKbActionHandlerTest` mock `KnowledgeFacade`；`ChatUploadEnrichmentTest` mock `DocumentTextExtractor`；`TurnPartsReducerTest` 改用 `ChatCitation`；检查 `DocumentIngestReindexTest`、`DocumentChunkServiceTest`、`DocumentServiceProcessIdTest` 等无需改变行为断言。
     - 执行后端编译与现有测试，修复迁移遗漏。
   - 涉及文件：`my-chat-server/src/test/java/com/mychat/service/knowledge/*`、`my-chat-server/src/test/java/com/mychat/agent/action/RetrieveKbActionHandlerTest.java`、`my-chat-server/src/test/java/com/mychat/service/agent/ChatUploadEnrichmentTest.java`、`my-chat-server/src/test/java/com/mychat/utils/TurnPartsReducerTest.java`。
   - 完成判据：后端编译通过；受影响测试与现有知识库/Agent 相关测试通过；前端代码未被修改。

## 4. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
| --- | --- | --- | --- |
| 1 | 给定现有知识库 HTTP 接口与旧 `/ai/file/upload`、`/ai/file/delete`，请求路径、参数名和响应既有字段保持兼容（只允许新增字段），且后端可编译 | 执行 `cd my-chat-server; .\mvnw.cmd -q -DskipTests compile`，退出码 0；检查 Controller 响应模型字段与旧结构一致 | 步骤 1、3、4 |
| 2 | 给定现有知识库相关测试，全部通过且断言未放宽 | 执行 `cd my-chat-server; .\mvnw.cmd -q -Dtest=KnowledgeRetrievalServiceTest,DocumentIngestReindexTest,DocumentIngestNamingTest,DocumentChunkServiceTest,DocumentServiceProcessIdTest,EmbeddingServiceBatchTest,ChunkSummaryServiceTest,TokenSlidingSplitterTest,KnowledgeBaseSettingsTest test`，退出码 0 | 步骤 1–6 |
| 3 | 给定 `RetrieveKbActionHandlerTest` 与 `TurnPartsReducerTest`，检索动作仍保留 `kbScope` 与 `citations`，落库/Reducer 行为不变 | 执行 `cd my-chat-server; .\mvnw.cmd -q -Dtest=RetrieveKbActionHandlerTest,TurnPartsReducerTest test`，退出码 0 | 步骤 4、6 |
| 4 | 给定 `ChatUploadEnrichmentTest`，附件文本提取行为不变 | 执行 `cd my-chat-server; .\mvnw.cmd -q -Dtest=ChatUploadEnrichmentTest test`，退出码 0 | 步骤 2、4、6 |
| 5 | 给定知识库模块，外部 Controller/Job/Agent/聊天附件只依赖公开门面或公共模型，不再直接依赖内部 Service、Mapper、Entity/DTO；默认检索与上下文拼装行为保持不变 | 代码检查 `import` 清单；结合步骤 2、3 的现有测试结果 | 步骤 2–5 |

## 5. 风险与依赖

| 项 | 说明 | 应对 |
| --- | --- | --- |
| 风险 | View 与 Entity 字段/注解不一致导致 JSON 变化（日期格式、`storagePath`、`@JsonInclude(NON_NULL)`） | 对照 `KnowledgeBase`、`DocumentMeta`、`KnowledgeRetrieveHit` 逐字段复制注解与命名，必要时在步骤 1 自检序列化字段 |
| 风险 | `ChatCitation` 与旧 `KnowledgeRetrieveHit` 字段不一致，影响 `args.citations`、落库与前端回放 | 保持字段名与 `kind` 常量一致；新增字段仅追加；更新相关测试但不改断言语义 |
| 风险 | 抽取 `DocumentTextExtractor` 或 `RagContextRenderer` 时改变解析/文案/截断行为 | 逐行迁移现有实现，保留原常量和提示词文本；由现有单测验证 |
| 风险 | 现有测试直接 new 内部服务或 mock 内部类，接口迁移导致编译失败 | 提供测试兼容构造或仅调整测试 import/构造/Mock 目标；不改业务断言 |
| 风险 | 新 SPI 未来多实现时 Spring 注入歧义 | 本轮仅保留一个默认实现；接口默认实现显式命名并保留按类型注入，后续扩展时再引入策略注册/选择机制 |
| 依赖 | Spring AI `VectorStore`、`AsyncJobService`、MyBatis-Plus Mapper、现有数据库表 | 全部复用，不新增依赖、不改表结构 |
| 未验证 | 无关键未确认假设；若本地 Maven 测试环境无法连接外部服务，仅影响需要真实模型/数据库的用例，纯单测按上述类别执行 | 实施前在本地确认 Maven Wrapper 可运行 |

## 6. 交付物

- [ ] 公开门面与契约类（`service/knowledge/api`）
- [ ] 阶段扩展接口与默认实现（`api/spi` 及 `impl`）
- [ ] 共享文本解析器 `DocumentTextExtractor` 与 `ChatCitation`
- [ ] Controller/Job/Agent/聊天附件/流事件接入改造
- [ ] 受影响现有测试适配
- [ ] `requirements.html` 已同步
