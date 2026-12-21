package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 场景质量契约：每个场景明确「评估单位 / 适用定义 / LLM rubric / 采样策略 / 备注」。
 * <p>
 * 看板覆盖率、未评估原因与新增场景接入检查都以本契约为准；测试断言 10 个场景全部有契约。
 */
@Component
public class ScenarioEvaluationContractRegistry {

    /** 单个场景的评估契约。 */
    public record Contract(AgentScenarioId scenario, String unit, List<String> definitionIds,
                           List<String> llmRubricIds, String sampling, String note) {
    }

    private static final Map<AgentScenarioId, Contract> CONTRACTS = build();

    /** 全部契约（按枚举顺序）。 */
    public List<Contract> all() {
        return List.copyOf(CONTRACTS.values());
    }

    /** 取场景契约；未登记返回 null。 */
    public Contract find(AgentScenarioId scenario) {
        return scenario == null ? null : CONTRACTS.get(scenario);
    }

    /** 是否覆盖该场景。 */
    public boolean has(AgentScenarioId scenario) {
        return scenario != null && CONTRACTS.containsKey(scenario);
    }

    /** 构建 10 个场景契约。 */
    private static Map<AgentScenarioId, Contract> build() {
        Map<AgentScenarioId, Contract> m = new LinkedHashMap<>();
        m.put(AgentScenarioId.MAIN_CHAT, new Contract(AgentScenarioId.MAIN_CHAT, "RUN",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC,
                        EvalDefinitions.QUALITY_MAIN_LOOP, EvalDefinitions.QUALITY_MAIN_CHAT),
                List.of(EvalDefinitions.QUALITY_MAIN_CHAT),
                "写盘+qriteria 触发质量环；主聊天 judge 10% 或上限 3/周",
                "质量环是生成期自我修订，judge 是事后抽样度量；未抽样/未写盘/缺 rubric 写 SKIPPED 原因"));
        m.put(AgentScenarioId.ROLEPLAY, new Contract(AgentScenarioId.ROLEPLAY, "SESSION",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC, EvalDefinitions.ROLEPLAY_RECAP),
                List.of(),
                "会话结束全量复盘（rp-eval-v2）；每 Run 只记确定性接地事实",
                "不新增 per-run LLM 评分；会话级复盘不摊到单轮；RAG 主线"));
        m.put(AgentScenarioId.PAPER_WAREHOUSE_ANALYST, new Contract(AgentScenarioId.PAPER_WAREHOUSE_ANALYST,
                "RUN", List.of(EvalDefinitions.QUALITY_DETERMINISTIC, EvalDefinitions.QUALITY_WAREHOUSE),
                List.of(EvalDefinitions.QUALITY_WAREHOUSE),
                "成功 Run 全量 judge，上限 10/周", "3 维 1–5 + 证据回验；缺独立金标只评过程合理性"));
        m.put(AgentScenarioId.PAPER_TRADER, new Contract(AgentScenarioId.PAPER_TRADER, "RUN",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC, EvalDefinitions.QUALITY_SCORE_REVIEW),
                List.of(EvalDefinitions.QUALITY_SCORE_REVIEW),
                "低量全评（结果来自现有 score-review）", "交易员质量策略；审单为嵌套 Run，businessRef=父 runId"));
        m.put(AgentScenarioId.PAPER_RESEARCH, new Contract(AgentScenarioId.PAPER_RESEARCH, "RUN",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC, EvalDefinitions.QUALITY_EXPLICIT_RUBRIC),
                List.of(EvalDefinitions.QUALITY_EXPLICIT_RUBRIC),
                "低量全评（业务传入 rubric）", "记录 rubricSha256 与原始分/PASS-FAIL"));
        m.put(AgentScenarioId.PAPER_TRADE_EVALUATOR, new Contract(AgentScenarioId.PAPER_TRADE_EVALUATOR,
                "RUN", List.of(EvalDefinitions.QUALITY_DETERMINISTIC), List.of(),
                "仅健康 + 确定性（评估员输出由业务/业绩页承载）", "阶段评估员结果与业绩指标 P2 投影"));
        m.put(AgentScenarioId.PAPER_TRADE_REVIEW, new Contract(AgentScenarioId.PAPER_TRADE_REVIEW,
                "RUN", List.of(EvalDefinitions.QUALITY_DETERMINISTIC), List.of(),
                "仅健康 + 确定性", "审单结论随交易员父 Run 查看"));
        m.put(AgentScenarioId.INTERVIEWER, new Contract(AgentScenarioId.INTERVIEWER, "RUN",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC, EvalDefinitions.QUALITY_SCORE_REVIEW),
                List.of(EvalDefinitions.QUALITY_SCORE_REVIEW),
                "样板场景：低量全评", "AI 面试官处于展望阶段，仅保留基础评估"));
        m.put(AgentScenarioId.CONTRACT_REVIEW, new Contract(AgentScenarioId.CONTRACT_REVIEW, "RUN",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC), List.of(),
                "样板场景：仅健康 + 确定性", "不建 LLM rubric，不进主线质量统计"));
        m.put(AgentScenarioId.WORKSPACE_AUDIT, new Contract(AgentScenarioId.WORKSPACE_AUDIT, "RUN",
                List.of(EvalDefinitions.QUALITY_DETERMINISTIC), List.of(),
                "样板场景：仅健康 + 确定性", "不建 LLM rubric，不进主线质量统计"));
        return m;
    }
}
