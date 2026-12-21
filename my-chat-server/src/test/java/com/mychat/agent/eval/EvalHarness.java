package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.ActionExecutionJournal;
import com.mychat.agent.runtime.ActionRegistry;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.AgentLoop;
import com.mychat.agent.runtime.AgentRunControl;
import com.mychat.agent.runtime.AnswerPolicyRegistry;
import com.mychat.agent.runtime.DirectAnswerPolicy;
import com.mychat.agent.runtime.RoleplayAnswerPolicy;
import com.mychat.agent.runtime.LoopGuard;
import com.mychat.agent.runtime.ActionOutputContractRegistry;
import com.mychat.agent.runtime.ScenarioCompletionPolicyRegistry;
import com.mychat.agent.runtime.StructuredDecisionEngine;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTraceListener;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.apps.papertrade.agent.PaperTradeCompletionPolicy;
import com.mychat.apps.papertrade.agent.PaperTradeDecisionCodec;
import com.mychat.apps.papertrade.agent.PaperTradeDecisionOutputContract;
import com.mychat.config.AgentApprovalProperties;
import org.springframework.ai.chat.client.ChatClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 离线评测装配：真实 AgentLoop + 真实决策器 + 桩模型与桩动作。 */
public final class EvalHarness {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 执行一条用例。 */
    public EvalResult run(EvalCase evalCase) throws Exception {
        long startedAt = System.currentTimeMillis();
        // 1. 装配桩模型、真实决策器与真实循环。
        StubChatModel model = new StubChatModel(scriptedTurns(evalCase));
        ChatClient chatClient = ChatClient.builder(model).build();
        PaperTradeDecisionCodec codec = new PaperTradeDecisionCodec(objectMapper);
        ScenarioCompletionPolicyRegistry completionPolicies =
                new ScenarioCompletionPolicyRegistry(List.of(new PaperTradeCompletionPolicy()));
        ActionOutputContractRegistry outputContracts = new ActionOutputContractRegistry(
                List.of(new PaperTradeDecisionOutputContract(codec)));
        RecordingTraceListener trace = new RecordingTraceListener();
        AgentTracePublisher tracePublisher = new AgentTracePublisher(List.of(trace));
        StructuredDecisionEngine decisionEngine = new StructuredDecisionEngine(
                chatClient, tracePublisher, objectMapper, completionPolicies);
        AgentApprovalProperties approvalProperties = new AgentApprovalProperties();
        approvalProperties.setAskTools(evalCase.askTools());
        AgentLoop loop = new AgentLoop(
                new ActionRegistry(handlers(evalCase)),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy(),
                        new RoleplayAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                new BlockableJournal(Set.copyOf(evalCase.blockedActions())),
                new NoopRunControl(),
                approvalProperties,
                outputContracts,
                tracePublisher);
        // 2. 按用例构造场景 Profile、上下文与请求。
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.valueOf(evalCase.scenario()),
                "eval",
                Set.copyOf(evalCase.actions()),
                Set.copyOf(evalCase.tools()),
                evalCase.maxSteps(),
                evalCase.maxToolCalls(),
                "text",
                evalCase.answerPolicy());
        AgentRunContext context = new AgentRunContext(
                "eval-" + evalCase.id(),
                AgentScenarioId.valueOf(evalCase.scenario()),
                "eval",
                null,
                null,
                null,
                null,
                Map.of());
        AgentRunRequest request = new AgentRunRequest(
                evalCase.goal(), context, new LinkedHashMap<>(evalCase.parameters()));
        // 3. 执行并打包结果与耗时（恢复用例带入已完成步骤）。
        List<AgentStepResult> completedSteps = evalCase.completedSteps().stream()
                .map(this::completedStep)
                .toList();
        AgentRunResult result = loop.run(request, profile, decisionEngine, completedSteps);
        List<String> guardRules = trace.events.stream()
                .filter(event -> event.type() == AgentTraceEvent.Type.GUARDRAIL)
                .map(event -> String.valueOf(event.metadata().getOrDefault("rule", "")))
                .filter(rule -> !rule.isBlank())
                .toList();
        return new EvalResult(evalCase, result, System.currentTimeMillis() - startedAt, guardRules);
    }

    /** 把用例里的已完成步骤转换为运行时步骤。 */
    private AgentStepResult completedStep(EvalCase.CompletedStep step) {
        return new AgentStepResult(
                step.index(),
                step.actionId(),
                AgentStepResult.Status.valueOf(step.status()),
                step.observation(),
                step.errorMessage(),
                step.metadata());
    }

    /** 把用例的脚本轮次序列化为桩模型响应。 */
    private List<StubChatModel.ScriptedTurn> scriptedTurns(EvalCase evalCase) throws Exception {
        List<StubChatModel.ScriptedTurn> turns = new ArrayList<>();
        for (EvalCase.StubTurn turn : evalCase.stubTurns()) {
            String raw = turn.raw() != null && !turn.raw().isBlank()
                    ? turn.raw() : objectMapper.writeValueAsString(turn.response());
            turns.add(new StubChatModel.ScriptedTurn(
                    raw,
                    turn.promptTokens(),
                    turn.completionTokens(),
                    turn.model()));
        }
        return turns;
    }

    /** 为用例声明的动作创建桩 handler。 */
    private List<AgentActionHandler> handlers(EvalCase evalCase) {
        List<AgentActionHandler> handlers = new ArrayList<>();
        for (String actionId : evalCase.actions()) {
            if (evalCase.missingActions().contains(actionId)) {
                continue;
            }
            handlers.add(new StubActionHandler(
                    actionId,
                    evalCase.failingActions().contains(actionId),
                    evalCase.actionToolGroups().getOrDefault(actionId, List.of()),
                    evalCase.actionToolCalls().getOrDefault(actionId, 1),
                    evalCase.actionObservations().get(actionId),
                    evalCase.actionDelayMs()));
        }
        return handlers;
    }

    /** 按动作 id 返回固定观察、模拟失败或可控延迟。 */
    private record StubActionHandler(String id, boolean fail, List<String> groups, int toolCalls,
                                     String configuredObservation, int delayMs)
            implements AgentActionHandler {

        /** 只读动作描述。 */
        @Override
        public AgentAction action() {
            return new AgentAction(id, id, "{}", "text", AgentAction.SideEffectLevel.READ_ONLY);
        }

        /** 声明的工具组。 */
        @Override
        public Set<String> toolGroups() {
            return Set.copyOf(groups);
        }

        /** 固定观察；fail=true 时抛出，验证失败回灌。 */
        @Override
        public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("simulated action interrupted: " + id, exception);
                }
            }
            if (fail) {
                throw new IllegalStateException("simulated action failure: " + id);
            }
            String observation = configuredObservation == null
                    ? "observation-" + stepIndex : configuredObservation;
            return new AgentStepResult(stepIndex, id, AgentStepResult.Status.SUCCEEDED,
                    observation, null,
                    Map.of("toolCalls", toolCalls, "toolName", id));
        }
    }

    /** 收集 Trace 事件，供评测断言 GUARDRAIL 规则。 */
    private static final class RecordingTraceListener implements AgentTraceListener {

        private final List<AgentTraceEvent> events = new ArrayList<>();

        /** 收集事件。 */
        @Override
        public void onTrace(AgentTraceEvent event) {
            events.add(event);
        }
    }

    /** 可配置阻断动作的执行日志；未列出的动作直接放行。 */
    private static final class BlockableJournal implements ActionExecutionJournal {

        private final Set<String> blockedActions;

        /** 注入需要阻断的动作集合。 */
        private BlockableJournal(Set<String> blockedActions) {
            this.blockedActions = blockedActions;
        }

        /** 放行或返回阻断原因。 */
        @Override
        public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                   AgentAction action, int stepIndex) {
            String blockedReason = blockedActions.contains(decision.actionId())
                    ? "blocked by eval" : null;
            return new Preparation("eval-key", null, blockedReason);
        }

        /** 评测不触发审批。 */
        @Override
        public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                    AgentAction action, int stepIndex, String idempotencyKey) {
        }

        /** 评测不依赖审批。 */
        @Override
        public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
            return false;
        }
    }

    /** 不提供外部取消的控制器。 */
    private static final class NoopRunControl implements AgentRunControl {

        /** 永不取消。 */
        @Override
        public boolean isCancelled(String runId) {
            return false;
        }

        /** 无需实现。 */
        @Override
        public void cancel(String runId) {
        }
    }
}
