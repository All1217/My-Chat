package com.mychat.apps.papertrade.risk;

import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.performance.PaperPerformanceService;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceReportVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.risk.entity.po.PaperStageSummary;
import com.mychat.apps.papertrade.risk.mapper.PaperStageSummaryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 阶段总结写入业绩指标与样本拆分。 */
class PaperStageServiceTest {

    private PaperTradeService tradeService;
    private PaperOrderMapper orderMapper;
    private PaperStageSummaryMapper summaryMapper;
    private PaperPerformanceService performanceService;
    private PaperStageService service;

    @BeforeEach
    void setUp() {
        tradeService = mock(PaperTradeService.class);
        orderMapper = mock(PaperOrderMapper.class);
        summaryMapper = mock(PaperStageSummaryMapper.class);
        performanceService = mock(PaperPerformanceService.class);
        service = new PaperStageService(tradeService, orderMapper, summaryMapper, performanceService);
    }

    @Test
    void insertSummaryPersistsPerformanceAndSampleMetrics() {
        PaperAccount account = new PaperAccount();
        account.setId("default");
        account.setInitialCash(new BigDecimal("10000"));
        account.setCash(new BigDecimal("5000"));
        account.setMaxDrawdown(new BigDecimal("0.08"));
        account.setStageStartedAt(LocalDateTime.of(2026, 11, 1, 10, 0));
        when(tradeService.requireAccount()).thenReturn(account);
        when(orderMapper.selectList(any())).thenReturn(List.of());
        when(summaryMapper.selectOne(any())).thenReturn(null);
        when(performanceService.report()).thenReturn(report());

        PaperStageSummary row = service.insertSummary(new BigDecimal("10500"), null);

        verify(performanceService).refreshSnapshotForEvaluation();
        ArgumentCaptor<PaperStageSummary> captor = ArgumentCaptor.forClass(PaperStageSummary.class);
        verify(summaryMapper).insert(captor.capture());
        PaperStageSummary saved = captor.getValue();
        assertThat(saved.getTwr()).isEqualByComparingTo("0.050000");
        assertThat(saved.getBenchmarkSymbol()).isEqualTo("SH:000300");
        assertThat(saved.getBenchmarkReturn()).isEqualByComparingTo("0.020000");
        assertThat(saved.getExcessReturn()).isEqualByComparingTo("0.030000");
        assertThat(saved.getSharpe()).isEqualByComparingTo("1.200000");
        assertThat(saved.getMaxDrawdown()).isEqualByComparingTo("0.040000");
        assertThat(saved.getTurnoverRate()).isEqualByComparingTo("0.500000");
        assertThat(saved.getCostRatio()).isEqualByComparingTo("0.010000");
        assertThat(saved.getSnapshotCount()).isEqualTo(3);
        assertThat(saved.getSampleCutoffDate()).hasToString("2026-12-01");
        assertThat(saved.getInSampleTwr()).isEqualByComparingTo("0.040000");
        assertThat(saved.getOutSampleTwr()).isEqualByComparingTo("0.010000");
        assertThat(saved.getOutSampleSharpe()).isEqualByComparingTo("0.500000");
        assertThat(saved.getSummaryText()).contains("TWR 5.00%", "样本切线 2026-12-01", "样本外 1.00%");
    }

    private static PaperPerformanceReportVO report() {
        PaperPerformanceReportVO r = new PaperPerformanceReportVO();
        r.setBenchmarkSymbol("SH:000300");
        r.setSampleCutoffDate("2026-12-01");
        r.setSnapshotCount(3);
        r.setMetrics(metrics("0.050000", "0.020000", "0.030000", "1.200000", "0.040000"));
        r.setInSample(metrics("0.040000", "0.010000", "0.030000", "1.000000", "0.020000"));
        r.setOutSample(metrics("0.010000", "0.009000", "0.001000", "0.500000", "0.010000"));
        return r;
    }

    private static PerformanceMetricsVO metrics(String twr, String bench, String excess,
                                                String sharpe, String mdd) {
        PerformanceMetricsVO m = new PerformanceMetricsVO();
        m.setTwr(new BigDecimal(twr));
        m.setBenchmarkReturn(new BigDecimal(bench));
        m.setExcessReturn(new BigDecimal(excess));
        m.setSharpe(new BigDecimal(sharpe));
        m.setVolatility(new BigDecimal("0.100000"));
        m.setMaxDrawdown(new BigDecimal(mdd));
        m.setTurnoverRate(new BigDecimal("0.500000"));
        m.setCostRatio(new BigDecimal("0.010000"));
        m.setTotalFee(new BigDecimal("12.5000"));
        m.setTotalTradedNotional(new BigDecimal("5000.0000"));
        return m;
    }
}
