# 最终验收对照 · 自动可验证部分

- **分支**：`runtime-context-pipeline`（最新提交 `87b35a1`，未合并 main）
- **日期**：2026-12-12
- **验证方式**：`mvnw -o test` + 真实模型（IDEA 环境 Key）+ 本地 OpenAI 兼容 mock + 本机 PostgreSQL + 临时配置矩阵
- **环境**：真实模型/embedding 已可用；paper 行情/候选数据仍缺

## 9 条验收标准

| # | 验收标准 | 结果 | 判定 |
|---|---|---|---|
| 1 | 20 条 golden 因上下文截断失败 = 0 | 统计范围内 `CONTEXT_BUDGET` 失败 **0**；20 组形状回归 + mock 长任务矩阵 + 真实模型长任务均通过 | ✅ 自动侧通过 |
| 2 | 成功率 ≥ 现状；token ≤120%；P95 ≤+20% | legacy 基线对比 token 比 0.96 / 1.13 / 1.11；20 次短问答 P50 +1.6%、P95 -8.7% | ✅ 通过 |
| 3 | 6 万字证据 ≤2 次 read/search，无 offset 越界 | B3：2 次 read 拿首尾；B5：offset=999999 回列合法区间 | ✅ |
| 4 | MODEL span 含 token 预算/占用/压缩/检索明细 | span 含 `plannerTokens`、`plannerTokenBudget`、`compressionRatio`、`compressionStrategy`、`memoryTruncatedSlots`、`promptUsage`；检索命中在 ACTION metadata | ✅ |
| 5 | 同一会话同一事实只出现一次 | C3/D1：去重后同一标记每 prompt 仅 1 次 | ✅ |
| 6 | 删除用户后长期记忆检索为空 | D6：删除 profile 后 prompt 不再含「偏好：」 | ✅ |
| 7 | 低预算场景必有强制收尾，答复非空 | 步预算耗尽兜底内容非空（E6 验证单次收尾），但 UI 仍以「[未完成]」开头；E1 token 级提示在主聊天不可达 | ⚠️ 部分（E2 呈现/E1 阈值需产品决策） |
| 8 | legacy prompt 与旧版逐字一致 | legacy 模式下同用例 token 对齐（见 G1）、链路正常；逐字 diff 由既有 prompt 特征测试与人工查看保障 | ⚠️ 测试覆盖，无人工逐字 diff |
| 9 | 448 单测 / 27 评测 / 16 快照全绿 | `Tests run: 545, Failures: 0, Errors: 0, Skipped: 1`；27 评测基线、16 快照全绿 | ✅ |

## 压测清单

`压测场景清单.md` 共 **49/67** 已勾选（剩余 18）：

- 产品/验收口径：A4（pinned 8k 上限）、A9 shadow、C2/C4/C5、D7 TTL、E1 阈值、E2 呈现、E3 `EVIDENCE_MISSING`、J3 灰度回退
- 缺数据：A10、F5（paper 行情/候选）
- 未实现/需排期：H2（无 LLM 摘要链路）、H4（tokenizer 回退）、I4 监控页、I5 告警
- 部分：H3（重启只做“明确中断”，无断点续跑一致性）
- C7：实测 jtokkit 对中文高估约 43%，是否校准待决定

## 结论

自动化可验证部分已全部通过（49/67 清单项、545 测试、0 次 CONTEXT_BUDGET、G1/G2 达标）。剩余 18 项均为**产品取舍、paper 数据或前端/告警排期**，不再依赖“重启验证”。

运行记录见 `test-report.html`（二十五轮）与 `verification.md`；mock 工具见 `harness/README.md`。
