# SDD ledger — plan: temp/plan.md（Stage 1–4 完成）

Pre-flight: 各阶段接口在阶段内消费，无跨阶段冲突。

Task 1（阶段 1：计量与预算/终止）: complete
- tests: `\.\mvnw.cmd test` → 220 tests, 0 failures, 0 errors, 1 skipped
- S1 专项 9/9；零迁移/依赖/前端
Ruling: 未执行 commit（plan 明确不自动 commit）；cost: 用户需自行提交。
Final S1 review: 0 Critical / 4 Important / 8 Minor；4 Important 均按计划边界后移（worker 多轮 usage、general/retrieve_kb 计量、解析失败 usage、暂停 token 覆盖）。
Final: minor (deferred): replay planner usage、addStep 回退、收批异常 usage、metadata null、测试补强、model 空串、多余 import。

Task 2（阶段 2：评测脚手架 + 6 条冒烟）: complete
- tests: 226 tests, 0 failures, 1 skipped；AgentEvalRunnerTest 6/6
- 产物: target/agent-eval/report.md|json；生产代码零改动
Ruling: 用例人工构造（未用历史 paper_ai_run 脱敏样本）；cost: 代表性有限。
Final: minor (deferred): loader 相对路径、无 baseline diff、全 MAIN_CHAT。

Task 3（阶段 3：工具守门 + 审批闭环）: complete
- tests: 253 tests, 0 failures, 1 skipped；S3 专项 48/48；评测 8 条
- 零迁移/依赖/前端
Review S3: 1 Critical / 6 Important / 5 Minor。
Final: fixed C1 READ_ONLY+ask-tools 外键/幂等键失败（占位 step + 确定性 key）。
Final: fixed I1 审批过期/拒绝悬挂（step/run 收口 FAILED + isApproved TTL）。
Final: fixed I3 ask-tools 静默失效（启动期校验）。
Final: Ruling I2 真实工具计数不改变 maxToolCalls 预算（仍按动作步数；真实次数进 metrics）；cost: 无工具级硬预算。
Final: Ruling I4 Catalog 风险等级未参与守门（ask-tools 动作级、默认空）；cost: 高风险工具默认不审批。
Final: Ruling I5 /ai/agent 无鉴权/CORS/摘要未脱敏（仅加警示与 decidedBy 校验）；cost: 本机/内网外风险。
Final: Ruling I6 未用 @WebMvcTest、无真实 ToolCatalog 全量测试（standalone MockMvc 替代）；cost: 装配问题需人工启动暴露。
Final: fixed M1 格式回归。
Final: minor (deferred): findApprovalById 未用、ToolInvocationContext 字段未消费、ToolExecutionGuard.execute 无调用方、decide 无事务、VO 无 expiresAt、expiresHours 钳制、ask-tools 未 trim、controller 返回风格、无 Spring context 测试。

Task 4（阶段 4：resume 统一策略路径 + 收尾）: complete
- tests: `\.\mvnw.cmd test` → 265 tests, 0 failures, 0 errors, 1 skipped（BUILD SUCCESS，EXIT=0）
- S4 专项：DefaultAgentRuntimeResumeTest 3、WorkflowStrategyResumeTest 2、AgentEvalRunnerTest 10/10
- 产物：target/agent-eval/report.md|json（10 行）；docs/Agent Runtime运维与Profile规范.md 已更新
- 零迁移/依赖/前端
Review S4: 1 Critical / 6 Important / 7 Minor。
Final: fixed C1 审批未绑定 actionId：isApproved 校验 actionId + 改选动作重置审批；tests `shouldNotReuseApprovalForDifferentAction` / `shouldResetApprovalWhenActionChanges` RED→GREEN。
Final: fixed I2/I4 恢复链路测试不足：新增真实 WorkflowRunner+AgentLoop 的端到端 resume 测试，并 verify qualityPolicies/policy；suite 265/265。
Final: fixed I3 恢复后 token 总账变小：resume 注入 agent_run token 基线，AgentLoop 以基线替代 completedSteps 累加；test `shouldUseResumeBaselineInsteadOfDoubleCounting` RED→GREEN。
Final: fixed I5 APPROVED 过期后卡死：decideApproval 对 PENDING/APPROVED 过期统一转 EXPIRED 并收口 FAILED；test `shouldExpireApprovedApprovalOnDecide` RED→GREEN。
Final: fixed I6 startStep 改选动作时 actionId 不同步：返回已有行前更新 actionId/幂等键/状态；test `shouldUpdateStepActionWhenActionChanges` RED→GREEN。
Final: fixed I7 WorkflowStrategy 默认三参静默丢弃 completedSteps：改为抛 UnsupportedOperationException；test 更新为 RED→GREEN。
Final: fixed 文档 I14/I15：Trace 类型收敛为 MODEL/TOOL/APPROVAL，tool.errors 标注 Action 失败数，journal 回放限定非 READ_ONLY。
Final: fixed resume 校验 checkpoint.runId 与入参一致。
Final: minor (deferred): applyQuality 与 listener 重复写 run；resume 后耗时预算重新计时；replay 分支 toolCalls 未累加；WorkflowRunner 旧三参入口/未知策略无回归测试；GUARD_PAUSED 恢复后 decisions 历史未恢复；controller 返回风格与异常映射未统一。
