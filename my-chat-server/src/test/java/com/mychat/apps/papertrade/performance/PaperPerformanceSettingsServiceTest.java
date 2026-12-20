package com.mychat.apps.papertrade.performance;

import com.mychat.apps.papertrade.performance.entity.dto.PaperPerformanceSettingsRequest;
import com.mychat.apps.papertrade.performance.entity.po.PaperPerformanceSettings;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceSettingsVO;
import com.mychat.apps.papertrade.performance.mapper.PaperPerformanceSettingsMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 业绩设置：默认值、校验与清空样本切线。 */
class PaperPerformanceSettingsServiceTest {

    private PaperPerformanceSettingsMapper mapper;
    private PaperPerformanceSettingsService service;

    @BeforeEach
    void setUp() {
        mapper = mock(PaperPerformanceSettingsMapper.class);
        service = new PaperPerformanceSettingsService(mapper);
    }

    @Test
    void requireSettingsCreatesDefaultRowWhenMissing() {
        when(mapper.selectById("default")).thenReturn(null);

        PaperPerformanceSettings row = service.requireSettings();

        assertThat(row.getBenchmarkSymbol()).isEqualTo("SH:000300");
        assertThat(row.getRiskFreeRate()).isEqualByComparingTo("0.02");
        ArgumentCaptor<PaperPerformanceSettings> captor = ArgumentCaptor.forClass(PaperPerformanceSettings.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getAccountId()).isEqualTo("default");
    }

    @Test
    void updateSavesBenchmarkCutoffAndRiskFree() {
        when(mapper.selectById("default")).thenReturn(existing());
        PaperPerformanceSettingsRequest req = new PaperPerformanceSettingsRequest();
        req.setBenchmarkSymbol(" 510300 ");
        req.setSampleCutoffDate(LocalDate.of(2026, 12, 1));
        req.setRiskFreeRate(new BigDecimal("0.025"));

        PaperPerformanceSettingsVO vo = service.update(req);

        assertThat(vo.getBenchmarkSymbol()).isEqualTo("510300");
        assertThat(vo.getSampleCutoffDate()).isEqualTo("2026-12-01");
        assertThat(vo.getRiskFreeRate()).isEqualByComparingTo("0.025");
        verify(mapper).updateById(any(PaperPerformanceSettings.class));
    }

    @Test
    void updateAllowsClearingCutoff() {
        PaperPerformanceSettings row = existing();
        row.setSampleCutoffDate(LocalDate.of(2026, 12, 1));
        when(mapper.selectById("default")).thenReturn(row);
        PaperPerformanceSettingsRequest req = new PaperPerformanceSettingsRequest();
        req.setBenchmarkSymbol("SH:000300");
        req.setSampleCutoffDate(null);

        PaperPerformanceSettingsVO vo = service.update(req);

        assertThat(vo.getSampleCutoffDate()).isNull();
    }

    @Test
    void invalidBenchmarkOrRiskFreeRejected() {
        when(mapper.selectById("default")).thenReturn(existing());
        PaperPerformanceSettingsRequest badSymbol = new PaperPerformanceSettingsRequest();
        badSymbol.setBenchmarkSymbol("not a symbol!!");
        assertThatThrownBy(() -> service.update(badSymbol))
                .isInstanceOf(IllegalArgumentException.class);
        PaperPerformanceSettingsRequest badRate = new PaperPerformanceSettingsRequest();
        badRate.setBenchmarkSymbol("SH:000300");
        badRate.setRiskFreeRate(new BigDecimal("1.5"));
        assertThatThrownBy(() -> service.update(badRate))
                .isInstanceOf(IllegalArgumentException.class);
        PaperPerformanceSettingsRequest usBenchmark = new PaperPerformanceSettingsRequest();
        usBenchmark.setBenchmarkSymbol("AAPL");
        assertThatThrownBy(() -> service.update(usBenchmark))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A 股");
    }

    private static PaperPerformanceSettings existing() {
        PaperPerformanceSettings s = new PaperPerformanceSettings();
        s.setAccountId("default");
        s.setBenchmarkSymbol("SH:000300");
        s.setRiskFreeRate(new BigDecimal("0.02"));
        return s;
    }
}
