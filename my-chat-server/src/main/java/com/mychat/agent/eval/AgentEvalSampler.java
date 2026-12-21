package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.config.AgentEvalProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/** 采样与预算裁决：失败全量（0 token）、成功按场景抽样；超预算降级为 SKIPPED 而非失败。 */
@Component
public class AgentEvalSampler {

    private final AgentEvalAssessmentService assessments;
    private final AgentEvalProperties properties;

    /** 注入台账服务与评估配置。 */
    public AgentEvalSampler(AgentEvalAssessmentService assessments, AgentEvalProperties properties) {
        this.assessments = assessments;
        this.properties = properties;
    }

    /** 采样结论。 */
    public record Decision(boolean judge, String reason, String triggerType) {
    }

    /** 决定该 Run 是否进入 LLM judge。 */
    public Decision decide(AgentScenarioId scenario, String runId) {
        if (!properties.isEnabled() || !properties.isLlmEnabled()) {
            return new Decision(false, "LLM_DISABLED", "ONLINE");
        }
        if (assessments.llmTokensThisWeek() >= properties.getWeeklyTokenBudget()) {
            return new Decision(false, "SKIPPED_BUDGET", "ONLINE");
        }
        if (scenario == AgentScenarioId.PAPER_WAREHOUSE_ANALYST) {
            int used = assessments.countThisWeek(EvalDefinitions.QUALITY_WAREHOUSE,
                    "PASS", "WARN", "FAIL", "UNKNOWN");
            if (used >= properties.getWarehouseMaxPerWeek()) {
                return new Decision(false, "WEEKLY_CAP", "ONLINE");
            }
            return new Decision(true, "WAREHOUSE_ALL", "SAMPLED");
        }
        if (scenario == AgentScenarioId.MAIN_CHAT) {
            int used = assessments.countThisWeek(EvalDefinitions.QUALITY_MAIN_CHAT,
                    "PASS", "WARN", "FAIL", "UNKNOWN");
            if (used >= properties.getMainChatMaxPerWeek()) {
                return new Decision(false, "WEEKLY_CAP", "ONLINE");
            }
            if (properties.getMainChatRate() > 0
                    && ThreadLocalRandom.current().nextDouble() < properties.getMainChatRate()) {
                return new Decision(true, "MAIN_SAMPLE", "SAMPLED");
            }
            return new Decision(false, "NOT_SAMPLED", "ONLINE");
        }
        return new Decision(false, "SCENARIO_SAMPLE_ONLY", "ONLINE");
    }
}
