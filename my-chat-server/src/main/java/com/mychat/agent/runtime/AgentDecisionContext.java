package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** 决策器可见的不可变运行状态。 */
public record AgentDecisionContext(
        AgentRunRequest request,
        AgentScenarioProfile profile,
        List<AgentStepResult> completedSteps,
        int nextStepIndex,
        long elapsedMs,
        AgentUsageSink usageSink,
        String metaHint,
        String metaFeedback,
        String planLedger) {

    /** 默认不采集 usage 的空实现。 */
    public static final AgentUsageSink NOOP = (promptTokens, completionTokens, modelName) -> {
    };

    /** 固化步骤列表并兜底 usage 端口。 */
    public AgentDecisionContext {
        completedSteps = completedSteps == null ? List.of() : List.copyOf(completedSteps);
        usageSink = usageSink == null ? NOOP : usageSink;
        metaHint = metaHint == null ? "" : metaHint;
        metaFeedback = metaFeedback == null ? "" : metaFeedback;
        planLedger = planLedger == null ? "" : planLedger;
    }

    /** 兼容仅关心循环状态的调用方。 */
    public AgentDecisionContext(
            AgentRunRequest request,
            AgentScenarioProfile profile,
            List<AgentStepResult> completedSteps,
            int nextStepIndex,
            long elapsedMs) {
        this(request, profile, completedSteps, nextStepIndex, elapsedMs, NOOP, "", "", "");
    }

    /** 兼容 6 参调用：无元认知提示。 */
    public AgentDecisionContext(
            AgentRunRequest request,
            AgentScenarioProfile profile,
            List<AgentStepResult> completedSteps,
            int nextStepIndex,
            long elapsedMs,
            AgentUsageSink usageSink) {
        this(request, profile, completedSteps, nextStepIndex, elapsedMs, usageSink, "", "", "");
    }

    /** 兼容 8 参调用：无计划账本。 */
    public AgentDecisionContext(
            AgentRunRequest request,
            AgentScenarioProfile profile,
            List<AgentStepResult> completedSteps,
            int nextStepIndex,
            long elapsedMs,
            AgentUsageSink usageSink,
            String metaHint,
            String metaFeedback) {
        this(request, profile, completedSteps, nextStepIndex, elapsedMs, usageSink,
                metaHint, metaFeedback, "");
    }

    /** 是否有需要注入提示词的元认知内容。 */
    public boolean hasMetaHint() {
        return !metaHint.isBlank() || !metaFeedback.isBlank();
    }

    /** 是否有可渲染的计划账本。 */
    public boolean hasPlanLedger() {
        return !planLedger.isBlank();
    }
}
