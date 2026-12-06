package com.mychat.apps.papertrade.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiRun;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import com.mychat.apps.papertrade.trader.mapper.PaperAiRunMapper;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 交易轮监测：空轮、旧数据未知、分母与决策来源。 */
@ExtendWith(MockitoExtension.class)
class PaperTradeMonitorServiceTest {

    @Mock
    private PaperAiRunMapper runMapper;
    @Mock
    private PaperAiDecisionMapper decisionMapper;
    @Mock
    private PaperOrderMapper orderMapper;
    @Mock
    private AgentRunMapper agentRunMapper;
    @Mock
    private AgentRunStepMapper agentStepMapper;

    /** 两个空轮 + 一个旧失败：旧字段不进对应分母。 */
    @Test
    void shouldReportIdleAndLegacyUnknown() {
        LocalDateTime now = LocalDateTime.now();
        PaperAiRun idle1 = run("run-1", "SUCCEEDED", now.minusMinutes(2),
                now.minusMinutes(2).plusSeconds(1),
                "{\"roundOutcome\":\"NO_CANDIDATE\",\"aiAttempts\":1}");
        PaperAiRun idle2 = run("run-2", "SUCCEEDED", now.minusMinutes(3),
                now.minusMinutes(3).plusSeconds(2),
                "{\"roundOutcome\":\"NO_CANDIDATE\",\"aiAttempts\":2}");
        PaperAiRun legacy = run("run-3", "FAILED", now.minusDays(1),
                now.minusDays(1).plusSeconds(7), "{\"domainSteps\":[]}");
        when(runMapper.selectList(any())).thenReturn(List.of(idle1, idle2, legacy));
        when(agentRunMapper.selectList(any())).thenReturn(List.of());
        PaperAiDecision d1 = decision("d1", "run-1", PaperAiDecision.SOURCE_AI);
        PaperAiDecision d2 = decision("d2", "run-3", PaperAiDecision.SOURCE_LEGACY);
        when(decisionMapper.selectList(any())).thenReturn(List.of(d1, d2));
        when(orderMapper.selectList(any())).thenReturn(List.of(order("o1", "d1")));
        PaperTradeMonitorService service = new PaperTradeMonitorService(
                runMapper, decisionMapper, orderMapper, agentRunMapper,
                agentStepMapper, new ObjectMapper());

        PaperTradeMonitorSummaryVO summary = service.summary(7);

        assertThat(summary.totals().runs()).isEqualTo(3);
        assertThat(summary.totals().succeeded()).isEqualTo(2);
        assertThat(summary.totals().failed()).isEqualTo(1);
        assertThat(summary.totals().idle()).isEqualTo(2);
        assertThat(summary.totals().retried()).isEqualTo(1);
        assertThat(summary.totals().contractUnknown()).isEqualTo(3);
        assertThat(summary.totals().decisions()).isEqualTo(2);
        assertThat(summary.totals().orders()).isEqualTo(1);
        assertThat(summary.rates().success()).isEqualTo(2.0 / 3);
        assertThat(summary.rates().idle()).isEqualTo(1.0);
        assertThat(summary.rates().retry()).isEqualTo(0.5);
        assertThat(summary.rates().contractPass()).isNull();
        assertThat(summary.failures()).singleElement()
                .satisfies(f -> {
                    assertThat(f.failureClass()).isEqualTo("未分类");
                    assertThat(f.unknown()).isTrue();
                });
        assertThat(summary.decisionSources()).extracting(PaperTradeMonitorSummaryVO.DecisionSourceStat::source)
                .containsExactlyInAnyOrder("AI", "LEGACY");
        assertThat(summary.trend()).hasSize(7);
    }

    /** 明细行带决策/订单数和旧字段 unknown。 */
    @Test
    void shouldEnrichRunRowsWithDecisionAndOrderCounts() {
        LocalDateTime now = LocalDateTime.now();
        PaperAiRun idle = run("run-1", "SUCCEEDED", now.minusMinutes(1),
                now.minusMinutes(1).plusSeconds(1),
                "{\"roundOutcome\":\"NO_CANDIDATE\",\"aiAttempts\":1}");
        PaperAiRun legacy = run("run-2", "FAILED", now.minusMinutes(2),
                now.minusMinutes(2).plusSeconds(4), "{\"domainSteps\":[]}");
        when(runMapper.selectList(any())).thenReturn(List.of(idle, legacy));
        when(agentRunMapper.selectList(any())).thenReturn(List.of());
        when(decisionMapper.selectList(any())).thenReturn(List.of(
                decision("d1", "run-1", PaperAiDecision.SOURCE_AI)));
        when(orderMapper.selectList(any())).thenReturn(List.of(order("o1", "d1")));
        PaperTradeMonitorService service = new PaperTradeMonitorService(
                runMapper, decisionMapper, orderMapper, agentRunMapper,
                agentStepMapper, new ObjectMapper());

        List<PaperTradeMonitorRunVO> rows = service.runs(7);

        assertThat(rows).hasSize(2);
        PaperTradeMonitorRunVO first = rows.stream()
                .filter(row -> row.id().equals("run-1")).findFirst().orElseThrow();
        assertThat(first.decisionCount()).isEqualTo(1);
        assertThat(first.orderCount()).isEqualTo(1);
        assertThat(first.roundOutcome()).isEqualTo("NO_CANDIDATE");
        assertThat(first.aiAttempts()).isEqualTo(1);
        PaperTradeMonitorRunVO second = rows.stream()
                .filter(row -> row.id().equals("run-2")).findFirst().orElseThrow();
        assertThat(second.aiAttempts()).isNull();
        assertThat(second.failureClass()).isNull();
        assertThat(second.contract()).isNull();
    }

    /** 从 Agent Step metadata 读取契约，并关联 Token/Agent Run。 */
    @Test
    void shouldReadContractAndTokenFromAgentStep() {
        LocalDateTime now = LocalDateTime.now();
        PaperAiRun passed = run("run-1", "SUCCEEDED", now.minusMinutes(1),
                now.minusMinutes(1).plusSeconds(2), "{\"aiAttempts\":1}");
        PaperAiRun violated = run("run-2", "FAILED", now.minusMinutes(2),
                now.minusMinutes(2).plusSeconds(2), "{\"aiAttempts\":1}");
        AgentRun agent1 = agent("agent-1", "run-1", 321L);
        AgentRun agent2 = agent("agent-2", "run-2", 100L);
        when(runMapper.selectList(any())).thenReturn(List.of(passed, violated));
        when(agentRunMapper.selectList(any())).thenReturn(List.of(agent1, agent2));
        when(agentStepMapper.selectList(any())).thenReturn(List.of(
                agentStep("agent-1", "PASSED"), agentStep("agent-2", "VIOLATED")));
        when(decisionMapper.selectList(any())).thenReturn(List.of());
        PaperTradeMonitorService service = new PaperTradeMonitorService(
                runMapper, decisionMapper, orderMapper, agentRunMapper,
                agentStepMapper, new ObjectMapper());

        PaperTradeMonitorSummaryVO summary = service.summary(7);
        List<PaperTradeMonitorRunVO> rows = service.runs(7);

        assertThat(summary.totals().contractPassed()).isEqualTo(1);
        assertThat(summary.totals().contractViolated()).isEqualTo(1);
        assertThat(summary.totals().contractUnknown()).isZero();
        assertThat(summary.rates().contractPass()).isEqualTo(0.5);
        assertThat(rows).extracting(PaperTradeMonitorRunVO::agentRunId)
                .containsExactly("agent-1", "agent-2");
        assertThat(rows.get(0).totalTokens()).isEqualTo(321L);
    }

    private static AgentRun agent(String id, String businessRef, long tokens) {
        AgentRun run = new AgentRun();
        run.setId(id);
        run.setBusinessRef(businessRef);
        run.setScenario("PAPER_TRADER");
        run.setTotalTokens(tokens);
        return run;
    }

    private static AgentRunStep agentStep(String agentId, String contract) {
        AgentRunStep step = new AgentRunStep();
        step.setRunId(agentId);
        step.setActionId("paper_trade_review");
        step.setMetadata(Map.of("outputContract", contract));
        return step;
    }

    private static PaperAiRun run(String id, String status, LocalDateTime created,
                                  LocalDateTime finished, String trace) {
        PaperAiRun run = new PaperAiRun();
        run.setId(id);
        run.setStatus(status);
        run.setCreatedAt(created);
        run.setFinishedAt(finished);
        run.setFrameworkTrace(trace);
        return run;
    }

    private static PaperAiDecision decision(String id, String runId, String source) {
        PaperAiDecision decision = new PaperAiDecision();
        decision.setId(id);
        decision.setRunId(runId);
        decision.setSource(source);
        decision.setAction("HOLD");
        return decision;
    }

    private static PaperOrder order(String id, String decisionId) {
        PaperOrder order = new PaperOrder();
        order.setId(id);
        order.setDecisionId(decisionId);
        return order;
    }
}
