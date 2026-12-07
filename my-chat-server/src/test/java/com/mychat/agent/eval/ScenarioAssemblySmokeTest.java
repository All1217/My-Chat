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
import com.mychat.agent.runtime.ActionOutputContractRegistry;
import com.mychat.agent.runtime.ActionRegistry;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.AgentLoop;
import com.mychat.agent.runtime.AgentRunControl;
import com.mychat.agent.runtime.AnswerPolicyRegistry;
import com.mychat.agent.runtime.DirectAnswerPolicy;
import com.mychat.agent.runtime.LoopGuard;
import com.mychat.agent.runtime.MainChatAnswerPolicy;
import com.mychat.agent.runtime.ObservationAnswerPolicy;
import com.mychat.agent.runtime.PaperBatchAnswerPolicy;
import com.mychat.agent.runtime.ScenarioCompletionPolicyRegistry;
import com.mychat.agent.runtime.StructuredDecisionEngine;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentApprovalProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 装配冒烟：用生产 Profile 跑真实 AgentLoop，验证预算与白名单能走通。
 *
 * <p>ROLEPLAY / INTERVIEWER 的 maxToolCalls=0 会让动作后必然超预算，plan2 修复后清空 KNOWN_GAPS。
 */
class ScenarioAssemblySmokeTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** plan1 已知缺口：动作预算为 0，动作路径到不了 finish。 */
    private static final Set<AgentScenarioId> KNOWN_GAPS = Set.of(
            AgentScenarioId.ROLEPLAY, AgentScenarioId.INTERVIEWER);

    /** 8 个生产 Profile 都必须能装配并跑完一轮。 */
    @Test
    void shouldRunEveryRealProfileThroughTheLoop() {
        for (AgentScenarioProfile profile : RealScenarioProfiles.all()) {
            AgentRunResult result = run(profile);
            String scenario = profile.scenarioId().name();

            assertThat(result.metrics().get("scenario")).as(scenario).isEqualTo(scenario);
            if (KNOWN_GAPS.contains(profile.scenarioId())) {
                assertThat(result.status()).as(scenario + " 是已知缺口").isEqualTo(
                        AgentRunResult.Status.BUDGET_EXHAUSTED);
                assertThat(result.metrics().get("failureCode")).as(scenario).isEqualTo("TOOL_BUDGET");
                assertThat(result.steps()).as(scenario).hasSize(1);
            } else {
                assertThat(result.status()).as(scenario).isEqualTo(AgentRunResult.Status.SUCCEEDED);
                assertThat(result.steps()).as(scenario).hasSize(1);
                assertThat(result.output()).as(scenario).isNotBlank();
            }
        }
    }

    /** 用真实 Profile 跑「一个动作 + finish」。 */
    private AgentRunResult run(AgentScenarioProfile profile) {
        String actionId = profile.allowedActions().stream().sorted().findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "场景没有允许动作: " + profile.scenarioId()));
        StubChatModel model = new StubChatModel(List.of(
                new StubChatModel.ScriptedTurn(turn(actionId, false, ""), 40, 10, "stub"),
                new StubChatModel.ScriptedTurn(turn("", true, "ok"), 40, 10, "stub")));
        ChatClient chatClient = ChatClient.builder(model).build();
        AgentTracePublisher trace = new AgentTracePublisher(List.of());
        StructuredDecisionEngine decisionEngine = new StructuredDecisionEngine(
                chatClient, trace, MAPPER, new ScenarioCompletionPolicyRegistry(List.of()));
        AgentLoop loop = new AgentLoop(
                new ActionRegistry(stubs(profile)),
                new AnswerPolicyRegistry(answerPolicies(profile)),
                new LoopGuard(),
                List.of(),
                new NoopJournal(),
                new NoopControl(),
                new AgentApprovalProperties(),
                new ActionOutputContractRegistry(List.of()),
                trace);

        AgentRunContext context = new AgentRunContext(
                "smoke-" + profile.scenarioId().name(), profile.scenarioId(),
                "smoke", null, null, null, null, Map.of());
        return loop.run(new AgentRunRequest("goal", context, new LinkedHashMap<>()),
                profile, decisionEngine, List.of());
    }

    /** 为 Profile 的每个 allowedAction 创建固定成功观察的桩动作。 */
    private static List<AgentActionHandler> stubs(AgentScenarioProfile profile) {
        List<AgentActionHandler> handlers = new ArrayList<>();
        for (String actionId : profile.allowedActions()) {
            handlers.add(new StubAction(actionId));
        }
        return handlers;
    }

    /** 按 Profile 的 answerPolicy 装配最小策略集；PAPER 场景用生产批量策略。 */
    private static List<com.mychat.agent.runtime.AnswerPolicy> answerPolicies(
            AgentScenarioProfile profile) {
        List<com.mychat.agent.runtime.AnswerPolicy> policies = new ArrayList<>();
        policies.add(new MainChatAnswerPolicy());
        policies.add(new DirectAnswerPolicy());
        String id = profile.answerPolicy();
        switch (profile.scenarioId()) {
            case PAPER_RESEARCH -> policies.add(
                    new PaperBatchAnswerPolicy(id, Set.of("paper_research")));
            case PAPER_TRADER -> policies.add(
                    new PaperBatchAnswerPolicy(id, Set.of("paper_trade_review")));
            default -> {
                if (!"main-chat".equals(id) && !"direct".equals(id)) {
                    policies.add(new ObservationAnswerPolicy(id));
                }
            }
        }
        return policies;
    }

    /** 构造一轮结构化决策 JSON。 */
    private static String turn(String actionId, boolean finish, String finalOutput) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actionId", actionId);
        payload.put("instruction", "go");
        payload.put("parameters", Map.of());
        payload.put("finish", finish);
        payload.put("finalOutput", finalOutput);
        payload.put("reason", "smoke");
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 固定成功的桩动作。 */
    private record StubAction(String actionId) implements AgentActionHandler {

        /** 动作描述。 */
        @Override
        public AgentAction action() {
            return new AgentAction(actionId, actionId, "{}", "text",
                    AgentAction.SideEffectLevel.READ_ONLY);
        }

        /** 固定观察。 */
        @Override
        public AgentStepResult handle(
                AgentRunRequest request, AgentDecision decision, int stepIndex) {
            return new AgentStepResult(stepIndex, actionId, AgentStepResult.Status.SUCCEEDED,
                    "action-ok", null, Map.of("toolCalls", 0));
        }
    }

    /** 冒烟不阻断动作。 */
    private static final class NoopJournal implements ActionExecutionJournal {

        /** 直接放行。 */
        @Override
        public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                   AgentAction action, int stepIndex) {
            return new Preparation("smoke-key", null, null);
        }

        /** 不触发审批。 */
        @Override
        public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                    AgentAction action, int stepIndex, String idempotencyKey) {
        }

        /** 冒烟不依赖审批。 */
        @Override
        public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
            return false;
        }
    }

    /** 冒烟不响应外部取消。 */
    private static final class NoopControl implements AgentRunControl {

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
