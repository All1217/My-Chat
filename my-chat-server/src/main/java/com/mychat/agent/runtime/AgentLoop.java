package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentApprovalProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 执行 Planner-Action-Observation 循环并统一收敛终态。 */
@Component
public class AgentLoop {

    private final ActionRegistry actions;
    private final AnswerPolicyRegistry answerPolicies;
    private final LoopGuard loopGuard;
    private final List<AgentRunListener> listeners;
    private final ActionExecutionJournal executionJournal;
    private final AgentRunControl runControl;
    private final AgentApprovalProperties approvalProperties;
    private final ActionOutputContractRegistry outputContracts;
    private final AgentTracePublisher tracePublisher;

    /** 兼容既有测试/调用方：无输出契约与 Trace 发布器时行为不变。 */
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties) {
        this(actions, answerPolicies, loopGuard, listeners, executionJournal,
                runControl, approvalProperties,
                new ActionOutputContractRegistry(List.of()),
                new AgentTracePublisher(List.of()));
    }

    /** 兼容既有测试/调用方：无 Trace 发布器时行为不变。 */
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties,
                     ActionOutputContractRegistry outputContracts) {
        this(actions, answerPolicies, loopGuard, listeners, executionJournal,
                runControl, approvalProperties, outputContracts,
                new AgentTracePublisher(List.of()));
    }

    /** 注入运行期扩展点、动作输出契约与 Trace 发布器。 */
    @org.springframework.beans.factory.annotation.Autowired
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties,
                     ActionOutputContractRegistry outputContracts,
                     AgentTracePublisher tracePublisher) {
        this.actions = actions;
        this.answerPolicies = answerPolicies;
        this.loopGuard = loopGuard;
        this.listeners = List.copyOf(listeners);
        this.executionJournal = executionJournal;
        this.runControl = runControl;
        this.approvalProperties = approvalProperties;
        this.outputContracts = outputContracts == null
                ? new ActionOutputContractRegistry(List.of()) : outputContracts;
        this.tracePublisher = tracePublisher == null
                ? new AgentTracePublisher(List.of()) : tracePublisher;
    }

    /** 在 Profile 预算和白名单内执行循环。 */
    public AgentRunResult run(AgentRunRequest request, AgentScenarioProfile profile,
                              DecisionEngine decisionEngine) {
        return run(request, profile, decisionEngine, List.of());
    }

    /** 从安全 checkpoint 的已完成步骤继续执行。 */
    public AgentRunResult run(AgentRunRequest request, AgentScenarioProfile profile,
                              DecisionEngine decisionEngine, List<AgentStepResult> completedSteps) {
        long startedAt = System.currentTimeMillis();
        List<AgentStepResult> steps = new ArrayList<>(
                completedSteps == null ? List.of() : completedSteps);
        List<AgentDecision> decisions = new ArrayList<>();
        UsageTotals totals = new UsageTotals();
        if (hasResumeBaseline(request)) {
            totals.add(number(request.parameters().get("resumePromptTokens")),
                    number(request.parameters().get("resumeCompletionTokens")),
                    text(request.parameters().get("resumeModelName")));
        } else {
            totals.addSteps(steps);
        }
        int toolCalls = steps.stream().mapToInt(step -> number(step.metadata().get("toolCalls"))).sum();
        notifyRunStarted(request, profile);

        // 1. 每轮先检查外部终止信号和预算。
        for (int stepIndex = steps.size() + 1; stepIndex <= profile.maxSteps(); stepIndex++) {
            AgentRunResult interrupted = checkInterruption(request, steps, startedAt, toolCalls, totals);
            if (interrupted != null) {
                return complete(request, interrupted);
            }

            // 2. 获取并校验结构化决策；同时收集本次 Planner 调用的 usage。
            int[] plannerUsage = new int[2];
            String[] plannerModel = {""};
            AgentDecision decision;
            try {
                decision = decisionEngine.decide(new AgentDecisionContext(
                        request, profile, List.copyOf(steps), stepIndex,
                        System.currentTimeMillis() - startedAt,
                        (promptTokens, completionTokens, modelName) -> {
                            plannerUsage[0] += Math.max(0, promptTokens);
                            plannerUsage[1] += Math.max(0, completionTokens);
                            if (modelName != null && !modelName.isBlank()) {
                                plannerModel[0] = modelName;
                            }
                        }));
            } catch (Exception exception) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                return complete(request, result(AgentRunResult.Status.FAILED, "", steps,
                        "决策失败: " + exception.getMessage(), startedAt, toolCalls, totals,
                        AgentFailureCode.DECISION_ERROR));
            }
            if (decision == null) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                return complete(request, result(AgentRunResult.Status.FAILED, "", steps,
                        "决策器返回空结果", startedAt, toolCalls, totals,
                        AgentFailureCode.DECISION_ERROR));
            }
            if (decision.finish()) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                String output = answerPolicies.require(profile.answerPolicy()).answer(request, decision, steps);
                return complete(request, result(AgentRunResult.Status.SUCCEEDED, output, steps,
                        null, startedAt, toolCalls, totals, AgentFailureCode.DECISION_FINISH));
            }

            LoopGuard.Detection detection = loopGuard.detect(decision, decisions, steps);
            if (detection.hit()) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                publishGuardrail(request, detection, decision, stepIndex);
                return complete(request, result(AgentRunResult.Status.PAUSED, "", steps,
                        detection.message(), startedAt, toolCalls, totals,
                        AgentFailureCode.GUARD_PAUSED));
            }
            decisions.add(decision);

            AgentActionHandler handler;
            try {
                handler = requireAllowedAction(profile, decision.actionId());
            } catch (IllegalArgumentException exception) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                return complete(request, result(AgentRunResult.Status.FAILED, "", steps,
                        exception.getMessage(), startedAt, toolCalls, totals,
                        AgentFailureCode.ACTION_NOT_ALLOWED));
            }
            ActionExecutionJournal.Preparation preparation =
                    executionJournal.prepare(request, decision, handler.action(), stepIndex);
            if (preparation.replayResult() != null) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                AgentStepResult replay = preparation.replayResult();
                totals.addStep(replay);
                steps.add(replay);
                notifyStepCompleted(request, replay);
                continue;
            }
            if (!preparation.proceed()) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                return complete(request, result(AgentRunResult.Status.PAUSED, "", steps,
                        preparation.blockedReason(), startedAt, toolCalls, totals,
                        AgentFailureCode.PREPARE_BLOCKED));
            }
            if (requiresApproval(handler, request, decision, stepIndex)) {
                totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0]);
                executionJournal.requestApproval(request, decision, handler.action(),
                        stepIndex, preparation.idempotencyKey());
                return complete(request, result(AgentRunResult.Status.WAITING_APPROVAL, "", steps,
                        "动作等待批准: " + decision.actionId(), startedAt, toolCalls, totals,
                        AgentFailureCode.APPROVAL_WAIT));
            }

            // 3. 执行动作；失败作为结构化观察回灌，允许 Planner 改选动作。
            notifyStepStarted(request, decision, stepIndex);
            AgentStepResult step = withPlannerUsage(
                    execute(handler, request, decision, stepIndex), plannerUsage, plannerModel[0]);
            step = outputContracts.apply(step);
            steps.add(step);
            notifyStepCompleted(request, step);
            toolCalls += number(step.metadata().get("toolCalls"));
            totals.addStep(step);
            // 预算仍按「动作步数」计数，避免真实工具次数改变五条 paper 链路的默认预算语义。
            if (steps.size() > profile.maxToolCalls()) {
                return complete(request, result(AgentRunResult.Status.BUDGET_EXHAUSTED, "", steps,
                        "超过最大工具调用预算", startedAt, toolCalls, totals,
                        AgentFailureCode.TOOL_BUDGET));
            }
        }
        // 步预算耗尽：用已收集到的最实质观察做一次「强制收尾」，避免拿到证据却只回[未完成]
        return complete(request, result(AgentRunResult.Status.BUDGET_EXHAUSTED,
                bestObservation(steps), steps,
                "超过最大步骤预算", startedAt, toolCalls, totals, AgentFailureCode.STEP_BUDGET));
    }

    /** 取已成功步骤里最实质的观察（跳过回读类动作），作为预算耗尽时的兜底答复。 */
    static String bestObservation(List<AgentStepResult> steps) {
        String best = "";
        for (AgentStepResult step : steps) {
            if (step == null || step.status() != AgentStepResult.Status.SUCCEEDED) {
                continue;
            }
            String action = step.actionId() == null ? "" : step.actionId();
            if ("recall".equals(action) || "read_artifact".equals(action)
                    || "search_evidence".equals(action)) {
                continue;
            }
            String observation = step.observation();
            if (observation == null || observation.isBlank()) {
                continue;
            }
            String text = observation.trim();
            if (text.length() > best.length()) {
                best = text;
            }
        }
        return best.length() <= 4_000 ? best : best.substring(0, 4_000) + "…";
    }

    /** 校验动作已注册且在场景白名单。 */
    private AgentActionHandler requireAllowedAction(AgentScenarioProfile profile, String actionId) {
        if (!profile.allowedActions().contains(actionId)) {
            throw new IllegalArgumentException("场景不允许动作: " + actionId);
        }
        return actions.require(actionId);
    }

    /** 判断动作是否必须人工批准：动作级高危，或动作声明的工具组命中 ask-tools。 */
    private boolean requiresApproval(AgentActionHandler handler, AgentRunRequest request,
                                     AgentDecision decision, int stepIndex) {
        AgentAction action = handler.action();
        boolean highRiskWrite = action.sideEffectLevel() == AgentAction.SideEffectLevel.HIGH_RISK_WRITE;
        List<String> askTools = approvalProperties == null || approvalProperties.getAskTools() == null
                ? List.of() : approvalProperties.getAskTools();
        boolean asksTool = !askTools.isEmpty() && handler.toolGroups().stream()
                .anyMatch(askTools::contains);
        return (highRiskWrite || asksTool)
                && !executionJournal.isApproved(request, stepIndex, decision.actionId());
    }

    /** 捕获动作异常并转为失败步骤。 */
    private AgentStepResult execute(AgentActionHandler handler, AgentRunRequest request,
                                    AgentDecision decision, int stepIndex) {
        try {
            AgentStepResult result = handler.handle(request, decision, stepIndex);
            if (result == null) {
                throw new IllegalStateException("动作返回空结果");
            }
            return result;
        } catch (Exception exception) {
            return new AgentStepResult(stepIndex, decision.actionId(), AgentStepResult.Status.FAILED,
                    "", exception.getMessage(), Map.of("recoverable", true));
        }
    }

    /** 把本轮 Planner usage 合并进动作步骤的元数据。 */
    private AgentStepResult withPlannerUsage(AgentStepResult step, int[] plannerUsage,
                                             String plannerModel) {
        if (plannerUsage[0] == 0 && plannerUsage[1] == 0
                && (plannerModel == null || plannerModel.isBlank())) {
            return step;
        }
        Map<String, Object> metadata = new LinkedHashMap<>(step.metadata());
        int promptTokens = number(metadata.get("promptTokens")) + plannerUsage[0];
        int completionTokens = number(metadata.get("completionTokens")) + plannerUsage[1];
        metadata.put("promptTokens", promptTokens);
        metadata.put("completionTokens", completionTokens);
        metadata.put("tokenUsage", promptTokens + completionTokens);
        String modelName = text(metadata.get("modelName"));
        if (modelName.isBlank() && plannerModel != null && !plannerModel.isBlank()) {
            modelName = plannerModel;
        }
        metadata.put("modelName", modelName);
        return new AgentStepResult(step.index(), step.actionId(), step.status(),
                step.observation(), step.errorMessage(), metadata);
    }

    /** 恢复请求是否携带 Run 级 token 基线。 */
    private boolean hasResumeBaseline(AgentRunRequest request) {
        return request.parameters().containsKey("resumePromptTokens")
                || request.parameters().containsKey("resumeCompletionTokens");
    }

    /** 检查取消、暂停、耗时和 token 预算。 */
    private AgentRunResult checkInterruption(AgentRunRequest request, List<AgentStepResult> steps,
                                             long startedAt, int toolCalls, UsageTotals totals) {
        if (Boolean.TRUE.equals(request.parameters().get("cancelled"))
                || runControl.isCancelled(request.context().runId())) {
            return result(AgentRunResult.Status.CANCELLED, "", steps, "运行已取消",
                    startedAt, toolCalls, totals, AgentFailureCode.CANCELLED);
        }
        if (Boolean.TRUE.equals(request.parameters().get("paused"))) {
            return result(AgentRunResult.Status.PAUSED, "", steps, "运行已暂停",
                    startedAt, toolCalls, totals, AgentFailureCode.PAUSED_BY_SIGNAL);
        }
        long elapsed = System.currentTimeMillis() - startedAt;
        if (elapsed > longNumber(request.parameters().get("maxDurationMs"), Long.MAX_VALUE)) {
            return result(AgentRunResult.Status.BUDGET_EXHAUSTED, "", steps, "超过耗时预算",
                    startedAt, toolCalls, totals, AgentFailureCode.DURATION_BUDGET);
        }
        if (Boolean.TRUE.equals(request.parameters().get("enforceTokens"))
                && totals.tokens() > longNumber(request.parameters().get("maxTokens"), Long.MAX_VALUE)) {
            return result(AgentRunResult.Status.BUDGET_EXHAUSTED, "", steps, "超过 token 预算",
                    startedAt, toolCalls, totals, AgentFailureCode.TOKEN_BUDGET);
        }
        return null;
    }

    /** 构造统一运行结果和指标；终止原因同时写历史字符串与契约枚举名。 */
    private AgentRunResult result(AgentRunResult.Status status, String output,
                                  List<AgentStepResult> steps, String error, long startedAt,
                                  int toolCalls, UsageTotals totals, AgentFailureCode failureCode) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("elapsedMs", System.currentTimeMillis() - startedAt);
        metrics.put("stepCount", steps.size());
        metrics.put("toolCalls", toolCalls);
        metrics.put("tokenUsage", totals.tokens());
        metrics.put("promptTokens", totals.promptTokens());
        metrics.put("completionTokens", totals.completionTokens());
        metrics.put("modelName", totals.modelName());
        metrics.put("actionCount", steps.size());
        metrics.put("terminationReason", failureCode.name());
        metrics.put("failureCode", failureCode.name());
        return new AgentRunResult(status, output, steps, error, metrics);
    }

    /** 将数值元数据安全转换为整数。 */
    private int number(Object value) {
        return value instanceof Number number ? Math.max(0, number.intValue()) : 0;
    }

    /** 将配置值安全转换为长整数。 */
    private long longNumber(Object value, long fallback) {
        return value instanceof Number number ? Math.max(0, number.longValue()) : fallback;
    }

    /** 将元数据安全转换为文本。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 通知运行开始。 */
    private void notifyRunStarted(AgentRunRequest request, AgentScenarioProfile profile) {
        listeners.forEach(listener -> listener.onRunStarted(request, profile));
    }

    /** 通知步骤开始。 */
    private void notifyStepStarted(AgentRunRequest request, AgentDecision decision, int index) {
        listeners.forEach(listener -> listener.onStepStarted(request, decision, index));
    }

    /** 通知步骤结束。 */
    private void notifyStepCompleted(AgentRunRequest request, AgentStepResult result) {
        listeners.forEach(listener -> listener.onStepCompleted(request, result));
    }

    /** 通知运行结束并返回结果；补充 runId 供主链路降级交付与排障使用。 */
    private AgentRunResult complete(AgentRunRequest request, AgentRunResult result) {
        Map<String, Object> metrics = new LinkedHashMap<>(result.metrics());
        metrics.put("runId", request.context().runId());
        metrics.put("scenario", request.context().scenarioId().name());
        AgentRunResult enriched = new AgentRunResult(
                result.status(), result.output(), result.steps(), result.errorMessage(), metrics);
        listeners.forEach(listener -> listener.onRunCompleted(request, enriched));
        return enriched;
    }

    /** 守卫命中时发布 GUARDRAIL Span，保留规则、动作与失败码，不回灌指令原文。 */
    private void publishGuardrail(AgentRunRequest request, LoopGuard.Detection detection,
                                  AgentDecision decision, int stepIndex) {
        String runId = request.context().runId();
        tracePublisher.publish(new AgentTraceEvent(
                runId,
                runId + "-guard-" + stepIndex,
                null,
                AgentTraceEvent.Type.GUARDRAIL,
                AgentStepResult.Status.SUCCEEDED,
                detection.rule().name(),
                "",
                detection.message(),
                List.of(),
                0,
                null,
                Map.of(
                        "scenario", request.context().scenarioId().name(),
                        "rule", detection.rule().name(),
                        "actionId", decision.actionId(),
                        "failureCode", AgentFailureCode.GUARD_PAUSED.name())));
    }

    /** 本轮 Run 的 token 与模型名累计。 */
    private final class UsageTotals {

        private int promptTokens;
        private int completionTokens;
        private String modelName = "";

        /** 累加一次模型调用。 */
        private void add(int prompt, int completion, String model) {
            promptTokens += Math.max(0, prompt);
            completionTokens += Math.max(0, completion);
            if (model != null && !model.isBlank()) {
                modelName = model;
            }
        }

        /** 从已完成 checkpoint 步骤恢复累计。 */
        private void addSteps(List<AgentStepResult> steps) {
            for (AgentStepResult step : steps) {
                int prompt = number(step.metadata().get("promptTokens"));
                int completion = number(step.metadata().get("completionTokens"));
                int total = number(step.metadata().get("tokenUsage"));
                if (total > prompt + completion) {
                    completion += total - prompt - completion;
                }
                add(prompt, completion, text(step.metadata().get("modelName")));
            }
        }

        /** 累加动作步骤的 token。 */
        private void addStep(AgentStepResult step) {
            add(number(step.metadata().get("promptTokens")),
                    number(step.metadata().get("completionTokens")),
                    text(step.metadata().get("modelName")));
        }

        /** 总 token。 */
        private int tokens() {
            return promptTokens + completionTokens;
        }

        /** 输入 token。 */
        private int promptTokens() {
            return promptTokens;
        }

        /** 输出 token。 */
        private int completionTokens() {
            return completionTokens;
        }

        /** 最近一次非空模型名。 */
        private String modelName() {
            return modelName;
        }
    }
}
