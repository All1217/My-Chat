package com.mychat.apps.papertrade.agent;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.CompletionRequest;
import com.mychat.agent.api.ScenarioCompletionPolicy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;

/** 搜集员完成契约：最近一次 paper_research 必须成功且通过 ResearchCardBatch 输出契约。 */
@Component
public class PaperResearchCompletionPolicy implements ScenarioCompletionPolicy {

    /** 只负责搜集员场景。 */
    @Override
    public AgentScenarioId scenarioId() {
        return AgentScenarioId.PAPER_RESEARCH;
    }

    /** 返回 null 允许 finish；否则返回可执行的重试原因。 */
    @Override
    public String check(CompletionRequest request) {
        AgentStepResult research = null;
        for (AgentStepResult step : request.steps()) {
            if ("paper_research".equals(step.actionId())) {
                research = step;
            }
        }
        if (research == null) {
            return "finish 前必须已有成功的 paper_research 动作";
        }
        if (research.status() != AgentStepResult.Status.SUCCEEDED) {
            return "最近一次 paper_research 动作未成功，请重新执行并确保卡片落库";
        }
        Map<String, Object> metadata = research.metadata();
        Object contract = metadata == null ? null : metadata.get("outputContract");
        if (!"PASSED".equals(String.valueOf(contract))) {
            String reason = metadata == null ? "" : String.valueOf(metadata.getOrDefault("outputContractReason", ""));
            String suffix = StringUtils.hasText(reason) ? ": " + reason : "";
            return "研究批次未通过代码级输出契约" + suffix
                    + "；请重新调用 paper_research，确保 upsertResearchCards 落库或 observation 为合法 ResearchCardBatch JSON";
        }
        return null;
    }
}
