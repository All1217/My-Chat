package com.mychat.apps.papertrade.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.analysis.PaperDipSignalEvaluator.DipEvaluation;
import com.mychat.apps.papertrade.analysis.PaperDipSignalEvaluator.DipLayer;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistAnalysisRun;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistItem;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistSignal;
import com.mychat.apps.papertrade.analysis.mapper.PaperWatchlistAnalysisRunMapper;
import com.mychat.apps.papertrade.analysis.mapper.PaperWatchlistSignalMapper;
import com.mychat.apps.papertrade.mail.PaperMailService;
import com.mychat.apps.papertrade.schedule.PaperScheduleService;
import com.mychat.apps.papertrade.schedule.entity.po.PaperScheduleSettings;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 自选低点分析：发信阈值、汇总、去重、空列表与单票失败隔离。 */
class PaperDipAnalysisServiceTest {

    private static final LocalDate TRADE_DATE = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1);

    /** 多只触发只发一封汇总邮件，并回写分析计数。 */
    @Test
    void shouldSendOneConsolidatedEmailForTriggeredSignals() throws Exception {
        Fixture f = fixture();
        when(f.watchlist.listEntities()).thenReturn(List.of(item("600519", "贵州茅台"), item("510300", "沪深300ETF")));
        when(f.quote.fetch(anyString(), eq("1Y"))).thenReturn(new MarketQuoteVO());
        when(f.evaluator.evaluate(any(), any(), eq(3))).thenReturn(
                evaluation("600519", "贵州茅台", 3, true),
                evaluation("510300", "沪深300ETF", 2, false));
        when(f.runMapper.selectById("run-1")).thenReturn(pendingRun());
        when(f.lifecycle.<PaperWatchlistAnalysisRun>tryMarkRunning(any(), any())).thenReturn(true);
        when(f.signalMapper.selectOne(any())).thenReturn(null);
        when(f.schedule.requireSettings()).thenReturn(settings());
        when(f.mail.send(eq("alert@example.com"), anyString(), anyString())).thenReturn(PaperMailService.STATUS_SENT);

        f.service.run("run-1");

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(f.mail).send(eq("alert@example.com"), contains(TRADE_DATE.toString()), body.capture());
        assertThat(body.getValue()).contains("贵州茅台").contains("[通过]")
                .contains("观察名单").contains("沪深300ETF");
        ArgumentCaptor<PaperWatchlistAnalysisRun> runCaptor = ArgumentCaptor.forClass(PaperWatchlistAnalysisRun.class);
        verify(f.runMapper, org.mockito.Mockito.atLeastOnce()).updateById(runCaptor.capture());
        PaperWatchlistAnalysisRun finalRun = runCaptor.getValue();
        assertThat(finalRun.getStatus()).isEqualTo(PaperWatchlistAnalysisRun.STATUS_SUCCEEDED);
        assertThat(finalRun.getAnalyzedCount()).isEqualTo(2);
        assertThat(finalRun.getTriggeredCount()).isEqualTo(1);
        assertThat(finalRun.getWatchCount()).isEqualTo(1);
        assertThat(finalRun.getEmailStatus()).isEqualTo(PaperMailService.STATUS_SENT);
    }

    /** 未达到 3/4 时不发邮件。 */
    @Test
    void shouldNotSendEmailWhenNoSignalTriggered() throws Exception {
        Fixture f = fixture();
        when(f.watchlist.listEntities()).thenReturn(List.of(item("600519", "贵州茅台")));
        when(f.quote.fetch(anyString(), eq("1Y"))).thenReturn(new MarketQuoteVO());
        when(f.evaluator.evaluate(any(), any(), eq(3))).thenReturn(evaluation("600519", "贵州茅台", 2, false));
        when(f.runMapper.selectById("run-1")).thenReturn(pendingRun());
        when(f.lifecycle.<PaperWatchlistAnalysisRun>tryMarkRunning(any(), any())).thenReturn(true);
        when(f.signalMapper.selectOne(any())).thenReturn(null);
        when(f.schedule.requireSettings()).thenReturn(settings(false));

        f.service.run("run-1");

        verify(f.mail, never()).send(any(), any(), any());
    }

    /** 没有 3/4 强触发但有 2/4 观察标的时，按开关发送观察摘要邮件。 */
    @Test
    void shouldSendObservationEmailWhenOnlyWatchSignalExists() throws Exception {
        Fixture f = fixture();
        when(f.watchlist.listEntities()).thenReturn(List.of(item("600519", "贵州茅台")));
        when(f.quote.fetch(anyString(), eq("1Y"))).thenReturn(new MarketQuoteVO());
        when(f.evaluator.evaluate(any(), any(), eq(3))).thenReturn(evaluation("600519", "贵州茅台", 2, false));
        when(f.runMapper.selectById("run-1")).thenReturn(pendingRun());
        when(f.lifecycle.<PaperWatchlistAnalysisRun>tryMarkRunning(any(), any())).thenReturn(true);
        when(f.signalMapper.selectOne(any())).thenReturn(null);
        when(f.mail.send(eq("alert@example.com"), anyString(), anyString())).thenReturn(PaperMailService.STATUS_SENT);

        f.service.run("run-1");

        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(f.mail).send(eq("alert@example.com"), subject.capture(), body.capture());
        assertThat(subject.getValue()).contains("观察").contains(TRADE_DATE.toString());
        assertThat(body.getValue()).contains("观察名单").contains("贵州茅台");
        ArgumentCaptor<PaperWatchlistAnalysisRun> runCaptor = ArgumentCaptor.forClass(PaperWatchlistAnalysisRun.class);
        verify(f.runMapper, org.mockito.Mockito.atLeastOnce()).updateById(runCaptor.capture());
        PaperWatchlistAnalysisRun finalRun = runCaptor.getValue();
        assertThat(finalRun.getTriggeredCount()).isZero();
        assertThat(finalRun.getWatchCount()).isEqualTo(1);
        assertThat(finalRun.getEmailStatus()).isEqualTo(PaperMailService.STATUS_SENT);
    }

    /** 同一交易日已成功发信后重跑不重复发。 */
    @Test
    void shouldNotResendAlreadySentSignalForSameTradeDate() throws Exception {
        Fixture f = fixture();
        PaperWatchlistSignal existing = new PaperWatchlistSignal();
        existing.setId("sig-1");
        existing.setSymbol("600519");
        existing.setTradeDate(TRADE_DATE);
        existing.setTriggered(true);
        existing.setEmailStatus(PaperMailService.STATUS_SENT);
        when(f.watchlist.listEntities()).thenReturn(List.of(item("600519", "贵州茅台")));
        when(f.quote.fetch(anyString(), eq("1Y"))).thenReturn(new MarketQuoteVO());
        when(f.evaluator.evaluate(any(), any(), eq(3))).thenReturn(evaluation("600519", "贵州茅台", 3, true));
        when(f.runMapper.selectById("run-1")).thenReturn(pendingRun());
        when(f.lifecycle.<PaperWatchlistAnalysisRun>tryMarkRunning(any(), any())).thenReturn(true);
        when(f.signalMapper.selectOne(any())).thenReturn(existing);

        f.service.run("run-1");

        verify(f.mail, never()).send(any(), any(), any());
    }

    /** 无自选时成功空跑且不发邮件。 */
    @Test
    void shouldFinishWithoutEmailWhenWatchlistEmpty() throws Exception {
        Fixture f = fixture();
        when(f.watchlist.listEntities()).thenReturn(List.of());
        when(f.runMapper.selectById("run-1")).thenReturn(pendingRun());
        when(f.lifecycle.<PaperWatchlistAnalysisRun>tryMarkRunning(any(), any())).thenReturn(true);

        f.service.run("run-1");

        verify(f.mail, never()).send(any(), any(), any());
        verify(f.quote, never()).fetch(any(), any());
    }

    /** 单只行情失败不影响其余标的。 */
    @Test
    void shouldContinueWhenOneSymbolFails() throws Exception {
        Fixture f = fixture();
        when(f.watchlist.listEntities()).thenReturn(List.of(item("600519", "贵州茅台"), item("510300", "沪深300ETF")));
        when(f.quote.fetch("600519", "1Y")).thenThrow(new IllegalArgumentException("行情失败"));
        when(f.quote.fetch("510300", "1Y")).thenReturn(new MarketQuoteVO());
        when(f.evaluator.evaluate(any(), any(), eq(3))).thenReturn(evaluation("510300", "沪深300ETF", 2, false));
        when(f.runMapper.selectById("run-1")).thenReturn(pendingRun());
        when(f.lifecycle.<PaperWatchlistAnalysisRun>tryMarkRunning(any(), any())).thenReturn(true);
        when(f.signalMapper.selectOne(any())).thenReturn(null);

        f.service.run("run-1");

        ArgumentCaptor<PaperWatchlistAnalysisRun> runCaptor = ArgumentCaptor.forClass(PaperWatchlistAnalysisRun.class);
        verify(f.runMapper, org.mockito.Mockito.atLeastOnce()).updateById(runCaptor.capture());
        assertThat(runCaptor.getValue().getAnalyzedCount()).isEqualTo(1);
        assertThat(runCaptor.getValue().getErrorMessage()).contains("600519");
    }

    private static Fixture fixture() {
        PaperWatchlistService watchlist = mock(PaperWatchlistService.class);
        PaperDipSignalEvaluator evaluator = mock(PaperDipSignalEvaluator.class);
        PaperWatchlistAnalysisRunMapper runMapper = mock(PaperWatchlistAnalysisRunMapper.class);
        PaperWatchlistSignalMapper signalMapper = mock(PaperWatchlistSignalMapper.class);
        MarketQuoteClient quote = mock(MarketQuoteClient.class);
        AsyncJobService asyncJobService = mock(AsyncJobService.class);
        PaperRunLifecycle lifecycle = mock(PaperRunLifecycle.class);
        PaperMailService mail = mock(PaperMailService.class);
        PaperScheduleService schedule = mock(PaperScheduleService.class);
        PaperDipAnalysisService service = new PaperDipAnalysisService(
                watchlist, evaluator, runMapper, signalMapper, quote, asyncJobService,
                lifecycle, mail, schedule, new ObjectMapper());
        when(schedule.requireSettings()).thenReturn(settings());
        return new Fixture(watchlist, evaluator, runMapper, signalMapper, quote, lifecycle, mail, schedule, service);
    }

    private static PaperWatchlistAnalysisRun pendingRun() {
        PaperWatchlistAnalysisRun run = new PaperWatchlistAnalysisRun();
        run.setId("run-1");
        run.setStatus(PaperWatchlistAnalysisRun.STATUS_PENDING);
        run.setTriggerType(PaperWatchlistAnalysisRun.TRIGGER_MANUAL);
        return run;
    }

    private static PaperWatchlistItem item(String symbol, String name) {
        PaperWatchlistItem item = new PaperWatchlistItem();
        item.setSymbol(symbol);
        item.setName(name);
        return item;
    }

    private static PaperScheduleSettings settings() {
        return settings(true);
    }

    private static PaperScheduleSettings settings(boolean watchEmailEnabled) {
        PaperScheduleSettings settings = new PaperScheduleSettings();
        settings.setEvaluatorEmail("alert@example.com");
        settings.setAnalysisMinScore(3);
        settings.setAnalysisWatchEmailEnabled(watchEmailEnabled);
        return settings;
    }

    private static DipEvaluation evaluation(String symbol, String name, int score, boolean triggered) {
        boolean trend = score >= 1;
        boolean rsi = score >= 2;
        boolean band = score >= 3;
        List<DipLayer> layers = List.of(
                new DipLayer("TREND", "长期趋势", trend, 100.0, "元", "收盘价 > MA200", "趋势"),
                new DipLayer("RSI2", "短期超卖", rsi, 8.5, "", "RSI(2) ≤ 10", "超卖"),
                new DipLayer("LOWER_BAND", "触及下轨", band, 95.0, "元", "收盘价 ≤ 布林下轨", "下轨"),
                new DipLayer("REVERSAL", "放量止跌", triggered, 1.5, "倍", "放量 ≥ 1.2 倍且收阳", "确认"));
        return new DipEvaluation(TRADE_DATE, name, 96.0, score, triggered, true, null, layers);
    }

    private record Fixture(PaperWatchlistService watchlist, PaperDipSignalEvaluator evaluator,
                           PaperWatchlistAnalysisRunMapper runMapper, PaperWatchlistSignalMapper signalMapper,
                           MarketQuoteClient quote, PaperRunLifecycle lifecycle, PaperMailService mail,
                           PaperScheduleService schedule, PaperDipAnalysisService service) {
    }
}
