package com.mychat.agent.meta;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;

/** 未启用元认知时的短路实现：所有触点都是空操作。 */
public final class NoopMetaCognition implements MetaCognition {

    /** 单例足够，无状态。 */
    public static final NoopMetaCognition INSTANCE = new NoopMetaCognition();

    /** 不启用。 */
    @Override
    public boolean active(AgentScenarioProfile profile) {
        return false;
    }

    /** 包络退化为固定上限。 */
    @Override
    public BudgetEnvelope envelope(AgentRunRequest request, AgentScenarioProfile profile) {
        return BudgetEnvelope.of(profile);
    }

    /** 无指令。 */
    @Override
    public void beforeStep(MetaContext ctx) {
    }

    /** 不记录。 */
    @Override
    public void afterStep(MetaContext ctx, AgentStepResult step) {
    }

    /** 直接允许停止，保持旧行为。 */
    @Override
    public StopGate.Decision adjudicate(MetaContext ctx, AgentDecision decision) {
        return new StopGate.Decision(true, "MODEL_FINISH", "");
    }

    /** 无提示。 */
    @Override
    public String plannerHint(String runId) {
        return "";
    }

    /** 无反馈。 */
    @Override
    public String reflectionFeedback(String runId) {
        return "";
    }

    /** 无用量。 */
    @Override
    public MetaUsage drainUsage(String runId) {
        return MetaUsage.ZERO;
    }

    /** 无账本。 */
    @Override
    public String planRender(String runId) {
        return "";
    }

    /** 未裁决。 */
    @Override
    public String stopReason(String runId) {
        return "";
    }

    /** 无状态可清。 */
    @Override
    public void forget(String runId) {
    }
}
