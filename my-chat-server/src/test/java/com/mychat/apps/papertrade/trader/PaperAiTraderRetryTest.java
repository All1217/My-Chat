package com.mychat.apps.papertrade.trader;

import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.agent.PaperAgentRunException;
import com.mychat.apps.papertrade.agent.PaperAgentRuntimeAdapter;
import com.mychat.apps.papertrade.evaluator.PaperTradeEvaluatorService;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.research.PaperResearchService;
import com.mychat.apps.papertrade.risk.PaperPositionExitService;
import com.mychat.apps.papertrade.risk.PaperRiskGuard;
import com.mychat.apps.papertrade.risk.PaperRiskSettingsService;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import com.mychat.apps.papertrade.trader.mapper.PaperAiRunMapper;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.apps.papertrade.workflow.PaperWorkflowTrace;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 交易员重试：无 AI 写入才重试；有 AI 行立即停止。 */
@ExtendWith(MockitoExtension.class)
class PaperAiTraderRetryTest {

    @Mock
    private PaperAiRunMapper runMapper;
    @Mock
    private PaperAiDecisionMapper decisionMapper;
    @Mock
    private PaperStrategyService strategyService;
    @Mock
    private PaperAiContextBuilder contextBuilder;
    @Mock
    private PaperRiskGuard riskGuard;
    @Mock
    private PaperTradeService tradeService;
    @Mock
    private PaperPositionExitService exitService;
    @Mock
    private PaperTradeEvaluatorService evaluatorService;
    @Mock
    private AsyncJobService asyncJobService;
    @Mock
    private PaperAgentRuntimeAdapter agentRuntime;
    @Mock
    private PaperRunLifecycle lifecycle;
    @Mock
    private AgentRunRepository agentRunRepository;
    @Mock
    private PaperResearchService researchService;
    @Mock
    private PaperRiskSettingsService riskSettingsService;

    private PaperAiTraderService service;

    @BeforeEach
    void setUp() {
        service = new PaperAiTraderService(runMapper, decisionMapper, strategyService,
                contextBuilder, riskGuard, tradeService, new PaperTradeProperties(),
                exitService, evaluatorService, asyncJobService, agentRuntime, lifecycle,
                agentRunRepository, researchService, riskSettingsService);
    }

    /** 无 AI 写入时重试一次并成功。 */
    @Test
    void shouldRetryOnceWithoutSideEffects() throws Exception {
        PaperAgentRuntimeAdapter.Outcome expected =
                new PaperAgentRuntimeAdapter.Outcome("{\"decisions\":[]}", "", "{}", "run-1");
        when(decisionMapper.selectCount(any())).thenReturn(0L);
        when(agentRuntime.trader(anyString(), anyString(), anyString()))
                .thenThrow(new PaperAgentRunException(
                        PaperAgentRunException.FailureType.DECISION_INVALID, "bad", true))
                .thenReturn(expected);
        PaperWorkflowTrace trace = new PaperWorkflowTrace();

        PaperAgentRuntimeAdapter.Outcome actual = service.callAgentWithRetry(
                trace, "strategy", "{}", "run-1", "job-1", 0);

        assertThat(actual).isSameAs(expected);
        verify(agentRuntime, times(2)).trader(anyString(), anyString(), anyString());
        assertThat(trace.toJson(new com.fasterxml.jackson.databind.ObjectMapper()))
                .contains("\"aiAttempts\":2");
    }

    /** 已有 AI 决策行时绝不重试。 */
    @Test
    void shouldNotRetryWhenAiRowsAlreadyWritten() {
        when(decisionMapper.selectCount(any())).thenReturn(1L);
        when(agentRuntime.trader(anyString(), anyString(), anyString()))
                .thenThrow(new PaperAgentRunException(
                        PaperAgentRunException.FailureType.DECISION_INVALID, "bad", true));
        PaperWorkflowTrace trace = new PaperWorkflowTrace();

        assertThatThrownBy(() -> service.callAgentWithRetry(
                trace, "strategy", "{}", "run-1", "job-1", 0))
                .isInstanceOf(PaperAgentRunException.class);
        verify(agentRuntime, times(1)).trader(anyString(), anyString(), anyString());
    }

    /** 预算失败不可重试。 */
    @Test
    void shouldNotRetryBudgetFailure() {
        when(agentRuntime.trader(anyString(), anyString(), anyString()))
                .thenThrow(new PaperAgentRunException(
                        PaperAgentRunException.FailureType.BUDGET, "budget", false));

        assertThatThrownBy(() -> service.callAgentWithRetry(
                new PaperWorkflowTrace(), "strategy", "{}", "run-1", "job-1", 0))
                .isInstanceOf(PaperAgentRunException.class);
        verify(agentRuntime, times(1)).trader(anyString(), anyString(), anyString());
    }
}
