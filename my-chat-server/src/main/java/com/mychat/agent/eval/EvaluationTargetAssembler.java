package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.config.AgentEvalProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 评估目标装配：把「用户目标 + 最终输出 + 动作观察摘要 + 引用/证据 + 契约状态」合成 judge 输入。
 * <p>
 * 解决「只评 finalOutput（PAPER 场景常为 OK）」的问题；统一截断与脱敏，证据用 stepId/artifactId 句柄。
 */
@Component
public class EvaluationTargetAssembler {

    private final AgentEvalProperties properties;

    /** 注入评估配置（输入 token 上限）。 */
    public EvaluationTargetAssembler(AgentEvalProperties properties) {
        this.properties = properties;
    }

    /** 装配后的评估目标。 */
    public record Target(String text, int chars) {
    }

    /** 按 definition 的目标范围装配评估材料。 */
    public Target assemble(AgentRunRequest request, AgentScenarioProfile profile,
                           AgentRunResult result, String definitionId) {
        int maxChars = Math.max(1200, properties.getJudgeInputMaxTokens() * 2);
        StringBuilder sb = new StringBuilder();
        sb.append("【场景】").append(profile == null ? "" : profile.scenarioId().name())
                .append("；定义 ").append(definitionId).append("\n");
        sb.append("【用户目标】\n")
                .append(AgentEvalSanitizer.truncate(AgentEvalSanitizer.redact(
                        request == null ? "" : request.input()), 800)).append("\n");
        String output = result == null || result.output() == null ? "" : result.output();
        sb.append("【最终输出】\n")
                .append(AgentEvalSanitizer.truncate(AgentEvalSanitizer.redact(output), 1200))
                .append("\n");
        if (result != null) {
            appendSteps(sb, result.steps());
        }
        return cap(sb.toString(), maxChars);
    }

    /**
     * 从持久化事实装配评估材料（异步 judge 用）：输入/输出摘要 + 步骤观察摘要 + 引用/契约。
     */
    public Target assembleFromDb(com.mychat.entity.po.AgentRun run,
                                 List<com.mychat.entity.po.AgentRunStep> steps,
                                 String definitionId) {
        int maxChars = Math.max(1200, properties.getJudgeInputMaxTokens() * 2);
        StringBuilder sb = new StringBuilder();
        sb.append("【场景】").append(run == null ? "" : run.getScenario())
                .append("；定义 ").append(definitionId).append("\n");
        sb.append("【用户目标】\n")
                .append(AgentEvalSanitizer.truncate(AgentEvalSanitizer.redact(
                        run == null || run.getInputSummary() == null ? "" : run.getInputSummary()),
                        800)).append("\n");
        sb.append("【最终输出】\n")
                .append(AgentEvalSanitizer.truncate(AgentEvalSanitizer.redact(
                        run == null || run.getOutputSummary() == null ? "" : run.getOutputSummary()),
                        1200)).append("\n");
        sb.append("【动作观察摘要】\n");
        if (steps == null || steps.isEmpty()) {
            sb.append("（无步骤）\n");
        } else {
            int from = Math.max(0, steps.size() - 6);
            for (int i = from; i < steps.size(); i++) {
                com.mychat.entity.po.AgentRunStep step = steps.get(i);
                if (step == null || step.getOutputSummary() == null
                        || step.getOutputSummary().isBlank()) {
                    continue;
                }
                sb.append("- ").append(step.getActionId() == null ? step.getStepType()
                                : step.getActionId())
                        .append(": ").append(AgentEvalSanitizer.truncate(
                                AgentEvalSanitizer.redact(step.getOutputSummary()), 600))
                        .append("\n");
                if (step.getCitations() != null && !step.getCitations().isEmpty()) {
                    sb.append("  引用：").append(AgentEvalSanitizer.truncate(
                            AgentEvalSanitizer.redact(String.valueOf(step.getCitations())), 300))
                            .append("\n");
                }
                Map<String, Object> meta = step.getMetadata() == null ? Map.of() : step.getMetadata();
                if (meta.get("outputContract") != null) {
                    sb.append("  契约：").append(meta.get("outputContract")).append("\n");
                }
                if (meta.get("guardrailRule") != null) {
                    sb.append("  守卫命中：").append(meta.get("guardrailRule")).append("\n");
                }
            }
        }
        return cap(sb.toString(), maxChars);
    }

    /** 按 token 预算截断。 */
    private Target cap(String text, int maxChars) {
        String capped = text.length() > maxChars
                ? text.substring(0, maxChars) + "\n…[目标已按 token 预算截断]" : text;
        return new Target(capped, capped.length());
    }

    /** 追加动作观察摘要与引用（最近 5 个成功步骤，每步 ≤ 600 字）。 */
    private void appendSteps(StringBuilder sb, List<AgentStepResult> steps) {
        if (steps == null || steps.isEmpty()) {
            sb.append("【动作观察摘要】\n（无动作步骤）\n");
            return;
        }
        sb.append("【动作观察摘要】\n");
        int from = Math.max(0, steps.size() - 5);
        for (int i = from; i < steps.size(); i++) {
            AgentStepResult step = steps.get(i);
            if (step == null || step.status() != AgentStepResult.Status.SUCCEEDED) {
                continue;
            }
            sb.append("- step ").append(step.index()).append(" [").append(step.actionId())
                    .append("]: ")
                    .append(AgentEvalSanitizer.truncate(AgentEvalSanitizer.redact(
                            step.observation()), 600)).append("\n");
            Object citations = step.metadata() == null ? null : step.metadata().get("citations");
            if (citations instanceof List<?> list && !list.isEmpty()) {
                sb.append("  引用：")
                        .append(AgentEvalSanitizer.truncate(
                                AgentEvalSanitizer.redact(String.valueOf(list)), 300))
                        .append("\n");
            }
            Object contract = step.metadata() == null ? null
                    : step.metadata().get("outputContract");
            if (contract != null) {
                sb.append("  契约：").append(contract).append("\n");
            }
            Object guard = step.metadata() == null ? null : step.metadata().get("guardrailRule");
            if (guard != null) {
                sb.append("  守卫命中：").append(guard).append("\n");
            }
        }
    }
}
