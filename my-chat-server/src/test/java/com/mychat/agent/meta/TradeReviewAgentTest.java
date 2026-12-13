package com.mychat.agent.meta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.ScenarioAgentService;
import com.mychat.config.AgentMetaProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 审单 Agent：结论解析、失败回落、门禁分流。 */
class TradeReviewAgentTest {

    private ScenarioAgentService scenarioService;
    private ReviewerAgentClient client;
    private MetaContext ctx;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        scenarioService = mock(ScenarioAgentService.class);
        ObjectProvider<ScenarioAgentService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(scenarioService);
        AgentMetaProperties properties = new AgentMetaProperties();
        client = new ReviewerAgentClient(provider, properties, new ObjectMapper());
        ctx = new MetaContext("run-trader", request(), profile(), List.of(), 2, 1_000, 1, 100);
    }

    /** 动作观察里的 verdict JSON 被正确解析成否决。 */
    @Test
    void parsesVerdictFromGateObservation() {
        String verdict = """
                {"verdict":"REVISE","severity":"HIGH",
                 "decisions":[{"symbol":"600519","verdict":"REVISE","reason":"缺证据"}],
                 "findings":["买入理由未引用研究卡"],"requiredFixes":["补充证据"]}
                """;
        when(scenarioService.run(any())).thenReturn(result(verdict));

        ReflectionOrchestrator.Outcome outcome = client.review(
                "PAPER_TRADE_REVIEW", "{\"decisions\":[]}", "rubric", ctx);

        assertThat(outcome).isNotNull();
        assertThat(outcome.pass()).isFalse();
        assertThat(outcome.verdict()).isEqualTo("REVISE");
        assertThat(outcome.hint()).contains("补充证据");
        assertThat(outcome.decidedBy()).isEqualTo("MODEL");
    }

    /** PASS 结论放行。 */
    @Test
    void passesWhenVerdictIsPass() {
        when(scenarioService.run(any())).thenReturn(result("{\"verdict\":\"PASS\"}"));

        ReflectionOrchestrator.Outcome outcome = client.review(
                "PAPER_TRADE_REVIEW", "{}", "rubric", ctx);

        assertThat(outcome).isNotNull();
        assertThat(outcome.pass()).isTrue();
    }

    /** 无法解析时返回 null，由调用方回落单次评审。 */
    @Test
    void returnsNullWhenVerdictUnparsable() {
        when(scenarioService.run(any())).thenReturn(result("没有 JSON"));

        assertThat(client.review("PAPER_TRADE_REVIEW", "{}", "rubric", ctx)).isNull();
    }

    /** 审单 Run 抛错时返回 null，不影响交易轮。 */
    @Test
    void returnsNullWhenRunFails() {
        when(scenarioService.run(any())).thenThrow(new IllegalStateException("boom"));

        assertThat(client.review("PAPER_TRADE_REVIEW", "{}", "rubric", ctx)).isNull();
    }

    /** 声明了审单场景时走审单 Agent，而不是单次评审。 */
    @Test
    void orchestratorPrefersReviewerAgent() {
        MetaAssessmentClient assessment = mock(MetaAssessmentClient.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ReviewerAgentClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(scenarioService.run(any())).thenReturn(
                result("{\"verdict\":\"BLOCK\",\"severity\":\"BLOCKER\",\"findings\":[\"编造证据\"]}"));
        ReflectionOrchestrator orchestrator = new ReflectionOrchestrator(assessment, provider);
        AgentMetaPolicy meta = AgentMetaPolicy.builder()
                .mode(AgentMetaPolicy.Mode.ACTIVE)
                .reflectionPolicy(AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY)
                .reflectionVetoLimit(1)
                .reviewerScenario("PAPER_TRADE_REVIEW")
                .build();

        ReflectionOrchestrator.Outcome outcome = orchestrator.reflect(ctx, "买入 600519",
                new DeliverySubjectResolver.Subject(
                        DeliverySubjectResolver.Kind.TEXT_ANSWER, "买入 600519"),
                PlanLedger.Snapshot.empty(), List.of(), meta);

        assertThat(outcome.verdict()).isEqualTo("BLOCK");
        verify(assessment, never()).evaluate(any(), any(), any(), any());
    }

    /** 审单不可用时回落单次评审。 */
    @Test
    void orchestratorFallsBackToSingleReview() {
        MetaAssessmentClient assessment = mock(MetaAssessmentClient.class);
        when(assessment.evaluate(any(), any(), any(), any())).thenReturn(
                new MetaAssessmentClient.ReviewResult(
                        new MetaAssessmentClient.Review("PASS", "LOW", List.of(), "", List.of()),
                        MetaUsage.ZERO));
        @SuppressWarnings("unchecked")
        ObjectProvider<ReviewerAgentClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        ReflectionOrchestrator orchestrator = new ReflectionOrchestrator(assessment, provider);
        AgentMetaPolicy meta = AgentMetaPolicy.builder()
                .mode(AgentMetaPolicy.Mode.ACTIVE)
                .reflectionPolicy(AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY)
                .reflectionVetoLimit(1)
                .reviewerScenario("PAPER_TRADE_REVIEW")
                .build();

        ReflectionOrchestrator.Outcome outcome = orchestrator.reflect(ctx, "答复",
                new DeliverySubjectResolver.Subject(
                        DeliverySubjectResolver.Kind.TEXT_ANSWER, "答复"),
                PlanLedger.Snapshot.empty(), List.of(), meta);

        assertThat(outcome.pass()).isTrue();
        verify(assessment).evaluate(any(), any(), any(), any());
    }

    /** 未启用的场景（如审单员自身）不登记状态，所有接缝短路。 */
    @Test
    void inactiveScenarioKeepsSeamsShortCircuited() {
        MetaPolicyResolver resolver = new MetaPolicyResolver(new AgentMetaProperties());
        MetaAssessmentClient assessment = mock(MetaAssessmentClient.class);
        DefaultMetaCognition cognition = new DefaultMetaCognition(
                resolver, mock(MetaPolicyRepository.class), assessment,
                mock(ReflectionOrchestrator.class), mock(PlanLedger.class),
                mock(MetaTraceWriter.class), new AgentMetaProperties());

        cognition.envelope(request(), profile());

        assertThat(cognition.plannerHint("run-trader")).isEmpty();
        assertThat(cognition.planRender("run-trader")).isEmpty();
        assertThat(cognition.adjudicate(ctx,
                com.mychat.agent.runtime.AgentDecision.finish("x")).stop()).isTrue();
        verify(assessment, never()).assess(any(), any());
    }

    /** 构造交易员请求上下文。 */
    private static AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext("run-trader",
                AgentScenarioId.PAPER_TRADER, "chat-1", "user-1", null, null,
                "run-trader", Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }

    /** 交易员场景声明。 */
    private static AgentScenarioProfile profile() {
        return AgentScenarioProfile.builder(AgentScenarioId.PAPER_TRADER)
                .allowedActions(Set.of("paper_trade_review"))
                .allowedTools(Set.of("paper-market"))
                .maxSteps(5)
                .maxToolCalls(8)
                .build();
    }

    /** 带审单观察的 Run 结果。 */
    private static AgentRunResult result(String observation) {
        AgentStepResult step = new AgentStepResult(1, "paper_trade_gate",
                AgentStepResult.Status.SUCCEEDED, observation, "", Map.of());
        return new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "ok", List.of(step), null,
                Map.of("tokenUsage", 120, "runId", "run-review"));
    }
}
