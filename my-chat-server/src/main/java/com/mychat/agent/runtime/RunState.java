package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 一次运行的内存事实源：步骤、决策、工具计数与 token 账本。
 * <p>
 * DB 的 agent_run_step、工作集与 NDJSON 时间线都是它的投影，不再各自维护一份可变状态。
 */
final class RunState {

    private final List<AgentStepResult> steps;
    private final List<AgentDecision> decisions = new ArrayList<>();
    private final UsageLedger usage = new UsageLedger();
    private int toolCalls;
    private int finishRejections;

    /** 用已完成步骤初始化。 */
    private RunState(List<AgentStepResult> completedSteps) {
        this.steps = new ArrayList<>(completedSteps);
    }

    /** 从空步骤或 checkpoint 已完成步骤开一轮；Run 级基线优先于步骤累计。 */
    static RunState start(List<AgentStepResult> completedSteps, AgentRunRequest request) {
        RunState state = new RunState(completedSteps == null ? List.of() : completedSteps);
        if (hasResumeBaseline(request)) {
            state.usage.add(UsageLedger.number(request.parameters().get("resumePromptTokens")),
                    UsageLedger.number(request.parameters().get("resumeCompletionTokens")),
                    UsageLedger.text(request.parameters().get("resumeModelName")));
        } else {
            state.usage.addSteps(state.steps);
        }
        state.toolCalls = state.steps.stream()
                .mapToInt(step -> UsageLedger.number(step.metadata().get("toolCalls"))).sum();
        return state;
    }

    /** 下一个待执行步骤序号。 */
    int nextStepIndex() {
        return steps.size() + 1;
    }

    /** 已完成步骤的只读快照。 */
    List<AgentStepResult> steps() {
        return List.copyOf(steps);
    }

    /** 步骤数。 */
    int stepCount() {
        return steps.size();
    }

    /** 工具调用数，按步骤元数据累计。 */
    int toolCalls() {
        return toolCalls;
    }

    /** 本轮 finish 被拒次数（角色扮演未调动作 / 元认知否决）。 */
    int finishRejections() {
        return finishRejections;
    }

    /** 记录一次 finish 被拒。 */
    void incrementFinishRejections() {
        finishRejections++;
    }

    /** 记录一次动作决策。 */
    void addDecision(AgentDecision decision) {
        decisions.add(decision);
    }

    /** 已完成动作决策的只读快照。 */
    List<AgentDecision> decisions() {
        return List.copyOf(decisions);
    }

    /** token 账本。 */
    UsageLedger usage() {
        return usage;
    }

    /**
     * 记入动作步骤：planner 部分已在决策时入账，这里只补 worker 部分，避免重复计数。
     *
     * @param plannerPrompt     本步 Planner 输入 token（已入账，需扣除）
     * @param plannerCompletion 本步 Planner 输出 token（已入账，需扣除）
     */
    void addStep(AgentStepResult step, int plannerPrompt, int plannerCompletion) {
        int workerPrompt = UsageLedger.number(step.metadata().get("promptTokens")) - plannerPrompt;
        int workerCompletion = UsageLedger.number(
                step.metadata().get("completionTokens")) - plannerCompletion;
        usage.add(Math.max(0, workerPrompt), Math.max(0, workerCompletion),
                UsageLedger.text(step.metadata().get("modelName")));
        steps.add(step);
        toolCalls += UsageLedger.number(step.metadata().get("toolCalls"));
    }

    /** 是否携带 Run 级 token 基线（恢复请求）。 */
    private static boolean hasResumeBaseline(AgentRunRequest request) {
        Map<String, Object> parameters = request.parameters();
        return parameters.containsKey("resumePromptTokens")
                || parameters.containsKey("resumeCompletionTokens");
    }

    /**
     * 记入幂等回放步骤：token 计入总账，但工具调用次数不重复累计（保持历史口径）。
     */
    void addReplayStep(AgentStepResult step) {
        usage.add(UsageLedger.number(step.metadata().get("promptTokens")),
                UsageLedger.number(step.metadata().get("completionTokens")),
                UsageLedger.text(step.metadata().get("modelName")));
        steps.add(step);
    }
}
