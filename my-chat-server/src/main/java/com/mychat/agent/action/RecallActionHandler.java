package com.mychat.agent.action;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentRunStepMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 只读回读动作：按工作集产物句柄取回 agent_run_step 的完整观察。 */
@Component
public class RecallActionHandler implements AgentActionHandler {

    private static final Pattern HANDLE = Pattern.compile("art:s(\\d+)(?:#[^\\s，。；;]*)?");
    private static final int RECALL_MAX_CHARS = 2_000;

    private final AgentRunStepMapper stepMapper;

    /** 注入步骤持久化。 */
    public RecallActionHandler(AgentRunStepMapper stepMapper) {
        this.stepMapper = stepMapper;
    }

    /** 动作声明：只读、无工具组。 */
    @Override
    public AgentAction action() {
        return new AgentAction(
                "recall",
                "按工作集产物句柄回读某一步的完整观察",
                "{\"handle\":\"art:s3#batch\"}",
                "artifact",
                AgentAction.SideEffectLevel.READ_ONLY);
    }

    /** 从 handle 取 step，返回截断后的完整观察。 */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String handle = handle(decision);
        Matcher matcher = HANDLE.matcher(handle);
        if (!matcher.find()) {
            return result(stepIndex, handle, "", "缺少可识别的 handle（示例 art:s3#batch）", false);
        }
        handle = matcher.group();
        int sourceStep = Integer.parseInt(matcher.group(1));
        String runId = request.context().runId();
        AgentRunStep step = stepMapper.selectOne(new LambdaQueryWrapper<AgentRunStep>()
                .eq(AgentRunStep::getRunId, runId)
                .eq(AgentRunStep::getStepType, "ACTION")
                .eq(AgentRunStep::getCheckpointIndex, sourceStep)
                .orderByDesc(AgentRunStep::getSequenceNo)
                .last("LIMIT 1"));
        if (step == null) {
            return result(stepIndex, handle, "", "未找到对应步骤: " + handle, false);
        }
        String body = step.getOutputSummary() == null ? "" : step.getOutputSummary();
        if (body.isBlank()) {
            return result(stepIndex, handle, "", "该步骤没有可回读的观察", false);
        }
        String text = body.length() <= RECALL_MAX_CHARS ? body
                : body.substring(0, RECALL_MAX_CHARS) + "\n…（已截断，原 " + body.length() + " 字符）";
        return result(stepIndex, handle, text, "", true);
    }

    /** 从 parameters.handle 或 instruction 中提取句柄。 */
    private static String handle(AgentDecision decision) {
        Object parameter = decision.parameters().get("handle");
        if (parameter != null && !String.valueOf(parameter).isBlank()) {
            return String.valueOf(parameter);
        }
        return decision.instruction() == null ? "" : decision.instruction();
    }

    /** 构造观察。 */
    private static AgentStepResult result(int stepIndex, String handle, String text,
                                          String error, boolean found) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("recallHandle", handle);
        metadata.put("recallFound", found);
        return new AgentStepResult(stepIndex, "recall",
                found ? AgentStepResult.Status.SUCCEEDED : AgentStepResult.Status.FAILED,
                found ? text : error, found ? null : error, metadata);
    }
}
