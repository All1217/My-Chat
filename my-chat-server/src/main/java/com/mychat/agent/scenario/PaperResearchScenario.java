package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.PaperBatchAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 模拟炒股搜集员：只读研究 + 批量落库写工具。 */
@Component
public final class PaperResearchScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.PAPER_RESEARCH)
            .version("phase5-v1")
            .allowedActions(Set.of("paper_research", "general", "recall"))
            .allowedTools(Set.of("paper-market", "paper-research-feed", "paper-strategy",
                    "paper-note-batch", "web-search", "mcp-crawler"))
            .maxSteps(8)
            .maxToolCalls(10)
            .outputType("research_card_batch")
            .answerPolicy("paper-research")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("paper-research")
            .qualityPolicy("explicit-rubric")
            .systemConstraint("研究给定候选；终局用 upsertResearchCards 落库；禁止下单。")
            .plannerGuidance("""
                    【PAPER 强制规则】
                    1. 必须先调用动作 paper_research；卡片必须通过 upsertResearchCards 落库，服务端会从落库结果生成规范 ResearchCardBatch JSON 作为动作结果。
                    2. 动作成功后 finish=true，finalOutput 只写短确认（如 OK），不超过 200 字。
                    3. 严禁把 ResearchCardBatch / TradeDecisionBatch / StageEvalBatch 写入 finalOutput。
                    """)
            .finalOutputLimit(200)
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 搜集员 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "paper-research-smoke-001";
    }

    /** 批量观察答复策略。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new PaperBatchAnswerPolicy("paper-research",
                Set.of("paper_research")));
    }
}
