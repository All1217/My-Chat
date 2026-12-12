package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.ObservationAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 面试官场景：固定阶段追问 + 结构化评分复核。 */
@Component
public final class InterviewerScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.INTERVIEWER)
            .version("phase5-v1")
            .allowedActions(Set.of("interview"))
            .allowedTools(Set.of())
            .maxSteps(5)
            // plan2 修正：原 0 会让动作后必然超预算，动作路径到不了 finish
            .maxToolCalls(4)
            .outputType("interview_assessment")
            .answerPolicy("interview-score")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("isolated-conversation")
            .contextPolicy("interviewer")
            .qualityPolicy("score-review")
            .systemConstraint("按 INTRO、TECHNICAL、SCENARIO、WRAP_UP 阶段推进；评分必须可人工复核。")
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 面试官 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "interviewer-smoke-001";
    }

    /** 具名答复策略。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new ObservationAnswerPolicy("interview-score"));
    }
}
