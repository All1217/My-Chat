package com.mychat.agent.eval;

import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 评估概览聚合：质量覆盖（场景/定义）、事故、复核、成本、告警与待办。 */
class AgentEvalOverviewServiceTest {

    private AgentEvalAssessmentService assessments;
    private AgentEvalIncidentService incidents;
    private AgentEvalProperties properties;
    private AgentEvalOverviewService service;

    @BeforeEach
    void setUp() {
        assessments = mock(AgentEvalAssessmentService.class);
        incidents = mock(AgentEvalIncidentService.class);
        properties = new AgentEvalProperties();
        properties.setMinSampleForRate(2);
        service = new AgentEvalOverviewService(assessments, incidents,
                new ScenarioEvaluationContractRegistry(), properties);
    }

    /** 质量覆盖按契约聚合；会话级角色扮演以会话为分母；告警/待办/成本正确。 */
    @Test
    void shouldAggregateQualityCoverageIncidentsCostAndAlerts() {
        LocalDateTime now = LocalDateTime.now();
        List<AgentRun> runs = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            runs.add(run("w" + i, "PAPER_WAREHOUSE_ANALYST", true, 100,
                    null, "conv-w" + i, now.minusHours(i)));
        }
        runs.add(run("m1", "MAIN_CHAT", true, 50, null, "conv-m1", now.minusHours(1)));
        runs.add(run("m2", "MAIN_CHAT", true, 50, null, "conv-m2", now.minusHours(2)));
        runs.add(run("rp1", "ROLEPLAY", true, 30, "sess-1", null, now.minusHours(1)));
        runs.add(run("rp2", "ROLEPLAY", true, 30, "sess-1", null, now.minusHours(2)));
        runs.add(run("rp3", "ROLEPLAY", true, 30, "sess-2", null, now.minusHours(3)));
        runs.add(run("f1", "MAIN_CHAT", false, 10, null, "conv-f1", now.minusHours(1)));

        List<AgentEvalAssessment> rows = new ArrayList<>();
        rows.add(assessment("w1", EvalDefinitions.QUALITY_WAREHOUSE, "PAPER_WAREHOUSE_ANALYST",
                "PASS", 100, "LLM", now.minusMinutes(5)));
        rows.add(assessment("w2", EvalDefinitions.QUALITY_WAREHOUSE, "PAPER_WAREHOUSE_ANALYST",
                "PASS", 100, "LLM", now.minusMinutes(5)));
        rows.add(assessment("w3", EvalDefinitions.QUALITY_WAREHOUSE, "PAPER_WAREHOUSE_ANALYST",
                "PASS", 100, "LLM", now.minusMinutes(5)));
        rows.add(assessment("w4", EvalDefinitions.QUALITY_WAREHOUSE, "PAPER_WAREHOUSE_ANALYST",
                "FAIL", 100, "LLM", now.minusMinutes(5)));
        AgentEvalAssessment skippedWarehouse = assessment("w5",
                EvalDefinitions.QUALITY_WAREHOUSE, "PAPER_WAREHOUSE_ANALYST",
                "SKIPPED", 0, "RULE", now.minusMinutes(5));
        skippedWarehouse.setSkipReason("WEEKLY_CAP");
        rows.add(skippedWarehouse);

        AgentEvalAssessment loop = assessment("m1", EvalDefinitions.QUALITY_MAIN_LOOP,
                "MAIN_CHAT", "PASS", 0, "RULE", now.minusMinutes(5));
        rows.add(loop);
        rows.add(skipped("m1", EvalDefinitions.QUALITY_MAIN_CHAT, "MAIN_CHAT", "NOT_SAMPLED", now));
        rows.add(skipped("m2", EvalDefinitions.QUALITY_MAIN_CHAT, "MAIN_CHAT", "NOT_SAMPLED", now));

        AgentEvalAssessment recap = assessment(null, EvalDefinitions.ROLEPLAY_RECAP, "ROLEPLAY",
                "PASS", 200, "LLM", now.minusHours(1));
        recap.setSubjectType("SESSION");
        recap.setSubjectId("sess-1");
        recap.setBusinessRef("sess-1");
        recap.setFamily("BUSINESS");
        rows.add(recap);

        when(assessments.listInWindow(any(), any())).thenReturn(rows);
        when(assessments.reviewStats()).thenReturn(
                new AgentEvalAssessmentService.ReviewStats(2, 3.0, 10, 0.2));
        when(assessments.llmTokensThisWeek()).thenReturn(90000);

        AgentEvalIncident openIncident = new AgentEvalIncident();
        openIncident.setId("inc-1");
        openIncident.setScenario("MAIN_CHAT");
        openIncident.setFailureCode("DECISION_ERROR");
        openIncident.setRootCauseCode("DECISION_PARSE");
        openIncident.setStatus("OPEN");
        openIncident.setOccurrenceCount(2);
        openIncident.setFirstSeenAt(now.minusDays(10));
        openIncident.setLastSeenAt(now.minusHours(1));
        AgentEvalIncident closedIncident = new AgentEvalIncident();
        closedIncident.setId("inc-2");
        closedIncident.setScenario("MAIN_CHAT");
        closedIncident.setFailureCode("STEP_BUDGET");
        closedIncident.setRootCauseCode("BUDGET_STEP");
        closedIncident.setStatus("CLOSED");
        closedIncident.setOccurrenceCount(1);
        closedIncident.setFirstSeenAt(now.minusDays(2));
        closedIncident.setLastSeenAt(now.minusHours(1));
        closedIncident.setClosedAt(now.minusHours(1));
        when(incidents.list(any(), any(), anyInt())).thenReturn(List.of(openIncident, closedIncident));

        AgentEvalOverviewVO overview = service.overview(EvaluationWindow.of(7, now), null, runs);

        // 质量覆盖：WAREHOUSE 5 / MAIN_CHAT 2 / ROLEPLAY 2
        assertThat(overview.quality().eligible()).isEqualTo(9);
        assertThat(overview.quality().evaluated()).isEqualTo(6);
        assertThat(overview.quality().skipped()).isEqualTo(2);
        assertThat(overview.quality().missing()).isEqualTo(1);
        assertThat(overview.quality().evalFailed()).isZero();
        assertThat(overview.quality().pass()).isEqualTo(5);
        assertThat(overview.quality().warn()).isZero();
        assertThat(overview.quality().fail()).isEqualTo(1);
        assertThat(overview.quality().passRateN()).isEqualTo(6);
        assertThat(overview.quality().passRate()).isEqualTo(0.833);

        AgentEvalOverviewVO.QualityByScenario warehouse = scenario(overview,
                "PAPER_WAREHOUSE_ANALYST");
        assertThat(warehouse.unit()).isEqualTo("RUN");
        assertThat(warehouse.eligible()).isEqualTo(5);
        assertThat(warehouse.evaluated()).isEqualTo(4);
        assertThat(warehouse.skipped()).isEqualTo(1);
        assertThat(warehouse.pass()).isEqualTo(3);
        assertThat(warehouse.fail()).isEqualTo(1);
        assertThat(warehouse.passRate()).isEqualTo(0.75);
        assertThat(warehouse.skipReasons()).contains("WEEKLY_CAP");

        AgentEvalOverviewVO.QualityByScenario main = scenario(overview, "MAIN_CHAT");
        assertThat(main.eligible()).isEqualTo(2);
        assertThat(main.evaluated()).isEqualTo(1);
        assertThat(main.skipped()).isEqualTo(1);
        assertThat(main.pass()).isEqualTo(1);
        assertThat(main.passRate()).isNull();
        assertThat(main.skipReasons()).contains("NOT_SAMPLED");

        AgentEvalOverviewVO.QualityByScenario roleplay = scenario(overview, "ROLEPLAY");
        assertThat(roleplay.unit()).isEqualTo("SESSION");
        assertThat(roleplay.eligible()).isEqualTo(2);
        assertThat(roleplay.evaluated()).isEqualTo(1);
        assertThat(roleplay.missing()).isEqualTo(1);
        assertThat(roleplay.pass()).isEqualTo(1);
        assertThat(roleplay.skipReasons()).contains("会话未结束或未提交复盘");

        AgentEvalOverviewVO.DefinitionQuality recapDef = overview.quality().byDefinition().stream()
                .filter(def -> EvalDefinitions.ROLEPLAY_RECAP.equals(def.definitionId()))
                .findFirst().orElseThrow();
        assertThat(recapDef.unit()).isEqualTo("SESSION");
        assertThat(recapDef.eligible()).isEqualTo(2);
        assertThat(recapDef.evaluated()).isEqualTo(1);
        assertThat(recapDef.missing()).isEqualTo(1);
        AgentEvalOverviewVO.DefinitionQuality deterministic = overview.quality().byDefinition()
                .stream().filter(def -> EvalDefinitions.QUALITY_DETERMINISTIC.equals(def.definitionId()))
                .findFirst().orElseThrow();
        assertThat(deterministic.eligible()).isEqualTo(10);
        assertThat(deterministic.missing()).isEqualTo(10);

        // 事故
        assertThat(overview.incidents().open()).isEqualTo(1);
        assertThat(overview.incidents().closedInWindow()).isEqualTo(1);
        assertThat(overview.incidents().topRootCauses()).extracting(
                AgentEvalOverviewVO.RootCauseCount::rootCauseCode)
                .contains("DECISION_PARSE", "BUDGET_STEP");
        assertThat(overview.incidents().topRootCauses()).extracting(
                AgentEvalOverviewVO.RootCauseCount::label)
                .contains(FailurePlaybook.get("DECISION_PARSE").title());

        // 复核
        assertThat(overview.reviews().pending()).isEqualTo(2);
        assertThat(overview.reviews().oldestPendingHours()).isEqualTo(3.0);
        assertThat(overview.reviews().reviewed()).isEqualTo(10);
        assertThat(overview.reviews().overrideRate()).isEqualTo(0.2);

        // 成本：生成 700 / 评估 600（4×100 + 200），周预算未超
        assertThat(overview.cost().generationTokens()).isEqualTo(700);
        assertThat(overview.cost().evalTokens()).isEqualTo(600);
        assertThat(overview.cost().evalTokenRatio()).isEqualTo(0.857);
        assertThat(overview.cost().weeklyEvalTokens()).isEqualTo(90000);
        assertThat(overview.cost().weeklyBudgetExceeded()).isFalse();
        assertThat(overview.cost().topRuns().get(0).runId()).isEqualTo("w1");

        // 告警与待办
        assertThat(overview.alerts()).extracting(AgentEvalOverviewVO.AlertItem::code)
                .contains("INCIDENT_REPEAT", "INCIDENT_OPEN_OVER_7D")
                .doesNotContain("BUDGET_EXCEEDED", "EVAL_FAILED");
        assertThat(overview.todo()).extracting(AgentEvalOverviewVO.TodoItem::type)
                .contains("REVIEW_PENDING", "INCIDENT_OPEN")
                .doesNotContain("BUDGET_EXCEEDED");
        AgentEvalOverviewVO.TodoItem incidentTodo = overview.todo().stream()
                .filter(item -> "INCIDENT_OPEN".equals(item.type())).findFirst().orElseThrow();
        assertThat(incidentTodo.count()).isEqualTo(1);
        assertThat(incidentTodo.oldestHours()).isBetween(239.0, 241.0);
        assertThat(overview.window().days()).isEqualTo(7);
        assertThat(overview.window().zone()).isEqualTo("Asia/Shanghai");
    }

    /** 超周预算：告警与待办提示；评估失败计入 EVAL_FAILED。 */
    @Test
    void shouldRaiseBudgetAndEvalFailedAlerts() {
        LocalDateTime now = LocalDateTime.now();
        properties.setWeeklyTokenBudget(50000);
        when(assessments.listInWindow(any(), any())).thenReturn(List.of(
                failed("m1", EvalDefinitions.QUALITY_MAIN_CHAT, "MAIN_CHAT", now)));
        when(assessments.reviewStats()).thenReturn(
                new AgentEvalAssessmentService.ReviewStats(0, null, 0, 0.0));
        when(assessments.llmTokensThisWeek()).thenReturn(60000);
        when(incidents.list(any(), any(), anyInt())).thenReturn(List.of());

        AgentEvalOverviewVO overview = service.overview(EvaluationWindow.of(7, now), null,
                List.of(run("m1", "MAIN_CHAT", true, 100, null, "conv", now.minusMinutes(1))));

        assertThat(overview.quality().evalFailed()).isEqualTo(1);
        assertThat(overview.cost().weeklyBudgetExceeded()).isTrue();
        assertThat(overview.alerts()).extracting(AgentEvalOverviewVO.AlertItem::code)
                .contains("BUDGET_EXCEEDED", "EVAL_FAILED");
        assertThat(overview.todo()).extracting(AgentEvalOverviewVO.TodoItem::type)
                .contains("BUDGET_EXCEEDED", "EVAL_FAILED");
    }

    /** 按场景取质量卡。 */
    private static AgentEvalOverviewVO.QualityByScenario scenario(AgentEvalOverviewVO overview,
                                                                  String scenario) {
        return overview.quality().byScenario().stream()
                .filter(item -> scenario.equals(item.scenario())).findFirst().orElseThrow();
    }

    /** 构造 Run。 */
    private static AgentRun run(String id, String scenario, boolean succeeded, long tokens,
                                String businessRef, String conversationId, LocalDateTime createdAt) {
        AgentRun run = new AgentRun();
        run.setId(id);
        run.setScenario(scenario);
        run.setStatus(succeeded ? "SUCCEEDED" : "FAILED");
        run.setTotalTokens(tokens);
        run.setBusinessRef(businessRef);
        run.setConversationId(conversationId);
        run.setCreatedAt(createdAt);
        run.setStartedAt(createdAt);
        run.setCompletedAt(createdAt.plusSeconds(1));
        run.setElapsedMs(1000L);
        return run;
    }

    /** 构造 RUN 级评估行。 */
    private static AgentEvalAssessment assessment(String runId, String definitionId,
                                                  String scenario, String verdict, int tokens,
                                                  String evaluatorType, LocalDateTime at) {
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setId("as-" + (runId == null ? "recap" : runId + "-" + definitionId));
        row.setRunId(runId);
        row.setDefinitionId(definitionId);
        row.setFamily("QUALITY");
        row.setScenario(scenario);
        row.setSubjectType("RUN");
        row.setSubjectId(runId);
        row.setVerdict(verdict);
        row.setTokens(tokens);
        row.setEvaluatorType(evaluatorType);
        row.setOccurredAt(at);
        row.setCreatedAt(at);
        return row;
    }

    /** 构造 SKIPPED 评估行（RULE，0 token）。 */
    private static AgentEvalAssessment skipped(String runId, String definitionId,
                                               String scenario, String reason, LocalDateTime at) {
        AgentEvalAssessment row = assessment(runId, definitionId, scenario, "SKIPPED", 0,
                "RULE", at);
        row.setSkipReason(reason);
        return row;
    }

    /** 构造 UNKNOWN 评估行（评估失败）。 */
    private static AgentEvalAssessment failed(String runId, String definitionId,
                                              String scenario, LocalDateTime at) {
        AgentEvalAssessment row = assessment(runId, definitionId, scenario, "UNKNOWN", 0,
                "LLM", at);
        row.setErrorMessage("judge 失败");
        return row;
    }
}
