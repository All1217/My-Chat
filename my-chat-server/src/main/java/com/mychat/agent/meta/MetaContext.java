package com.mychat.agent.meta;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;

import java.util.List;
import java.util.Map;

/**
 * 元认知可见的运行快照。
 * <p>
 * 刻意不暴露 {@code RunState}（包内私有）：元认知只消费这些只读事实，避免反向依赖运行时内部状态。
 */
public record MetaContext(
        String runId,
        AgentRunRequest request,
        AgentScenarioProfile profile,
        List<AgentStepResult> steps,
        int nextStepIndex,
        long elapsedMs,
        int toolCalls,
        long tokensUsed) {

    /** 固化步骤列表，避免调用方后续改动影响评分。 */
    public MetaContext {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }

    /** 预算视图：从 request.parameters 读，与 TerminationPolicy 同源。 */
    public Budget budget() {
        Map<String, Object> parameters = request.parameters();
        return new Budget(
                number(parameters.get("maxDurationMs"), 180_000L),
                number(parameters.get("maxTokens"), 16_000L),
                Boolean.TRUE.equals(parameters.get("enforceTokens")));
    }

    /** 已完成动作步。 */
    public long succeededSteps() {
        return steps.stream().filter(step -> step.status() == AgentStepResult.Status.SUCCEEDED).count();
    }

    /** 最近一步是否失败，用于停滞检测。 */
    public boolean lastStepFailed() {
        return !steps.isEmpty()
                && steps.get(steps.size() - 1).status() == AgentStepResult.Status.FAILED;
    }

    /** 最近两步是否同动作，用于停滞检测。 */
    public boolean lastTwoSameAction() {
        if (steps.size() < 2) {
            return false;
        }
        String last = steps.get(steps.size() - 1).actionId();
        String previous = steps.get(steps.size() - 2).actionId();
        return !last.isBlank() && last.equals(previous);
    }

    /** 数字参数容错读取。 */
    private static long number(Object value, long fallback) {
        return value instanceof Number number ? number.longValue() : fallback;
    }

    /** Run 级预算视图。 */
    public record Budget(long maxDurationMs, long maxTokens, boolean enforceTokens) {
    }
}
