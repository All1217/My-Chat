package com.mychat.apps.papertrade.trader;

import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.agent.PaperAgentRuntimeAdapter;
import com.mychat.apps.papertrade.evaluator.PaperTradeEvaluatorService;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.research.PaperResearchService;
import com.mychat.apps.papertrade.risk.PaperPositionExitService;
import com.mychat.apps.papertrade.risk.PaperRiskGuard;
import com.mychat.apps.papertrade.risk.PaperRiskSettingsService;
import com.mychat.apps.papertrade.risk.entity.po.PaperRiskSettings;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiRun;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import com.mychat.apps.papertrade.trader.mapper.PaperAiRunMapper;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 空候选且空持仓时交易轮直接成功，不调用模型。 */
class PaperAiTraderIdleRoundTest {

    /** 默认 skip-ai-when-idle 开启时短路成功。 */
    @Test
    void shouldShortCircuitWhenNoCandidateAndNoPosition() throws Exception {
        PaperAiRunMapper runMapper = mock(PaperAiRunMapper.class);
        PaperAiDecisionMapper decisionMapper = mock(PaperAiDecisionMapper.class);
        PaperStrategyService strategyService = mock(PaperStrategyService.class);
        PaperAiContextBuilder contextBuilder = mock(PaperAiContextBuilder.class);
        PaperRiskGuard riskGuard = mock(PaperRiskGuard.class);
        PaperTradeService tradeService = mock(PaperTradeService.class);
        PaperPositionExitService exitService = mock(PaperPositionExitService.class);
        PaperTradeEvaluatorService evaluatorService = mock(PaperTradeEvaluatorService.class);
        AsyncJobService asyncJobService = mock(AsyncJobService.class);
        PaperAgentRuntimeAdapter agentRuntime = mock(PaperAgentRuntimeAdapter.class);
        AgentRunRepository agentRunRepository = mock(AgentRunRepository.class);
        PaperResearchService researchService = mock(PaperResearchService.class);
        PaperRiskSettingsService riskSettingsService = mock(PaperRiskSettingsService.class);
        PaperRunLifecycle lifecycle = mock(PaperRunLifecycle.class);
        PaperAiRun run = new PaperAiRun();
        run.setId("run-1");
        run.setJobId("job-1");
        run.setStatus(PaperAiRun.STATUS_PENDING);
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(lifecycle.<PaperAiRun>tryMarkRunning(any(), any())).thenReturn(true);
        PaperAccount account = new PaperAccount();
        account.setCash(BigDecimal.valueOf(50000));
        when(tradeService.requireAccount()).thenReturn(account);
        when(tradeService.markEquity()).thenReturn(
                new PaperTradeService.EquityMark(BigDecimal.valueOf(50000), true));
        when(tradeService.listPositionEntities()).thenReturn(List.of());
        when(tradeService.activeCooldownSymbols()).thenReturn(Set.of());
        when(tradeService.isBuyPaused()).thenReturn(false);
        when(tradeService.isDrawdownRestricted(any())).thenReturn(false);
        when(riskSettingsService.requireSettings()).thenReturn(new PaperRiskSettings());
        when(decisionMapper.selectList(any())).thenReturn(List.of());
        PaperAiContextBuilder.BuiltContext context = new PaperAiContextBuilder.BuiltContext(
                "{}", List.of(), Set.of(), Map.of(), Map.of(), null,
                BigDecimal.ZERO, false, BigDecimal.valueOf(50000), Set.of(), 0);
        when(contextBuilder.build()).thenReturn(context);
        PaperAiTraderService service = new PaperAiTraderService(
                runMapper, decisionMapper, strategyService, contextBuilder, riskGuard,
                tradeService, new PaperTradeProperties(), exitService, evaluatorService,
                asyncJobService, agentRuntime, lifecycle, agentRunRepository,
                researchService, riskSettingsService);

        service.runRound("run-1");

        ArgumentCaptor<PaperAiRun> captor = ArgumentCaptor.forClass(PaperAiRun.class);
        verify(runMapper, atLeastOnce()).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(PaperAiRun.STATUS_SUCCEEDED);
        verify(agentRuntime, never()).trader(any(), any(), any());
    }
}
