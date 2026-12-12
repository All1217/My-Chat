# 最终验收对照 · 自动可验证部分

- **分支**：`runtime-context-pipeline`（提交 `a9f31fd` 之后）
- **日期**：2026-12-12
- **验证方式**：`mvnw -o test` + 本地 OpenAI 兼容 mock + 本机 PostgreSQL + 临时配置矩阵
- **未覆盖前提**：真实模型/embedding/paper 数据已由用户在 IDEA 环境提供；遗留人工项主要是「配置重启」与产品取舍

## 9 条验收标准

| # | 验收标准 | 自动侧结果 | 判定 |
|---|---|---|---|
| 1 | 20 条 golden 因上下文截断失败 = 0 | 2026-12-11 以来 84 个 run 中 `CONTEXT_BUDGET` 失败 **0**（GUARD_PAUSED 3、STEP_BUDGET 2、INTERRUPTED 1 均为对抗性/故障注入用例）；20 组形状回归 + mock 长任务矩阵通过 | ✅ 自动侧通过；真实模型 20 条端到端待人工 |
| 2 | 成功率 ≥ 现状；token ≤120%；P95 ≤+20% | 预算硬约束生效（span budget 24000/1000 可切换、20 万字压缩到 24k token 内）；无真实模型基线可比 | ⚠️ 未验证（需真实 Key） |
| 3 | 6 万字证据 ≤2 次 read/search，无 offset 越界 | B3：2 次 read 拿到首尾（0-8000 / 52000-60000）；B5：offset=999999 回列合法区间 | ✅ |
| 4 | MODEL span 含 token 预算/占用/压缩/检索明细 | span 实测含 `plannerTokens`、`plannerTokenBudget`、`compressionRatio`、`compressionStrategy`、`memoryTruncatedSlots`；检索命中记录在 ACTION metadata（`searchHitIds`） | ✅（检索明细在动作 span，非 MODEL span） |
| 5 | 同一会话同一事实只出现一次 | C3/D1：去重后同一标记每 prompt 仅 1 次（`promptOccurrences=[0,1,1]`） | ✅ |
| 6 | 删除用户后长期记忆检索为空 | D6：删除 user_profile 后 prompt 不再含「偏好：」 | ✅ |
| 7 | 低预算场景必有强制收尾，答复非空 | 步预算耗尽时兜底内容已注入（非空），但 UI 仍以「[未完成]」开头；token 级低预算提示未实现 | ⚠️ 部分（E2 产品呈现/E1 未实现） |
| 8 | legacy prompt 与旧版逐字一致 | `mode=legacy` 链路跑通且无 token 字段；逐字一致性由既有 prompt 特征测试保障（535 全绿） | ⚠️ 现有测试覆盖，未做人工 diff |
| 9 | 448 单测 / 27 评测 / 16 快照全绿 | `Tests run: 535, Failures: 0, Errors: 0, Skipped: 1`；AgentEvalBaselineTest 27 行基线全绿；`ScenarioPlanDataGoldenTest` 快照全绿 | ✅（数量超基线） |

## 压测清单

`压测场景清单.md` 共 **44/67** 项已勾选（剩余 23 项）；未勾项均标注原因：真实模型 Key、paper 数据、embedding Key、产品决策（TTL/shadow/摘要/E2/E3）或未实现功能（H3 续跑、H4 回退、I4/I5）。

## 结论

自动化可验证部分全绿；剩余项全部依赖人工输入。需要人工提供的三选一：

1. 真实模型 Key：补 G1/G2/C7/E1/F5 与验收 #2；
2. paper 行情/候选数据：补 A10、F5；
3. 产品决策：D7 TTL、A9 shadow、E2 呈现、C2/C4/C5 摘要、E3、J3。

自动化阶段的运行记录见 `test-report.html`（十轮）与 `verification.md`；mock 工具见 `harness/README.md`。
