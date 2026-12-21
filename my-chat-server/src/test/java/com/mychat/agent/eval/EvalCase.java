package com.mychat.agent.eval;

import java.util.List;
import java.util.Map;

/** 一条离线 Agent 评测用例。 */
public record EvalCase(
        String id,
        String scenario,
        String layer,
        String goal,
        List<String> actions,
        List<String> tools,
        int maxSteps,
        int maxToolCalls,
        Map<String, Object> parameters,
        List<String> failingActions,
        List<String> askTools,
        Map<String, List<String>> actionToolGroups,
        Map<String, Integer> actionToolCalls,
        Map<String, String> actionObservations,
        List<CompletedStep> completedSteps,
        List<StubTurn> stubTurns,
        List<String> missingActions,
        List<String> blockedActions,
        int actionDelayMs,
        Expect expect,
        String answerPolicy,
        Boolean runnable) {

    /** 固化可空集合；answerPolicy 缺省 direct（兼容既有基线用例），runnable 缺省 true。 */
    public EvalCase {
        actions = actions == null ? List.of() : List.copyOf(actions);
        tools = tools == null ? List.of() : List.copyOf(tools);
        parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
        failingActions = failingActions == null ? List.of() : List.copyOf(failingActions);
        askTools = askTools == null ? List.of() : List.copyOf(askTools);
        actionToolGroups = actionToolGroups == null ? Map.of() : Map.copyOf(actionToolGroups);
        actionToolCalls = actionToolCalls == null ? Map.of() : Map.copyOf(actionToolCalls);
        actionObservations = actionObservations == null ? Map.of() : Map.copyOf(actionObservations);
        completedSteps = completedSteps == null ? List.of() : List.copyOf(completedSteps);
        stubTurns = stubTurns == null ? List.of() : List.copyOf(stubTurns);
        missingActions = missingActions == null ? List.of() : List.copyOf(missingActions);
        blockedActions = blockedActions == null ? List.of() : List.copyOf(blockedActions);
        answerPolicy = answerPolicy == null || answerPolicy.isBlank()
                ? "direct" : answerPolicy.trim();
        runnable = runnable == null ? Boolean.TRUE : runnable;
    }

    /** 恢复场景的已完成步骤。 */
    public record CompletedStep(
            int index,
            String actionId,
            String status,
            String observation,
            String errorMessage,
            Map<String, Object> metadata) {

        /** 固化可空字段。 */
        public CompletedStep {
            actionId = actionId == null ? "" : actionId;
            status = status == null || status.isBlank() ? "SUCCEEDED" : status;
            observation = observation == null ? "" : observation;
            errorMessage = errorMessage == null ? "" : errorMessage;
            metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }
    }

    /** 脚本化模型的一轮响应；raw 非空时直接作为原始模型输出（用于复现解析失败）。 */
    public record StubTurn(
            Map<String, Object> response,
            int promptTokens,
            int completionTokens,
            String model,
            String raw) {

        /** 固化 response 与模型名；raw 空白视为未提供。 */
        public StubTurn {
            response = response == null ? Map.of() : Map.copyOf(response);
            model = model == null || model.isBlank() ? "stub-model" : model;
            raw = raw == null || raw.isBlank() ? null : raw;
        }
    }

    /** 期望结果；可空字段表示不校验。 */
    public record Expect(
            String status,
            String terminationReason,
            Integer maxSteps,
            List<String> forbiddenActions,
            Integer minTokens,
            Integer toolCalls,
            Integer steps,
            String failureCode,
            Boolean degraded,
            Boolean outputNotEmpty,
            String guardRule) {

        /** 固化禁止动作集合。 */
        public Expect {
            forbiddenActions = forbiddenActions == null ? List.of() : List.copyOf(forbiddenActions);
        }
    }
}
