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
    /** 单次回读返回的最大字符数；超过用 offset 分页，避免长观察永远读不全。 */
    public static final int MAX_OBSERVATION_CHARS = 8_000;

    private final AgentRunStepMapper stepMapper;

    /** 注入步骤持久化。 */
    public RecallActionHandler(AgentRunStepMapper stepMapper) {
        this.stepMapper = stepMapper;
    }

    /** 动作声明：只读、无工具组；inputSchema 里同时给出 handle 与 offset。 */
    @Override
    public AgentAction action() {
        return new AgentAction(
                "recall",
                "回读工作集产物句柄对应步骤的观察：handle 指明步骤（如 art:s3#batch），"
                        + "offset 为可选起始字符下标（默认 0），单次最多返回 "
                        + MAX_OBSERVATION_CHARS + " 字",
                "{\"handle\":\"art:s3#batch\",\"offset\":0}",
                "artifact",
                AgentAction.SideEffectLevel.READ_ONLY);
    }

    /**
     * 从 handle 取 step，返回观察正文；成功返回一律先给一行头部，说明本次是全文还是哪一段，
     * 模型据此判断是否已读完，不必反复用同一参数重试。
     */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String handle = handle(decision);
        Matcher matcher = HANDLE.matcher(handle);
        if (!matcher.find()) {
            return result(stepIndex, handle, "",
                    "当前没有可回读的证据句柄（示例 art:s3#batch）；不要重复 recall，"
                            + "请直接回答，或先执行 search / file / retrieve_kb 产生证据", false);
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
        int total = body.length();
        int offset = offset(decision);
        if (offset >= total) {
            return result(stepIndex, handle, "",
                    "offset 超出观察长度（共 " + total + " 字符）；合法 offset 范围 0-" + total,
                    false);
        }
        int end = Math.min(offset + MAX_OBSERVATION_CHARS, total);
        // 头部之后空一行再给正文：一句话说清本次覆盖区间与是否已读完
        String observation = header(handle, offset, end, total)
                + "\n\n" + body.substring(offset, end);
        return result(stepIndex, handle, observation, "", true);
    }

    /**
     * 构造回读头部：全文说明总字数与「已返回全文」，分页说明本次区间与下一段 offset。
     */
    private static String header(String handle, int offset, int end, int total) {
        StringBuilder head = new StringBuilder("【回读 ").append(handle);
        if (offset == 0 && end == total) {
            return head.append("｜共 ").append(total).append(" 字｜本次已返回全文】").toString();
        }
        head.append("｜字符 ").append(offset).append('-').append(end)
                .append(" / 共 ").append(total);
        if (end < total) {
            head.append("｜后续用 offset=").append(end);
        } else {
            head.append("｜本次已返回末段");
        }
        return head.append("】").toString();
    }

    /** 解析 offset 参数；缺省或非法值按 0 处理。 */
    private static int offset(AgentDecision decision) {
        Object raw = decision.parameters().get("offset");
        if (raw == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(String.valueOf(raw).trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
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
