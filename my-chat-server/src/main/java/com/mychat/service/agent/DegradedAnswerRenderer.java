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

    /** 降级答复里能带出的观察长度：够说明已收集到什么，又不至于整页工具结果灌给用户。 */
    private static final int OBSERVATION_LIMIT = 1200;
    /** 只读回读动作：其观察是「【回读…】」头 + 某个片段，不适合当降级答复正文。 */
    private static final String RECALL_ACTION = "recall";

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
        String observation = bestObservation(result);
        if (StringUtils.hasText(observation)) {
            answer.append("已收集到的内容：").append(observation).append("。");
        }
        answer.append("\n可以：换个说法 / 让我缩小范围 / 分步继续。");
        String runId = text(result.metrics().get("runId"));
        if (StringUtils.hasText(runId)) {
            answer.append("已记录 Run：").append(runId).append("。");
        }
        return answer.toString();
    }

    /** 取信息量最大的一条观察：优先真实动作产出，跳过 recall 的回读头，再按长度挑。 */
    private String bestObservation(AgentRunResult result) {
        String best = pickObservation(result, true);
        if (best.isEmpty()) {
            best = pickObservation(result, false);
        }
        if (best.isEmpty()) {
            return "";
        }
        return best.length() <= OBSERVATION_LIMIT
                ? best : best.substring(0, OBSERVATION_LIMIT) + "…";
    }

    /** 按长度挑观察；skipRecall 为真时忽略只读回读步骤。 */
    private String pickObservation(AgentRunResult result, boolean skipRecall) {
        String best = "";
        for (AgentStepResult step : result.steps()) {
            if (skipRecall && RECALL_ACTION.equals(step.actionId())) {
                continue;
            }
            String observation = step.observation();
            if (!StringUtils.hasText(observation)) {
                continue;
            }
            String flat = observation.replaceAll("\\s+", " ").trim();
            if (flat.length() > best.length()) {
                best = flat;
            }
        }
        return best;
    }

    /** 安全转文本。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
