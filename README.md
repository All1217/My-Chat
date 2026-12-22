# My-Chat · Agent + RAG 学习实验平台

[![Java](https://img.shields.io/badge/Java-25-orange?logo=openjdk)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-green?logo=springboot)](https://spring.io/projects/spring-boot)
[![Vue 3](https://img.shields.io/badge/Vue%203-3.5-brightgreen?logo=vue.js)](https://vuejs.org/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-42.7-blue?logo=postgresql)](https://www.postgresql.org/)
[![Spring AI](https://img.shields.io/badge/Spring%20AI-2.1-purple?logo=spring)](https://spring.io/projects/spring-ai)

---

## 项目介绍

My-Chat 是大模型应用平台：在 **Vue 3 + Spring Boot + Spring AI** 上先搭一套可编程的**自循环 Agent**，再以此为底座扩展模拟炒股等应用。

项目地址：[https://github.com/All1217/My-Chat](https://github.com/All1217/My-Chat)  

克隆：`git clone https://github.com/All1217/My-Chat.git`

更详细的介绍： [docs/my-chat项目介绍.md](docs/my-chat项目介绍.md)。

---

## 技术栈

### 后端

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 25 | 开发语言（虚拟线程已开） |
| Spring Boot | 4.2.0 | 应用框架 |
| Spring AI | 2.1.0 | ChatClient / 工具 / pgvector / MCP |
| MyBatis-Plus | 3.5.15 | ORM |
| PostgreSQL | 42.7.3 | 业务库 + pgvector |
| Flyway | Boot 托管 | 结构迁移（V1–V55） |
| Caffeine | Boot 托管 | 进程内缓存（不上 Redis） |
| Spring AOP / Mail / Actuator | Boot 托管 | 工具审计、评估邮件、运行指标 |
| PDFBox / Apache POI / jsoup | 2.0.31 / 5.4.0 / 1.18.3 | PDF / Office / HTML 解析 |
| OkHttp | 4.12.0 | 行情与搜索 HTTP 客户端 |

默认对话模型走 DeepSeek（OpenAI 兼容，`deepseek-flash`），向量走阿里云 MaaS `text-embedding-v4`（1536 维）。设置里可配置并切换对话模型；供应商预设含 DeepSeek / OpenAI / 通义千问 / Ollama / 硅基流动 / 自定义。

### 前端

| 技术 | 版本 | 说明 |
|------|------|------|
| Vue 3 | 3.5.x | UI |
| TypeScript | 5.6.x | 类型 |
| Vite | 6.x | 构建；`/rag` 代理到 `:8100` |
| Element Plus | 2.9.x | 组件库 |
| Pinia | 2.3.x | 状态 |
| ECharts | 6.x | 股市图表 |
| Vue Flow | 1.48.x | 模拟炒股可视化工作流 |
| marked / DOMPurify / highlight.js | — | Markdown 渲染、消毒、代码高亮 |
| mammoth / xlsx | — | 前端 docx / xlsx 预览解析 |

---

## 已实现功能

### Agent

建设一个可自循环的agent内核，包含工具调用、RAG知识库、MCP、工作区等能力，支持在前端回显AI执行链路图。

该内核将作为项目内其他应用的通用底座。

### 角色扮演

> 单角色沉浸对话：角色卡 → 开场白 → 多轮流式对话 → 结束评估 → 复盘。

- 角色卡：自研 V2 兼容 schema + 表单编辑器 + 3 个内置模板；人设 / 性格 / 场景 / 开场白 / 示例对话 / 系统指令；角色库“我的角色”只列用户角色，模板单独分区
- 会话：角色 1:N 会话，`roleplay_session.id` 即 `conversationId`；卡快照冻结人设，开场白写 Session Memory；会话篇章创建时冻结角色当前篇章、可在会话内覆盖
- 篇章化知识边界（V38）：角色有当前篇章（`current_arc`）；KB 绑定与世界书条目带 `arc`（`ALL`=通用，Re0 用 `chapter010`/`chapter020`）；检索/世界书只取会话当前篇章 + `ALL`，Arc1 角色不会提前知道 Arc2 设定
- 系统级知识边界：装配器注入 `【知识边界｜必须遵守】`，只依据本轮角色卡/世界书/知识库资料，禁止用作品预训练记忆补全未提供剧情；配合 RAG/世界书过滤，真实 Re:0 验收中 Arc1 问 Arc2 事实不再泄漏
- 知识库：角色级 1:N 绑定知识库（会话可覆盖，按当前篇章过滤），对话时检索注入 `world.knowledge`，页面显示“参考设定”引用并写事件留痕
- 世界书：独立条目（仅当前用户输入关键词触发、优先级、角色前/后注入、启用开关、篇章）；与知识库长文档双轨
- 评估：四维 rubric（人设一致性 / 沟通效果 / 边界感 / 知识接地）+ 原句/检索引用校验 + 复盘参考设定；带 `chunkId` 的引用原句未命中时接地维不通过并标 `UNVERIFIED_KNOWLEDGE_EVIDENCE`；旧 v1 评估只读兼容
- 编排稳定性：`roleplay` 动作成功即本回合终态（`AnswerPolicy.terminatesAfterAction`），避免 Planner 重复调用触发 `TOOL_BUDGET` / `[未完成]` 降级；未调用 `roleplay` 直接 finish 会被驳回重试（`allowsFinish`），不再把占位“已回复”交付用户
- 创作工作台：上传 1–5 份资料 → 异步抽取角色卡 + 世界书草稿 → 表单编辑 → 一键保存为角色；共享角色卡表单，失败可读且清理临时文件
- 编排：复用 `ChatTurnPipeline`，角色扮演走 `emit_route → load_dialogue → assemble_context → orchestrate → direct_final`，跳过质量环与主聊天润色
- 安全：角色卡 / 用户输入 / 模型输出 / 检索片段四处 guardrail，命中可解释（422 或角色内安全偏转）

详见 [`docs/guide/角色扮演接入指引.md`](docs/guide/角色扮演接入指引.md)。

### 模拟炒股

> 虚拟盘，不接实盘券商；行情取东财日 K，订单按目标交易日开盘价撮合。

- 账本：A 股整手、T+1、买入费用计入成本、佣金 / 过户费 / 印花税拆分、冷却、止盈止损 / 到期自动出场
- P0 交易安全：账户行锁 + 决策订单幂等键、T+1 账本不变量、AI 参考价价格笼子（默认 2%）、平台固定止盈止损 / 持有 / 冷却参数（时段 / 停牌 / 陈旧行情处理由 P1a 结算接管）
- P1a 可信成交：订单 PENDING 挂单，按下一交易日开盘价 + 滑点/价差成交，按成交量占比自动缩量；支持取消待成交订单、分红送转拆股配股、逐笔成交流水与资金流水
- P1b 业绩评估：每日净值快照、基准对比（默认沪深300指数）、TWR / 夏普 / 最大回撤 / 波动率 / 换手率 / 成本占比、全局样本切线拆分样本内/外；业绩分析页展示 KPI/净值曲线/样本对比/每日快照，阶段总结与评估员上下文同步使用指标
- P1 收尾：策略回放沙箱（均线交叉、2–4 组参数对照、前复权日 K、复用滑点/费用/整手/T+1，不影响实时账本）；阶段总结胜率/盈亏比/持有天数改为 FIFO 完整回合口径
- 上线验证：见 `docs/guide/模拟炒股P1上线验证.md`
- 研究卡片：价值等级 0–3、自选、契合 / 证据分、信源层级（A_ONLY / A_PLUS_WEB）、单票补资料
- AI 操盘：策略半可编辑（锁定硬约束 + 可编辑风格 + 结构化风控）、结构化决策、风控闸门、人工确认
- 股市分析：代码查行情看板（复用持仓看板）、自选股最多 10 只、四层确定性低点判定；触发层数可配置（默认 3/4），2/4 进入观察名单并可发观察摘要，不调用 LLM
- 八条定时工作流（账户设置里改 cron / 开关，保存后动态重挂）：
  - 搜集员（默认每天 09:00，默认关）
  - 交易员盘后（默认工作日 15:35）
  - 票仓分析员（默认每天 18:00，Agent 深搜后调 `updateValueTier`）
  - 票仓清理（默认每天 23:00，无 AI，按滞留天数降级 / 删除）
  - 交易评估员（默认每周六 10:00，写阶段总结 + 发邮件；资金枯竭时唤醒）
  - 自选股低点分析（默认工作日 09:00，无 AI；强触发与 2/4 观察摘要同一交易日不重复发信）
  - 挂单结算（每 15 分钟，无 AI；处理 PENDING 订单与到期公司行为）
  - 净值快照（默认工作日 15:20，无 AI；先结算再生成/更新最新已完成交易日快照）
- 可视化工作流：只读蓝图 + 最近一轮 `framework_trace` 高亮
- 历史表 CRUD / 全表 INSERT.sql 导出；Agent 工具写库审计（`paper_ai_tool_audit`）
- 本地爬虫连通性探测；评估 / 低点提醒邮件未配 SMTP 时返回 `SKIPPED`，正文落日志
- 旧的独立“股市分析”页面及 AI 预测、策略评价、股灾预警、指数 PE 已下线，只保留公共行情与数据源基础设施

### MCP / 联网搜索

- 本地数据库 MCP（`mcp-server-database`，:8102）
- 本地网页抓取 MCP（`mcp-server-crawler`，:8103，Python FastMCP）
- ~~Smithery 工具箱~~：即将废弃
- EXA search：第三方MCP

### 运维

- Flyway 管理结构（V1–V55），全新空库启动自动迁移
- `deploy/`：Compose 跑 app + nginx + crawler；Jenkins 发布；Dozzle / Adminer 走 SSH 隧道
- 云上只常驻 crawler MCP，database MCP / Smithery 默认关闭

---

## 项目结构

```
my-chat-server/src/main/java/com/mychat/
  controller/              # 主聊天、历史、知识库、工作区、任务、模型、MCP 设置
  agent/                   # 通用 Runtime、Profile、Action、Tool 白名单、Trace、持久化
  service/agent/           # 主聊天 Runtime、Context、质量环
  service/agent/pipeline/  # 回合流水线 ChatTurnStage
  service/knowledge/       # RAG 入库 / 检索 / 分段
  service/chat/            # 会话、Memory、时间线回合
  apps/
    market/                # 公共行情与数据源基础设施（旧股市分析界面已下线）
    papertrade/            # 模拟炒股（ledger / corporate / analysis / trader / research / risk / warehouse / evaluator / schedule / workflow / audit / mail）
    roleplay/              # 角色扮演（角色卡 / 会话 / 三维评估 / 复盘）
  mcp/                     # MCP 桥、Tolerant Provider、运行时开关
  job/                     # 异步任务 + SSE 通知
  tools/                   # FileTools、ShellTool、WebSearchTools
  config/                  # ChatClient、Agent、MCP、缓存、工作区上下文

my-chat-vue3/src/
  views/                   # 聊天、知识库、设置、大厅骨架
  apps/                    # 可挂应用（registry + paper-trade + roleplay）
  components/              # ChatBox、时间线、KB 引用、目录选择器、Markdown 渲染
  composables/             # useChatStream、useFileUpload、useChatScroll
  utils/http/              # ragClient 拦截器（脱壳 + 校验 code）
  api/                     # chat / knowledge / workspace / jobs / model
  utils/streamChat.ts      # NDJSON 流式客户端（fetch）

mcp-server-database/       # 本地数据库 MCP（:8102）
mcp-server-crawler/        # 本地网页抓取 MCP（:8103，Python）
deploy/                    # Compose + Dockerfile + Jenkins + nginx
docs/                      # 项目介绍、迭代规划、部署、Agent Runtime、MCP、Flyway、大厅接入
```

---

## 快速开始

### 环境要求

| 依赖 | 版本 | 必需 | 说明 |
|------|------|------|------|
| JDK | 25 | 是 | 后端 |
| Node.js | 18+ | 是 | 前端 |
| Maven | 3.6+ | 是 | 或使用仓库内 `mvnw` |
| PostgreSQL | 14+ | 是 | 需 pgvector |

### 1. 环境变量

| 变量 | 用途 |
|------|------|
| `PGSQL_PASS` | PostgreSQL 密码 |
| `OPENAI_API_KEY` | 对话模型（默认 DeepSeek） |
| `EMBEDDING_MODEL_API_KEY` | 向量模型 |
| `EXA_API_KEY` | 可选；本机网页搜索（不要填 Smithery 的 key） |
| `SMITHERY_API_KEY` | 可选；MCP 工具箱 |
| `BOCHA_API_KEY` / `TAVILY_API_KEY` | 可选；搜索兜底 |
| `MCP_CRAWLER_URL` | 可选；默认 `http://localhost:8103`，Compose 内为 `http://crawler:8103` |
| `APP_MCP_ENABLED` / `APP_MCP_DATABASE_ENABLED` / `APP_MCP_CRAWLER_ENABLED` / `APP_MCP_SMITHERY_ENABLED` | 可选；MCP 总开关与分连接开关 |
| `PAPER_MAIL_HOST` / `PAPER_MAIL_PORT` / `PAPER_MAIL_USER` / `PAPER_MAIL_PASS` | 可选；交易评估与自选股低点提醒发信（默认 QQ SMTP，未配齐则跳过发信） |

### 2. 初始化数据库

数据库结构由 Flyway 自动管理，迁移文件位于 `my-chat-server/src/main/resources/db/migration/`：

| 版本 | 内容 |
|------|------|
| V1 | 基础通用（会话、Memory、回合、知识库、文档、异步任务等） |
| V2 | 股市预测 / 分析 |
| V3 | 模拟炒股账本、策略、AI 轮次 |
| V4 | 模拟炒股风控闸门 + 阶段总结 |
| V5 | 研究搜集 + AI 轮次轨迹列 |
| V6 | 模拟炒股定时配置 |
| V7 | 研究卡片自选 + 是否纳入自选 |
| V8 | 搜集信源层级 + 契合 / 证据分 |
| V9 | Agent Runtime 持久化（run / step / approval） |
| V10 | MCP / 搜索连接运行时开关 |
| V11 | 研究卡片价值等级 |
| V12 | 票仓分析员 / 清理 + 工具审计表 |
| V13 | 策略半可编辑 + 结构化风控表 |
| V14 | 交易评估员定时 + 收件人 |
| V15 | `paper_ai_decision.source`（AI / EXIT_SCAN / MANUAL / LEGACY） |
| V16 | 行情数据源设置 |
| V17 | Agent 失败码 `failure_code` + `degraded` |
| V18 | Agent run memory（working set） |
| V19 | Session Memory |
| V20 | Agent artifact |
| V21 | 长期记忆 |
| V22 | 时间列口径统一 |
| V23 | 上下文用量与压缩 |
| V24 | 聊天上传附件 |
| V25 | Agent 元认知 |
| V26 | 角色扮演功能包表结构 |
| V27 | RAG 检索评估用例 / 运行 / 单题结果 |
| V28 | RAG 评估运行活跃索引 |
| V29 | RAG 查询重写 |
| V30 | RAG 评估查询兜底 |
| V31 | RAG 混合检索 |
| V32 | RAG 混合评估兜底 |
| V33 | RAG 重排 |
| V34 | 文档处理配置 |
| V35 | 角色扮演知识库绑定 |
| V36 | 角色扮演世界书条目 |
| V37 | 角色扮演创作草稿 |
| V38 | 角色扮演剧情篇章 |
| V39 | 角色扮演工作区导入 |
| V40 | 异步任务进度 |
| V41 | 模型默认最大 token |
| V42 | 角色扮演单知识库篇章元数据 |
| V43 | 角色扮演会话模式 |
| V44 | 角色扮演角色完结会话 |
| V45 | 角色扮演成长归档 |
| V46 | 角色扮演角色头像文本 |
| V47 | 模拟炒股自选股 + 低点分析信号 / 轮次 + 低点分析定时配置 |
| V48 | 模拟炒股 P0：订单幂等键 + 持仓 T+1 锁定字段 |
| V49 | 模拟炒股 P1a：挂单结算字段 + 成交流水 + 现金账本 + 公司行为 |
| V50 | 模拟炒股 P1a：订单成交唯一索引（并发结算兜底） |
| V51 | 模拟炒股 P1b：业绩设置 + 每日净值快照 + 阶段总结指标列 |
| V52 | 模拟炒股 P1 收尾：策略回放运行/参数组/快照/成交 |
| V53 | Agent 评估定义与事故回填 |
| V54 | Agent 评估评分 |
| V55 | 自选股低点分析：触发层数、2/4 观察名单与观察摘要开关 |

全新空库在后端首次启动时自动执行 V1–V55。前置条件是 PostgreSQL 已安装 **pgvector**，且连接用户有权执行 `CREATE EXTENSION`，或管理员已提前创建 `vector`、`uuid-ossp` 扩展。

已有手工初始化的非空库首次接管前先备份，然后仅在第一次启动时设置：

```powershell
$env:FLYWAY_BASELINE_ON_MIGRATE="true"
```

Flyway 会把现有结构标记为 version 3，不重复执行 V1–V3。确认 `flyway_schema_history` 已生成后，删除该环境变量并保持默认 `false`，避免误连数据库时被静默接管：

```powershell
Remove-Item Env:FLYWAY_BASELINE_ON_MIGRATE
```

后续结构变更只新增更高版本的 `V{版本}__{说明}.sql`，已执行的迁移文件禁止修改。对话模型、默认模拟账户与默认策略仍由应用首次启动写入。

多机 / 换机如何对齐库结构（空库迁移、dump/restore、何时才能 baseline）见 [docs/Flyway多机数据库对齐指引.md](docs/Flyway多机数据库对齐指引.md)。

阿里云 CentOS 7.9：部署、Jenkins、日志（Dozzle）、查库（Adminer）见 [docs/部署与运维指引.md](docs/部署与运维指引.md)（样例 [`deploy/`](deploy/)）。

### 3. 启动后端

```bash
cd my-chat-server
.\mvnw.cmd spring-boot:run
```

`http://localhost:8100`。启动时会准备 `app.workspace.root`。MCP 为惰性握手，远端 404 不会阻止启动。

可选：启动本地数据库 MCP（Cursor / 主聊天共用，端口 8102）：

```bash
cd mcp-server-database
.\mvnw.cmd spring-boot:run
```

可选：启动本地网页抓取 MCP（通用 HTML 正文，端口 8103）。双击 `scripts\start.bat`，或：

```bash
cd mcp-server-crawler
.\scripts\start.bat
```

详见 [`mcp-server-database/README.md`](mcp-server-database/README.md)、[`mcp-server-crawler/README.md`](mcp-server-crawler/README.md)。`.cursor/mcp.json` 不入库，换机后请按 [docs/Cursor本地MCP接入提醒.md](docs/Cursor本地MCP接入提醒.md) 自行配置。

### 4. 启动前端

```bash
cd my-chat-vue3
npm install
npm run dev
```

`http://localhost:5173`，API 经 `/rag` 转到 8100。

### 5. Flyway 分步验证

测试迁移 `src/test/resources/db/flyway-test/V4__create_flyway_smoke_test.sql` 是早期冒烟脚本，只在显式加入测试 classpath 和 migration location 时执行，不会进入生产包。**注意**：业务迁移现已到 V55，测试脚本仍编号 V4，同时挂载两个 location 会因版本重复而失败；重跑前先把它重命名为 `V56__create_flyway_smoke_test.sql`（并同步下方断言）。请使用独立测试库，不要直接测试当前业务库。

#### 5.1 验证全新空库

1. 创建空数据库 `my_chat_flyway_empty`，确认该 PostgreSQL 实例已安装 pgvector。
2. 在 PowerShell 设置测试连接及测试迁移目录：

```powershell
$env:SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5432/my_chat_flyway_empty?currentSchema=public"
$env:SPRING_FLYWAY_LOCATIONS="classpath:db/migration,classpath:db/flyway-test"
$env:FLYWAY_BASELINE_ON_MIGRATE="false"
$env:APP_MCP_ENABLED="false"
cd my-chat-server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.useTestClasspath=true"
```

3. 启动成功后查询：

```sql
SELECT installed_rank, version, description, type, success
FROM flyway_schema_history
ORDER BY installed_rank;

SELECT to_regclass('public.users') AS common_table,
       to_regclass('public.market_forecast') AS market_table,
       to_regclass('public.paper_account') AS paper_table,
       to_regclass('public.flyway_smoke_test') AS smoke_table;

SELECT * FROM flyway_smoke_test;
```

预期历史中依次出现 V1–V55 与测试 V56，四个代表表均存在，冒烟表包含 `flyway-v4-applied`。停止后再次执行相同启动命令，历史记录数量应保持不变。

#### 5.2 验证已有库接管

1. 备份当前数据库并恢复为独立副本 `my_chat_flyway_existing`，确认副本没有 `flyway_schema_history`。
2. 指向副本，并只在首次启动时开启 baseline：

```powershell
$env:SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5432/my_chat_flyway_existing?currentSchema=public"
$env:SPRING_FLYWAY_LOCATIONS="classpath:db/migration,classpath:db/flyway-test"
$env:FLYWAY_BASELINE_ON_MIGRATE="true"
$env:APP_MCP_ENABLED="false"
cd my-chat-server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.useTestClasspath=true"
```

3. 查询 `flyway_schema_history`：预期 version 3 是 `BASELINE`，随后执行 V4–V56；V1–V3 不应重复建表。
4. 停止应用，执行 `Remove-Item Env:FLYWAY_BASELINE_ON_MIGRATE`，再次启动并确认没有重复迁移。
5. 验证完成后删除两个独立测试数据库，并清除 `SPRING_DATASOURCE_URL`、`SPRING_FLYWAY_LOCATIONS` 等测试环境变量。

> 注：测试迁移文件编号仍是 `V4`，与业务库已有的 V4 重名；只在独立测试库 + 显式测试 location 下使用。

## 许可证

MIT License. Copyright (c) 2026 All1217

详见 [LICENSE](LICENSE)。
