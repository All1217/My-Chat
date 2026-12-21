package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.config.AgentEvalProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 默认评估钩子：成功 → 记录质量（确定性/策略/抽样 judge）；非成功 → 失败诊断建事故。
 * 全程 fail-open，任何异常只告警。
 */
@Component
public class DefaultRunEvaluationHook implements AgentRunEvaluationHook {

    private static final Logger log = LoggerFactory.getLogger(DefaultRunEvaluationHook.class);

    private final AgentEvalProperties properties;
    private final RunQualityRecorder recorder;
    private final AgentEvalIncidentService incidents;

    /** 注入配置、质量记录与事故台账。 */
    public DefaultRunEvaluationHook(AgentEvalProperties properties,
                                    RunQualityRecorder recorder,
                                    AgentEvalIncidentService incidents) {
        this.properties = properties;
        this.recorder = recorder;
        this.incidents = incidents;
    }

    /** 按终态分流；异常只告警，不影响 Run。 */
    @Override
    public void afterRun(AgentRunRequest request, AgentScenarioProfile profile, AgentRunResult result) {
        if (!properties.isEnabled() || request == null || result == null) {
            return;
        }
        try {
            if (result.status() == AgentRunResult.Status.SUCCEEDED) {
                recorder.recordRun(request, profile, result);
            } else {
                incidents.onRunTerminal(request.context().runId());
            }
        } catch (RuntimeException exception) {
            log.warn("评估钩子失败 runId={}: {}", request.context().runId(), exception.getMessage());
        }
    }
}
