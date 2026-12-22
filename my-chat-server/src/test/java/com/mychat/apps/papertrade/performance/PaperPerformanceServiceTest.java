package com.mychat.apps.papertrade.performance;

import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.PaperOrderSettlementService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import com.mychat.apps.papertrade.performance.entity.po.PaperEquitySnapshot;
import com.mychat.apps.papertrade.performance.entity.po.PaperPerformanceSettings;
import com.mychat.apps.papertrade.performance.entity.vo.PaperEquitySnapshotVO;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceReportVO;
import com.mychat.apps.papertrade.performance.mapper.PaperEquitySnapshotMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 净值快照日期守卫、幂等 upsert 与阶段报告（整体/样本内/样本外）。 */
class PaperPerformanceServiceTest {

    private PaperTradeService tradeService;
    private PaperPerformanceSettingsService settingsService;
    private PaperEquitySnapshotMapper snapshotMapper;
    private PaperTradeFillMapper fillMapper;
    private MarketQuoteClient quoteClient;
    private PaperAccountMapper accountMapper;
    private PaperOrderSettlementService settlementService;
    private PaperPerformanceService service;
    private static final LocalDateTime FIXED_NOW = LocalDateTime.of(2026, 12, 20, 16, 0);

    @BeforeEach
    void setUp() {
        tradeService = mock(PaperTradeService.class);
        settingsService = mock(PaperPerformanceSettingsService.class);
        snapshotMapper = mock(PaperEquitySnapshotMapper.class);
        fillMapper = mock(PaperTradeFillMapper.class);
        quoteClient = mock(MarketQuoteClient.class);
        accountMapper = mock(PaperAccountMapper.class);
        settlementService = mock(PaperOrderSettlementService.class);
        service = new PaperPerformanceService(tradeService, settingsService, snapshotMapper,
                fillMapper, quoteClient, accountMapper, settlementService) {
            @Override
            LocalDateTime nowCn() {
                return FIXED_NOW;
            }
        };
    }

    @Test
    void snapshotAllowedRequiresCompletedBarAndStageStart() {
        LocalDate stageStart = LocalDate.of(2026, 12, 1);
        assertThat(PaperPerformanceService.snapshotAllowed(
                LocalDate.of(2026, 12, 18), stageStart,
                LocalDateTime.of(2026, 12, 20, 10, 0))).isTrue();
        assertThat(PaperPerformanceService.snapshotAllowed(
                LocalDate.of(2026, 12, 20), stageStart,
                LocalDateTime.of(2026, 12, 20, 14, 0))).isFalse();
        assertThat(PaperPerformanceService.snapshotAllowed(
                LocalDate.of(2026, 12, 20), stageStart,
                LocalDateTime.of(2026, 12, 20, 15, 5))).isTrue();
        assertThat(PaperPerformanceService.snapshotAllowed(
                LocalDate.of(2026, 11, 30), stageStart,
                LocalDateTime.of(2026, 12, 20, 16, 0))).isFalse();
        assertThat(PaperPerformanceService.snapshotAllowed(
                LocalDate.of(2026, 12, 21), stageStart,
                LocalDateTime.of(2026, 12, 20, 16, 0))).isFalse();
        // 周一基准仍停在周五：陈旧行情不写入历史日期
        assertThat(PaperPerformanceService.snapshotAllowed(
                LocalDate.of(2026, 12, 18), stageStart,
                LocalDateTime.of(2026, 12, 21, 15, 20))).isFalse();
    }

    @Test
    void refreshSnapshotInsertsLatestCompletedBar() {
        PaperAccount account = account();
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(null));
        when(quoteClient.fetchFresh("SH:000300", "1M")).thenReturn(benchQuote());
        when(tradeService.markEquity()).thenReturn(new PaperTradeService.EquityMark(new BigDecimal("1100"), true));
        when(snapshotMapper.selectOne(any())).thenReturn(null);

        PaperEquitySnapshotVO vo = service.refreshSnapshot();

        assertThat(vo.getSnapshotDate()).isEqualTo("2026-12-18");
        assertThat(vo.getEquity()).isEqualByComparingTo("1100");
        assertThat(vo.getMarketValue()).isEqualByComparingTo("200");
        assertThat(vo.getBenchmarkClose()).isEqualByComparingTo("105");
        ArgumentCaptor<PaperEquitySnapshot> captor = ArgumentCaptor.forClass(PaperEquitySnapshot.class);
        verify(snapshotMapper).insert(captor.capture());
        assertThat(captor.getValue().getStageStartedAt()).isEqualTo(account.getStageStartedAt());
        verify(settlementService).settleDue();
    }

    @Test
    void refreshSnapshotUpdatesExistingRowIdempotently() {
        PaperAccount account = account();
        PaperEquitySnapshot existing = new PaperEquitySnapshot();
        existing.setId("snap-1");
        existing.setAccountId("default");
        existing.setSnapshotDate(LocalDate.of(2026, 12, 18));
        existing.setStageStartedAt(account.getStageStartedAt());
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(null));
        when(quoteClient.fetchFresh("SH:000300", "1M")).thenReturn(benchQuote());
        when(tradeService.markEquity()).thenReturn(new PaperTradeService.EquityMark(new BigDecimal("1100"), true));
        when(snapshotMapper.selectOne(any())).thenReturn(existing);

        PaperEquitySnapshotVO vo = service.refreshSnapshot();

        assertThat(vo.getId()).isEqualTo("snap-1");
        verify(snapshotMapper).updateById(existing);
        verify(snapshotMapper, never()).insert(any(PaperEquitySnapshot.class));
    }

    @Test
    void refreshSnapshotRejectsIncompleteEquityAndEarlyStage() {
        PaperAccount account = account();
        when(tradeService.requireAccountForUpdate()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(null));
        when(quoteClient.fetchFresh("SH:000300", "1M")).thenReturn(benchQuote());
        when(tradeService.markEquity()).thenReturn(new PaperTradeService.EquityMark(new BigDecimal("1100"), false));
        assertThatThrownBy(() -> service.refreshSnapshot())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("持仓行情缺失");

        PaperAccount late = account();
        late.setStageStartedAt(LocalDateTime.of(2026, 12, 19, 10, 0));
        when(tradeService.requireAccountForUpdate()).thenReturn(late);
        assertThatThrownBy(() -> service.refreshSnapshot())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("阶段开始后");
    }

    @Test
    void reportComputesOverallAndSampleSplit() {
        PaperAccount account = account();
        when(tradeService.requireAccount()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(LocalDate.of(2026, 12, 18)));
        when(snapshotMapper.selectList(any())).thenReturn(List.of(
                snapshot("2026-12-18", "1100", "105"),
                snapshot("2026-12-19", "990", "102")));
        when(fillMapper.selectList(any())).thenReturn(List.of(fill("2026-12-18", 100, "5", "5")));
        when(quoteClient.fetchFresh(eq("SH:000300"), anyString())).thenReturn(reportBenchQuote());

        PaperPerformanceReportVO report = service.report();

        assertThat(report.getStartCash()).isEqualByComparingTo("1000");
        assertThat(report.getEndEquity()).isEqualByComparingTo("990");
        assertThat(report.getSnapshotCount()).isEqualTo(2);
        assertThat(report.getMetrics().getTwr()).isEqualByComparingTo("-0.010000");
        assertThat(report.getMetrics().getBenchmarkReturn()).isEqualByComparingTo("0.020000");
        assertThat(report.getMetrics().getExcessReturn()).isEqualByComparingTo("-0.030000");
        assertThat(report.getMetrics().getMaxDrawdown()).isEqualByComparingTo("0.100000");
        assertThat(report.getMetrics().getTurnoverRate()).isEqualByComparingTo("0.485437");
        assertThat(report.getMetrics().getCostRatio()).isEqualByComparingTo("0.004854");
        // 样本内：1000 -> 1100，基准 100 -> 105
        assertThat(report.getInSample().getTwr()).isEqualByComparingTo("0.100000");
        assertThat(report.getInSample().getBenchmarkReturn()).isEqualByComparingTo("0.050000");
        assertThat(report.getInSample().getExcessReturn()).isEqualByComparingTo("0.050000");
        // 样本外：从切线前权益 1100 -> 990，基准 105 -> 102
        assertThat(report.getOutSample().getTwr()).isEqualByComparingTo("-0.100000");
        assertThat(report.getOutSample().getBenchmarkReturn()).isEqualByComparingTo("-0.028571");
        assertThat(report.getOutSample().getExcessReturn()).isEqualByComparingTo("-0.071429");
        assertThat(report.getSeries()).hasSize(2);
        assertThat(report.getSeries().get(0).getInSample()).isTrue();
        assertThat(report.getSeries().get(1).getInSample()).isFalse();
        assertThat(report.getSeries().get(0).getEquityIndex()).isEqualByComparingTo("110.0000");
        assertThat(report.getSeries().get(0).getBenchmarkIndex()).isEqualByComparingTo("105.0000");
    }

    @Test
    void reportWithoutCutoffTreatsAllAsInSampleAndNoSnapshotsIsEmpty() {
        PaperAccount account = account();
        when(tradeService.requireAccount()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(null));
        when(snapshotMapper.selectList(any())).thenReturn(List.of(
                snapshot("2026-12-18", "1100", "105"),
                snapshot("2026-12-19", "990", "102")));
        when(fillMapper.selectList(any())).thenReturn(List.of());
        when(quoteClient.fetchFresh(eq("SH:000300"), anyString())).thenReturn(reportBenchQuote());
        PaperPerformanceReportVO report = service.report();
        assertThat(report.getInSample().getTwr()).isEqualByComparingTo("-0.010000");
        assertThat(report.getOutSample()).isNull();
        assertThat(report.getSeries().get(1).getInSample()).isTrue();

        when(snapshotMapper.selectList(any())).thenReturn(List.of());
        PaperPerformanceReportVO empty = service.report();
        assertThat(empty.getMetrics()).isNull();
        assertThat(empty.getSeries()).isEmpty();
        assertThat(empty.getEndEquity()).isNull();
    }

    @Test
    void reportDegradesWhenBenchmarkFails() {
        PaperAccount account = account();
        when(tradeService.requireAccount()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(null));
        when(snapshotMapper.selectList(any())).thenReturn(List.of(
                snapshot("2026-12-18", "1100", "105")));
        when(fillMapper.selectList(any())).thenReturn(List.of());
        when(quoteClient.fetchFresh(eq("SH:000300"), anyString())).thenThrow(new RuntimeException("network"));

        PaperPerformanceReportVO report = service.report();

        assertThat(report.getMetrics().getTwr()).isEqualByComparingTo("0.100000");
        assertThat(report.getMetrics().getBenchmarkReturn()).isNull();
        assertThat(report.getSeries().get(0).getBenchmarkClose()).isNull();
    }

    @Test
    void reportCountsFillsAfterLastSnapshotInTurnoverAndCost() {
        PaperAccount account = account();
        when(tradeService.requireAccount()).thenReturn(account);
        when(settingsService.requireSettings()).thenReturn(settings(null));
        when(snapshotMapper.selectList(any())).thenReturn(List.of(
                snapshot("2026-12-18", "1100", "105")));
        when(fillMapper.selectList(any())).thenReturn(List.of(fill("2026-12-20", 100, "10", "5")));
        when(quoteClient.fetchFresh(eq("SH:000300"), anyString())).thenReturn(reportBenchQuote());

        PaperPerformanceReportVO report = service.report();

        // avg equity = (1000+1100)/2 = 1050
        assertThat(report.getMetrics().getTotalFee()).isEqualByComparingTo("5.0000");
        assertThat(report.getMetrics().getTotalTradedNotional()).isEqualByComparingTo("1000.0000");
        assertThat(report.getMetrics().getTurnoverRate()).isEqualByComparingTo("0.952381");
        assertThat(report.getMetrics().getCostRatio()).isEqualByComparingTo("0.004762");
    }

    private static PaperAccount account() {
        PaperAccount a = new PaperAccount();
        a.setId("default");
        a.setCash(new BigDecimal("900"));
        a.setInitialCash(new BigDecimal("1000"));
        a.setStageStartedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        return a;
    }

    private static PaperPerformanceSettings settings(LocalDate cutoff) {
        PaperPerformanceSettings s = new PaperPerformanceSettings();
        s.setAccountId("default");
        s.setBenchmarkSymbol("SH:000300");
        s.setSampleCutoffDate(cutoff);
        s.setRiskFreeRate(BigDecimal.ZERO);
        return s;
    }

    private static MarketQuoteVO benchQuote() {
        MarketQuoteVO q = new MarketQuoteVO();
        q.setHistory(List.of(bar("2026-12-17", "100"), bar("2026-12-18", "105")));
        return q;
    }

    private static MarketQuoteVO reportBenchQuote() {
        MarketQuoteVO q = new MarketQuoteVO();
        q.setHistory(List.of(
                bar("2026-11-30", "100"),
                bar("2026-12-18", "105"),
                bar("2026-12-19", "102")));
        return q;
    }

    private static KlinePointVO bar(String date, String close) {
        double c = Double.parseDouble(close);
        return new KlinePointVO(date, c, c, c, c, 1000L, 100000d, null);
    }

    private static PaperEquitySnapshot snapshot(String date, String equity, String bench) {
        PaperEquitySnapshot s = new PaperEquitySnapshot();
        s.setId("snap-" + date);
        s.setAccountId("default");
        s.setSnapshotDate(LocalDate.parse(date));
        s.setStageStartedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        s.setCash(new BigDecimal("900"));
        s.setMarketValue(new BigDecimal(equity).subtract(new BigDecimal("900")));
        s.setEquity(new BigDecimal(equity));
        s.setBenchmarkSymbol("SH:000300");
        s.setBenchmarkClose(new BigDecimal(bench));
        return s;
    }

    private static PaperTradeFill fill(String date, int qty, String price, String fee) {
        PaperTradeFill f = new PaperTradeFill();
        f.setTradeDate(LocalDate.parse(date));
        f.setQty(qty);
        f.setFillPrice(new BigDecimal(price));
        f.setTotalFee(new BigDecimal(fee));
        return f;
    }
}
