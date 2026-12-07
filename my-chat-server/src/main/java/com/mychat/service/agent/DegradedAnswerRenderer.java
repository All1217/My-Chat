package com.mychat.service.agent;

import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentStepResult;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 主链路「正确失败」渲染器：只对可降级失败产出确定性短文案，不调用模型。
 *
 * <p>约束：不写 reasoning、不展开完整工具结果，最多三行；空串表示放弃降级。
 */
@Component
public class DegradedAnswerRenderer {

    private static final int OBSERVATION_LIMIT = 200;

    /** 根据失败码渲染降级答复；不可降级返回空串。 */
    public String render(AgentRunResult result) {
        if (result == null || result.status() == AgentRunResult.Status.SUCCEEDED) {
            return "";
        }
        AgentFailureCode code = AgentFailureCode.fromName(
                text(result.metrics().get("failureCode")));
        if (code == null || !code.degradable()) {
            return "";
        }
        StringBuilder answer = new StringBuilder();
        answer.append("[未完成] ").append(code.userMessage()).append("。");
        if (!result.steps().isEmpty()) {
            answer.append("已完成 ").append(result.steps().size()).append(" 步；");
        }
        String observation = lastObservation(result);
        if (StringUtils.hasText(observation)) {
            answer.append("最后一步观察：").append(observation).append("。");
        }
        answer.append("\n可以：换个说法 / 让我缩小范围 / 分步继续。");
        String runId = text(result.metrics().get("runId"));
        if (StringUtils.hasText(runId)) {
            answer.append("已记录 Run：").append(runId).append("。");
        }
        return answer.toString();
    }

    /** 取最后一条非空观察，压平换行并截断，避免把长工具结果带进用户答复。 */
    private String lastObservation(AgentRunResult result) {
        for (int i = result.steps().size() - 1; i >= 0; i--) {
            AgentStepResult step = result.steps().get(i);
            String observation = step.observation();
            if (!StringUtils.hasText(observation)) {
                continue;
            }
            String flat = observation.replaceAll("\\s+", " ").trim();
            return flat.length() <= OBSERVATION_LIMIT
                    ? flat : flat.substring(0, OBSERVATION_LIMIT) + "…";
        }
        return "";
    }

    /** 安全转文本。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
