package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.meta.BudgetEnvelope;
import com.mychat.agent.meta.MetaCognition;
import com.mychat.agent.meta.MetaContext;
import com.mychat.agent.meta.MetaUsage;
import com.mychat.agent.meta.NoopMetaCognition;
import com.mychat.agent.meta.StopGate;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentApprovalProperties;
import com.mychat.utils.TurnStreamContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 执行 Planner-Action-Observation 循环并统一收敛终态。
 * <p>
 * 怎么读：{@link #run} 只做「建状态 → 跑循环 → 收口」三件事；终止裁决统一产出
 * {@link Termination}，token 只在决策入账与动作入账两处累加，避免每条退出路径各写一份。
 */
@Component
public class AgentLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentLoop.class);

    /** 兜底答复跳过的回读类动作：它们只搬运证据，不代表任务结论。 */
    private static final List<String> REPLAY_ACTIONS =
            List.of("recall", "read_artifact", "search_evidence");

    /** 同一轮里 finish 被驳回的最大次数；超过就放行，避免"驳回—再交付"死循环。 */
    private static final int MAX_FINISH_REJECTIONS = 3;

    private final ActionRegistry actions;
    private final AnswerPolicyRegistry answerPolicies;
    private final LoopGuard loopGuard;
    private final List<AgentRunListener> listeners;
    private final ActionExecutionJournal executionJournal;
    private final AgentRunControl runControl;
    private final AgentApprovalProperties approvalProperties;
    private final ActionOutputContractRegistry outputContracts;
    private final AgentTracePublisher tracePublisher;
    private final TerminationPolicy terminationPolicy = new TerminationPolicy();
    private final MetaCognition meta;

    /** 兼容既有测试/调用方：无输出契约与 Trace 发布器时行为不变。 */
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties) {
        this(actions, answerPolicies, loopGuard, listeners, executionJournal,
                runControl, approvalProperties,
                new ActionOutputContractRegistry(List.of()),
                new AgentTracePublisher(List.of()),
                NoopMetaCognition.INSTANCE);
    }

    /** 兼容既有测试/调用方：无 Trace 发布器时行为不变。 */
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties,
                     ActionOutputContractRegistry outputContracts) {
        this(actions, answerPolicies, loopGuard, listeners, executionJournal,
                runControl, approvalProperties, outputContracts,
                new AgentTracePublisher(List.of()),
                NoopMetaCognition.INSTANCE);
    }

    /** 兼容既有测试/调用方：无元认知时行为与改造前一致。 */
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties,
                     ActionOutputContractRegistry outputContracts,
                     AgentTracePublisher tracePublisher) {
        this(actions, answerPolicies, loopGuard, listeners, executionJournal, runControl,
                approvalProperties, outputContracts, tracePublisher, NoopMetaCognition.INSTANCE);
    }

    /** 注入运行期扩展点、动作输出契约、Trace 发布器与元认知。 */
    @org.springframework.beans.factory.annotation.Autowired
    public AgentLoop(ActionRegistry actions, AnswerPolicyRegistry answerPolicies,
                     LoopGuard loopGuard, List<AgentRunListener> listeners,
                     ActionExecutionJournal executionJournal, AgentRunControl runControl,
                     AgentApprovalProperties approvalProperties,
                     ActionOutputContractRegistry outputContracts,
                     AgentTracePublisher tracePublisher,
                     MetaCognition meta) {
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
        this.meta = meta == null ? NoopMetaCognition.INSTANCE : meta;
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
        RunState state = RunState.start(completedSteps, request);
        BudgetEnvelope envelope = meta.envelope(request, profile);
        notifyRunStarted(request, profile);
        Termination termination;
        AgentRunResult result;
        try {
            termination = iterate(request, profile, decisionEngine, state, startedAt, envelope);
            result = finish(request, profile, termination, state, startedAt);
        } finally {
            // 步号只在循环内有效，退出后必须清掉，避免下一轮思考挂错步骤
            TurnStreamContext.clearStep();
            // 元认知是单 Run 内存状态，结束即回收并回写总结
            meta.forget(request.context().runId());
        }
        return result;
    }

    /** 主循环：每处终止都只产出一个 {@link Termination}，不再各自记账。 */
    private Termination iterate(AgentRunRequest request, AgentScenarioProfile profile,
                                DecisionEngine decisionEngine, RunState state, long startedAt,
                                BudgetEnvelope envelope) {
        while (state.nextStepIndex() <= envelope.effectiveMaxSteps()) {
            // 1. 外部信号与预算优先裁决，避免白花一次模型调用。
            Termination interrupted = terminationPolicy.check(
                    request, runControl, state.usage(), startedAt);
            if (interrupted != null) {
                return interrupted;
            }

            // 2. 本步的模型思考归属到这一步：先钉步号，再取决策。
            TurnStreamContext.setStep(
                    AgentRunRepository.stepId(request.context().runId(), state.nextStepIndex()));

            // 2.0 元认知决策前：可生成账本、刷新评分、申请预算伸缩
            MetaContext metaContext = metaContext(request, profile, state, startedAt);
            meta.beforeStep(metaContext);

            // 2.1 取一次结构化决策；本次 planner usage 在这里入账一次。
            PlannerCall call = new PlannerCall();
            Termination decisionFailure = decide(
                    request, profile, decisionEngine, state, call, startedAt);
            if (decisionFailure != null) {
                return decisionFailure;
            }
                AgentDecision decision = call.decision();
            if (decision.finish()) {
                // 2.1 策略前置：要求先有成功动作观察的场景（角色扮演）拒绝空 finish，重试 Planner
                AnswerPolicy finishPolicy = answerPolicies.require(profile.answerPolicy());
                if (!finishPolicy.allowsFinish(decision, state.steps())) {
                    state.incrementFinishRejections();
                    publishFinishRejected(request, decision, state);
                    if (state.finishRejections() > MAX_FINISH_REJECTIONS) {
                        return Termination.of(AgentFailureCode.DECISION_ERROR, "",
                                "角色扮演回合未调用 roleplay 动作，无法生成回复",
                                "ROLEPLAY_FINISH_REJECTED", state.nextStepIndex(),
                                state.finishRejections());
                    }
                    continue;
                }
                // 2.2 模型只是"申请交付"：交付判决与证据契约在这里裁决
                StopGate.Decision stop = meta.adjudicate(metaContext, decision);
                if (stop.stop()) {
                    return Termination.finished(answerPolicies.require(profile.answerPolicy())
                            .answer(request, decision, state.steps()));
                }
                // 2.3 驳回必须有限次：否则"驳回→再交付"会原地空转烧预算
                state.incrementFinishRejections();
                if (state.finishRejections() > MAX_FINISH_REJECTIONS) {
                    return Termination.finished(answerPolicies.require(profile.answerPolicy())
                            .answer(request, decision, state.steps()));
                }
                continue;
            }

            // 3. 守卫拦重复动作；命中即暂停，不进入动作解析。
            LoopGuard.Detection detection = loopGuard.detect(
                    decision, state.decisions(), state.steps());
            if (detection.hit()) {
                publishGuardrail(request, detection, decision, state.nextStepIndex());
                return Termination.of(AgentFailureCode.GUARD_PAUSED, "", detection.message(),
                        detection.rule().name(), state.nextStepIndex(), null);
            }
            state.addDecision(decision);

            AgentActionHandler handler;
            try {
                handler = requireAllowedAction(profile, decision.actionId());
            } catch (IllegalArgumentException exception) {
                return Termination.of(AgentFailureCode.ACTION_NOT_ALLOWED, "",
                        exception.getMessage(), "ACTION_NOT_ALLOWED", state.nextStepIndex(), null);
            }

            // 4. 幂等 journal：已完成的写动作直接回放，被拒则暂停。
            ActionExecutionJournal.Preparation preparation = executionJournal.prepare(
                    request, decision, handler.action(), state.nextStepIndex());
            if (preparation.replayResult() != null) {
                AgentStepResult replay = preparation.replayResult();
                state.addReplayStep(replay);
                notifyStepCompleted(request, replay);
                continue;
            }
            if (!preparation.proceed()) {
                return Termination.of(AgentFailureCode.PREPARE_BLOCKED, "",
                        preparation.blockedReason(), "PREPARE_BLOCKED",
                        state.nextStepIndex(), null);
            }

            // 5. 高危动作先落审批再暂停；恢复时从同一步继续，不重放已完成动作。
            if (requiresApproval(handler, request, decision, state.nextStepIndex())) {
                executionJournal.requestApproval(request, decision, handler.action(),
                        state.nextStepIndex(), preparation.idempotencyKey());
                return Termination.of(AgentFailureCode.APPROVAL_WAIT, "",
                        "动作等待批准: " + decision.actionId(), "APPROVAL_WAIT",
                        state.nextStepIndex(), null);
            }

            // 6. 执行动作；失败作为结构化观察回灌，允许 Planner 改选动作。
            int stepIndex = state.nextStepIndex();
            notifyStepStarted(request, decision, stepIndex);
            AgentStepResult step = outputContracts.apply(
                    withPlannerUsage(execute(handler, request, decision, stepIndex), call));
            state.addStep(step, call.promptTokens(), call.completionTokens());
            notifyStepCompleted(request, step);
            // 6.1 元认知动作后：更新计划项判定与评分
            meta.afterStep(metaContext(request, profile, state, startedAt), step);
            // 6.2 终止动作：成功后直接收尾，避免 Planner 再次调用同一动作触发工具预算降级
            AnswerPolicy answerPolicy = answerPolicies.require(profile.answerPolicy());
            if (step.status() == AgentStepResult.Status.SUCCEEDED
                    && answerPolicy.terminatesAfterAction(decision.actionId())) {
                return Termination.finished(answerPolicy.answer(request, decision, state.steps()));
            }
            // 预算仍按「动作步数」计数，避免真实工具次数改变五条 paper 链路的默认预算语义。
            if (state.stepCount() > profile.maxToolCalls()) {
                return Termination.of(AgentFailureCode.TOOL_BUDGET, "",
                        "超过最大工具调用预算", "BUDGET_TOOL", state.nextStepIndex(), null);
            }
        }
        // 7. 步预算耗尽：用已收集到的最实质观察做一次「强制收尾」，避免只回[未完成]。
        return Termination.of(AgentFailureCode.STEP_BUDGET, bestObservation(state.steps()),
                "超过最大步骤预算", "BUDGET_STEP", state.nextStepIndex(), null);
    }

    /** 组装元认知可见的只读快照；不暴露 RunState 本身。 */
    private MetaContext metaContext(AgentRunRequest request, AgentScenarioProfile profile,
                                    RunState state, long startedAt) {
        return new MetaContext(
                request.context().runId(),
                request,
                profile,
                state.steps(),
                state.nextStepIndex(),
                System.currentTimeMillis() - startedAt,
                state.toolCalls(),
                state.usage().tokens());
    }

    /** 调一次决策器；本次 Planner usage 无论成败都入账，失败时返回终止结论。 */
    private Termination decide(AgentRunRequest request, AgentScenarioProfile profile,
                               DecisionEngine decisionEngine, RunState state, PlannerCall call,
                               long startedAt) {
        AgentUsageSink sink = (promptTokens, completionTokens, modelName) -> {
            call.promptTokens += Math.max(0, promptTokens);
            call.completionTokens += Math.max(0, completionTokens);
            if (modelName != null && !modelName.isBlank()) {
                call.modelName = modelName;
            }
        };
        try {
            call.decision = decisionEngine.decide(new AgentDecisionContext(
                    request, profile, state.steps(), state.nextStepIndex(),
                    System.currentTimeMillis() - startedAt, sink,
                    meta.plannerHint(request.context().runId()),
                    meta.reflectionFeedback(request.context().runId()),
                    meta.planRender(request.context().runId())));
        } catch (Exception exception) {
            log.warn("决策失败 runId={}: {}", request.context().runId(), exception.getMessage());
            String detail = isTransportMessage(exception.getMessage())
                    ? "MODEL_TRANSPORT" : "DECISION_PARSE";
            return Termination.of(AgentFailureCode.DECISION_ERROR, "",
                    "决策失败: " + exception.getMessage(), detail,
                    state.nextStepIndex(), null);
        } finally {
            state.usage().add(call.promptTokens, call.completionTokens, call.modelName);
        }
        if (call.decision == null) {
            return Termination.of(AgentFailureCode.DECISION_ERROR, "", "决策器返回空结果",
                    "DECISION_EMPTY", state.nextStepIndex(), null);
        }
        return null;
    }

    /** 异常文本是否更像模型传输/限流问题；仅用于失败细分展示。 */
    private static boolean isTransportMessage(String message) {
        String lower = message == null ? "" : message.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("超时") || lower.contains("连接")
                || lower.contains("connection") || lower.contains("rate limit")
                || lower.contains("限流") || lower.contains("429")
                || lower.contains("500") || lower.contains("502")
                || lower.contains("503") || lower.contains("504");
    }

    /** 取已成功步骤里最实质的观察（跳过回读类动作），作为预算耗尽时的兜底答复。 */
    static String bestObservation(List<AgentStepResult> steps) {
        String best = "";
        for (AgentStepResult step : steps) {
            if (step == null || step.status() != AgentStepResult.Status.SUCCEEDED) {
                continue;
            }
            String action = step.actionId() == null ? "" : step.actionId();
            if (REPLAY_ACTIONS.contains(action)) {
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

    /** 把本轮 Planner usage 合并进动作步骤的元数据，供按步排查。 */
    private AgentStepResult withPlannerUsage(AgentStepResult step, PlannerCall call) {
        if (call.promptTokens == 0 && call.completionTokens == 0
                && (call.modelName == null || call.modelName.isBlank())) {
            return step;
        }
        Map<String, Object> metadata = new LinkedHashMap<>(step.metadata());
        int promptTokens = UsageLedger.number(metadata.get("promptTokens")) + call.promptTokens;
        int completionTokens = UsageLedger.number(metadata.get("completionTokens"))
                + call.completionTokens;
        metadata.put("promptTokens", promptTokens);
        metadata.put("completionTokens", completionTokens);
        metadata.put("tokenUsage", promptTokens + completionTokens);
        String modelName = UsageLedger.text(metadata.get("modelName"));
        if (modelName.isBlank() && call.modelName != null && !call.modelName.isBlank()) {
            modelName = call.modelName;
        }
        metadata.put("modelName", modelName);
        return new AgentStepResult(step.index(), step.actionId(), step.status(),
                step.observation(), step.errorMessage(), metadata);
    }

    /** 统一收口：按终止结论生成指标，补齐 runId / scenario 后通知监听器。 */
    private AgentRunResult finish(AgentRunRequest request, AgentScenarioProfile profile,
                                  Termination termination, RunState state, long startedAt) {
        // 元认知自评的 token 也要并入 Run 账本，避免总账漏计
        MetaUsage metaUsage = meta.drainUsage(request.context().runId());
        if (metaUsage.promptTokens() > 0 || metaUsage.completionTokens() > 0) {
            state.usage().add(metaUsage.promptTokens(), metaUsage.completionTokens(),
                    metaUsage.modelName());
        }
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("elapsedMs", System.currentTimeMillis() - startedAt);
        metrics.put("stepCount", state.stepCount());
        metrics.put("toolCalls", state.toolCalls());
        metrics.put("tokenUsage", state.usage().tokens());
        metrics.put("promptTokens", state.usage().promptTokens());
        metrics.put("completionTokens", state.usage().completionTokens());
        metrics.put("modelName", state.usage().modelName());
        metrics.put("actionCount", state.stepCount());
        metrics.put("terminationReason", termination.code().name());
        metrics.put("failureCode", termination.code().name());
        // 失败细分与出错位置：供看板根因归类与诊断（不替代 failureCode 契约）
        if (termination.detailCode() != null) {
            metrics.put("failureDetailCode", termination.detailCode());
        }
        if (termination.originStepIndex() != null) {
            metrics.put("originStepIndex", termination.originStepIndex());
        }
        if (termination.originAttempt() != null) {
            metrics.put("originAttempt", termination.originAttempt());
        }
        if (state.finishRejections() > 0) {
            metrics.put("finishRejections", state.finishRejections());
        }
        metrics.put("maxSteps", profile == null ? 0 : profile.maxSteps());
        metrics.put("maxToolCalls", profile == null ? 0 : profile.maxToolCalls());
        if (request.parameters().get("maxTokens") != null) {
            metrics.put("maxTokens", request.parameters().get("maxTokens"));
        }
        if (request.parameters().get("maxDurationMs") != null) {
            metrics.put("maxDurationMs", request.parameters().get("maxDurationMs"));
        }
        // 元认知裁决过的 Run 会让 pipeline 质量环跳过，避免重复付费
        String metaStopReason = meta.stopReason(request.context().runId());
        if (!metaStopReason.isBlank()) {
            metrics.put("metaStopReason", metaStopReason);
        }
        metrics.put("runId", request.context().runId());
        metrics.put("scenario", request.context().scenarioId().name());
        AgentRunResult result = new AgentRunResult(termination.status(),
                termination.output(), state.steps(), termination.error(), metrics);
        notifyRunCompleted(request, result);
        return result;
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

    /** 通知运行结束。 */
    private void notifyRunCompleted(AgentRunRequest request, AgentRunResult result) {
        listeners.forEach(listener -> listener.onRunCompleted(request, result));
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

    /** finish 被拒时发布 GUARDRAIL Span（唯一 stepId），保留拒绝次数与位置，不覆盖历史。 */
    private void publishFinishRejected(AgentRunRequest request, AgentDecision decision,
                                       RunState state) {
        String runId = request.context().runId();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("scenario", request.context().scenarioId().name());
        metadata.put("rule", "FINISH_REJECTED");
        metadata.put("actionId", decision.actionId());
        metadata.put("attemptStep", state.nextStepIndex());
        metadata.put("rejections", state.finishRejections());
        metadata.put("reason", "未调用终止动作就 finish");
        metadata.put("failureCode", state.finishRejections() > MAX_FINISH_REJECTIONS
                ? AgentFailureCode.DECISION_ERROR.name() : "");
        tracePublisher.publish(new AgentTraceEvent(
                runId,
                runId + "-finish-reject-" + state.finishRejections(),
                null,
                AgentTraceEvent.Type.GUARDRAIL,
                AgentStepResult.Status.SUCCEEDED,
                "FINISH_REJECTED",
                "",
                "未调用终止动作就 finish，被 AnswerPolicy 拒绝",
                List.of(),
                0,
                null,
                metadata));
    }

    /** 一次 Planner 调用的结果：决策、usage 与模型名，由决策时填充。 */
    private static final class PlannerCall {

        private AgentDecision decision;
        private int promptTokens;
        private int completionTokens;
        private String modelName = "";

        /** 决策结果。 */
        private AgentDecision decision() {
            return decision;
        }

        /** 本次 Planner 输入 token。 */
        private int promptTokens() {
            return promptTokens;
        }

        /** 本次 Planner 输出 token。 */
        private int completionTokens() {
            return completionTokens;
        }
    }
}
