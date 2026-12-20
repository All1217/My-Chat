package com.mychat.apps.papertrade.replay;

import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.ledger.PaperRoundTripCalculator;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.performance.PaperPerformanceSettingsService;
import com.mychat.apps.papertrade.performance.entity.po.PaperPerformanceSettings;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.VariantResult;
import com.mychat.apps.papertrade.replay.entity.dto.PaperReplayRequest;
import com.mychat.apps.papertrade.replay.entity.dto.PaperReplayVariantRequest;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayRun;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayVariant;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayParams;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayFillMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayRunMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplaySnapshotMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayVariantMapper;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiSubmitVO;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 回放提交校验、异步失败落库与删除级联。 */
class PaperReplayServiceTest {

    private PaperReplayRunMapper runMapper;
    private PaperReplayVariantMapper variantMapper;
    private PaperReplaySnapshotMapper snapshotMapper;
    private PaperReplayFillMapper fillMapper;
    private PaperReplayEngine engine;
    private PaperReplayStore store;
    private MarketQuoteClient quoteClient;
    private PaperPerformanceSettingsService settingsService;
    private PaperTradeService tradeService;
    private PaperTradeProperties properties;
    private PaperRunLifecycle lifecycle;
    private AsyncJobService asyncJobService;
    private PaperReplayService service;

    @BeforeEach
    void setUp() {
        runMapper = mock(PaperReplayRunMapper.class);
        variantMapper = mock(PaperReplayVariantMapper.class);
        snapshotMapper = mock(PaperReplaySnapshotMapper.class);
        fillMapper = mock(PaperReplayFillMapper.class);
        engine = mock(PaperReplayEngine.class);
        store = mock(PaperReplayStore.class);
        quoteClient = mock(MarketQuoteClient.class);
        settingsService = mock(PaperPerformanceSettingsService.class);
        tradeService = mock(PaperTradeService.class);
        properties = new PaperTradeProperties();
        lifecycle = mock(PaperRunLifecycle.class);
        asyncJobService = mock(AsyncJobService.class);
        service = new PaperReplayService(runMapper, variantMapper, snapshotMapper, fillMapper, engine,
                store, quoteClient, settingsService, tradeService, properties, lifecycle, asyncJobService);
    }

    @Test
    void submitCreatesPendingRunVariantsAndJob() {
        PaperAccount account = new PaperAccount();
        account.setInitialCash(new BigDecimal("100000"));
        when(tradeService.requireAccount()).thenReturn(account);
        PaperPerformanceSettings cfg = new PaperPerformanceSettings();
        cfg.setBenchmarkSymbol("SH:000300");
        cfg.setRiskFreeRate(new BigDecimal("0.02"));
        when(settingsService.requireSettings()).thenReturn(cfg);
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-1");
        when(asyncJobService.submit(eq(PaperReplayService.JOB_TYPE), anyString(), anyString(),
                isNull(), anyBoolean())).thenReturn(job);

        PaperAiSubmitVO vo = service.submit(request());

        assertThat(vo.getStatus()).isEqualTo(PaperReplayRun.STATUS_PENDING);
        assertThat(vo.getJobId()).isEqualTo("job-1");
        ArgumentCaptor<PaperReplayRun> runCap = ArgumentCaptor.forClass(PaperReplayRun.class);
        verify(runMapper).insert(runCap.capture());
        PaperReplayRun run = runCap.getValue();
        assertThat(run.getInitialCash()).isEqualByComparingTo("100000");
        assertThat(run.getSymbolsJson()).contains("600519").contains("510300");
        assertThat(run.getBenchmarkSymbol()).isEqualTo("SH:000300");
        assertThat(run.getJobId()).isEqualTo("job-1");
        ArgumentCaptor<PaperReplayVariant> varCap = ArgumentCaptor.forClass(PaperReplayVariant.class);
        verify(variantMapper, times(2)).insert(varCap.capture());
        assertThat(varCap.getAllValues()).extracting(PaperReplayVariant::getLabel)
                .containsExactly("A", "B");
        assertThat(varCap.getAllValues().get(0).getParamsJson()).contains("\"shortMa\":5");
        verify(lifecycle).requireNoActive(eq(runMapper), any());
    }

    @Test
    void submitRejectsDisabledUsSymbolsRangeAndVariantLimits() {
        PaperAccount account = new PaperAccount();
        account.setInitialCash(new BigDecimal("100000"));
        when(tradeService.requireAccount()).thenReturn(account);
        properties.setReplayEnabled(false);
        assertThatThrownBy(() -> service.submit(request()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("关闭");
        properties.setReplayEnabled(true);

        PaperReplayRequest us = request();
        us.setSymbols(List.of("AAPL"));
        assertThatThrownBy(() -> service.submit(us))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A 股");

        PaperReplayRequest tooLong = request();
        tooLong.setStartDate(LocalDate.of(2022, 1, 1));
        assertThatThrownBy(() -> service.submit(tooLong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("3 年");

        PaperReplayRequest tooMany = request();
        tooMany.setVariants(List.of(variant("A"), variant("B"), variant("C"), variant("D"), variant("E")));
        assertThatThrownBy(() -> service.submit(tooMany))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 组");
        verify(runMapper, never()).insert(any(PaperReplayRun.class));
    }

    @Test
    void runFailureMarksFailedAndDoesNotSave() {
        PaperReplayRun run = run();
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(lifecycle.tryMarkRunning(eq(runMapper), any())).thenReturn(true);
        when(quoteClient.fetch("600519", "3Y")).thenThrow(new RuntimeException("network"));

        assertThatThrownBy(() -> service.run("run-1")).isInstanceOf(RuntimeException.class);

        ArgumentCaptor<PaperReplayRun> cap = ArgumentCaptor.forClass(PaperReplayRun.class);
        verify(runMapper).updateById(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo(PaperReplayRun.STATUS_FAILED);
        assertThat(cap.getValue().getErrorMessage()).contains("network");
        verify(store, never()).saveResult(any(), any(), any());
    }

    @Test
    void runSuccessDelegatesToEngineAndStore() throws Exception {
        PaperReplayRun run = run();
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(lifecycle.tryMarkRunning(eq(runMapper), any())).thenReturn(true);
        when(quoteClient.fetch("600519", "3Y")).thenReturn(quote("600519"));
        when(quoteClient.fetch("SH:000300", "3Y")).thenReturn(quote("SH:000300"));
        PaperReplayVariant variant = new PaperReplayVariant();
        variant.setId("v-1");
        variant.setRunId("run-1");
        variant.setLabel("A");
        variant.setParamsJson("{}");
        when(variantMapper.selectList(any())).thenReturn(List.of(variant));
        PaperPerformanceSettings cfg = new PaperPerformanceSettings();
        cfg.setBenchmarkSymbol("SH:000300");
        cfg.setRiskFreeRate(new BigDecimal("0.02"));
        when(settingsService.requireSettings()).thenReturn(cfg);
        VariantResult result = new VariantResult("A", new PaperReplayParams(), List.of(), List.of(),
                List.of(), null, null, null,
                new PaperRoundTripCalculator.Summary(0, null, null, null, List.of()),
                new BigDecimal("100000"));
        when(engine.run(any())).thenReturn(List.of(result));

        service.run("run-1");

        verify(engine).run(any());
        verify(store).saveResult(eq(run), eq(List.of(variant)), eq(List.of(result)));
    }

    @Test
    void deleteRejectsRunningAndCascadesForFinishedRun() {
        PaperReplayRun running = run();
        running.setStatus(PaperReplayRun.STATUS_RUNNING);
        when(runMapper.selectById("run-1")).thenReturn(running);
        assertThatThrownBy(() -> service.delete("run-1"))
                .isInstanceOf(IllegalStateException.class);
        verify(fillMapper, never()).delete(any());

        PaperReplayRun done = run();
        done.setStatus(PaperReplayRun.STATUS_SUCCEEDED);
        when(runMapper.selectById("run-1")).thenReturn(done);
        when(runMapper.deleteFinished("run-1")).thenReturn(1);
        service.delete("run-1");
        verify(runMapper).deleteFinished("run-1");
        verify(fillMapper).delete(any());
        verify(snapshotMapper).delete(any());
        verify(variantMapper).delete(any());
    }

    @Test
    void recoverStaleRunsMarksPendingAndRunningFailed() {
        PaperReplayRun pending = run();
        PaperReplayRun running = run();
        running.setId("run-2");
        running.setStatus(PaperReplayRun.STATUS_RUNNING);
        when(runMapper.selectList(any())).thenReturn(List.of(pending, running));

        int count = service.recoverStaleRuns();

        assertThat(count).isEqualTo(2);
        assertThat(pending.getStatus()).isEqualTo(PaperReplayRun.STATUS_FAILED);
        assertThat(running.getStatus()).isEqualTo(PaperReplayRun.STATUS_FAILED);
        assertThat(pending.getErrorMessage()).contains("应用重启");
        verify(runMapper, times(2)).updateById(any(PaperReplayRun.class));
    }

    private static PaperReplayRequest request() {
        PaperReplayRequest req = new PaperReplayRequest();
        req.setName("测试回放");
        req.setSymbols(List.of("600519", "510300"));
        req.setStartDate(LocalDate.of(2026, 12, 1));
        req.setEndDate(LocalDate.of(2026, 12, 10));
        PaperReplayVariantRequest a = variant("A");
        PaperReplayVariantRequest b = variant("B");
        b.setShortMa(10);
        b.setLongMa(60);
        req.setVariants(List.of(a, b));
        return req;
    }

    private static PaperReplayVariantRequest variant(String label) {
        PaperReplayVariantRequest v = new PaperReplayVariantRequest();
        v.setLabel(label);
        v.setShortMa(null);
        v.setLongMa(null);
        v.setMaxPositions(null);
        v.setPositionPct(null);
        v.setTakeProfitPct(null);
        v.setStopLossPct(null);
        v.setMaxHoldBars(null);
        v.setCooldownBars(null);
        return v;
    }

    private static PaperReplayRun run() {
        PaperReplayRun run = new PaperReplayRun();
        run.setId("run-1");
        run.setStatus(PaperReplayRun.STATUS_PENDING);
        run.setSymbolsJson("[\"600519\"]");
        run.setBenchmarkSymbol("SH:000300");
        run.setStartDate(LocalDate.of(2026, 12, 1));
        run.setEndDate(LocalDate.of(2026, 12, 18));
        run.setInitialCash(new BigDecimal("100000"));
        return run;
    }

    private static MarketQuoteVO quote(String symbol) {
        MarketQuoteVO q = new MarketQuoteVO();
        q.setSymbol(symbol);
        q.setVolumeMultiplier(1);
        q.setHistory(List.of(new KlinePointVO("2026-12-18", 10.0, 10.0, 10.5, 9.5,
                1000L, 100000d, null)));
        return q;
    }
}
