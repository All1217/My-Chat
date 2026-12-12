# 上下文配置矩阵测试 harness

用于在没有真实模型 Key 的环境里，跑「改配置 + 重启」类用例（A6/A7/A8/J1/C1/C6/E2 等）。

## 组成

- `mock-llm.js`：本地 OpenAI 兼容 mock（端口 8198）。决策请求按队列返回 `DecisionPayload` JSON；普通动作请求返回纯文本观察。
- `PatchModel.java`：临时把开发库 `llm_model` 行的 `base_url` 指向 mock（`mock`），或恢复原值（`restore`）。

## 用法

```powershell
# 1. 起 mock
node mock-llm.js

# 2. 备份原行并指向 mock（PGSQL_USER/PGSQL_PASS 从 mcp-server-database/.env 注入）
java -cp ".;path\to\postgresql.jar" PatchModel show
java -cp ".;path\to\postgresql.jar" PatchModel mock

# 3. 起后端（dummy Key 即可，模型请求会打到 mock）
$env:OPENAI_API_KEY='dummy'; .\mvnw -o spring-boot:run

# 4. 设定脚本（决策队列 + general 观察长度）
curl -X POST http://127.0.0.1:8198/control -H "content-type: application/json" `
  -d '{"generalSize":200000,"decisions":[{"actionId":"general","instruction":"输出材料","parameters":{},"finish":false,"finalOutput":"","reason":"s1"},{"actionId":"finish","instruction":"finish","parameters":{},"finish":true,"finalOutput":"DONE","reason":"s2"}]}'

# 5. 发一轮聊天（format 必填 ndjson）
curl -X POST http://localhost:8100/ai/normalChat/chat -F "prompt=测试" -F "chatId=mock-1" -F "format=ndjson" -F "qualityLoop=false"

# 6. 查 mock 侧指标（prompt 大小 / 尾部标记是否保留）
curl http://127.0.0.1:8198/state

# 7. 清理：恢复 DB 行并停服务
java -cp ".;path\to\postgresql.jar" PatchModel restore "https://api.deepseek.com" EMPTY "<model-id>"
```

## 已验证矩阵（2026-12-12）

| 场景 | 配置 | 结果 |
|---|---|---|
| 多步工作集 | 默认 24000 | step2 `memoryMode=working-set`、`plannerTokenBudget=24000`、SUCCEEDED |
| 20 万字证据压缩 | 默认 24000 | 原文 200,783 → 保留 102,649 字；prompt 104,609 字；尾部标记保留；`compressionRatio=0.511` |
| 极小预算 | `MAIN_CHAT=1000` | 保留 1,448 字；prompt 3,455 字；答复 SUCCEEDED |
| legacy 回滚 | `mode=legacy` | 无 `plannerTokens/budget`；链路 SUCCEEDED |
| 步预算耗尽 | 默认 24000 | 兜底内容非空，但 UI 仍以 `[未完成]` 开头（E2 部分通过） |

> 注意：mock 只验证上下文装配/预算/回读链路，不验证模型答复质量；DB 指向 mock 属临时操作，用完必须 `restore`。
