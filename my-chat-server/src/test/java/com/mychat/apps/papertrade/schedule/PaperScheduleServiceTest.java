package com.mychat.apps.papertrade.schedule;

import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.schedule.entity.dto.PaperScheduleRequest;
import com.mychat.apps.papertrade.schedule.entity.po.PaperScheduleSettings;
import com.mychat.apps.papertrade.schedule.mapper.PaperScheduleSettingsMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 低点分析定时开关与 cron 校验。 */
class PaperScheduleServiceTest {

    /** 保存 analysisEnabled / analysisCron 并校验 cron。 */
    @Test
    void shouldUpdateAnalysisSchedule() {
        PaperScheduleSettingsMapper mapper = mock(PaperScheduleSettingsMapper.class);
        PaperScheduleSettings row = new PaperScheduleSettings();
        row.setId(PaperScheduleSettings.DEFAULT_ID);
        row.setAnalysisEnabled(true);
        row.setAnalysisCron(PaperScheduleService.DEFAULT_ANALYSIS_CRON);
        when(mapper.selectById(PaperScheduleSettings.DEFAULT_ID)).thenReturn(row);
        PaperScheduleService service = new PaperScheduleService(mapper, new PaperTradeProperties());

        PaperScheduleRequest request = new PaperScheduleRequest();
        request.setAnalysisEnabled(false);
        request.setAnalysisCron("0 0 8 * * MON-FRI");
        service.update(request);

        assertThat(row.getAnalysisEnabled()).isFalse();
        assertThat(row.getAnalysisCron()).isEqualTo("0 0 8 * * MON-FRI");
        verify(mapper).updateById(row);
    }

    /** 非法 cron 拒绝保存。 */
    @Test
    void shouldRejectInvalidAnalysisCron() {
        PaperScheduleSettingsMapper mapper = mock(PaperScheduleSettingsMapper.class);
        when(mapper.selectById(PaperScheduleSettings.DEFAULT_ID)).thenReturn(new PaperScheduleSettings());
        PaperScheduleService service = new PaperScheduleService(mapper, new PaperTradeProperties());
        PaperScheduleRequest request = new PaperScheduleRequest();
        request.setAnalysisCron("bad-cron");

        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无效的 cron");
    }

    /** 触发层数 2–4 可保存，非法值拒绝；观察摘要开关独立保存。 */
    @Test
    void shouldUpdateAnalysisMinScoreAndWatchEmailFlag() {
        PaperScheduleSettingsMapper mapper = mock(PaperScheduleSettingsMapper.class);
        PaperScheduleSettings row = new PaperScheduleSettings();
        row.setId(PaperScheduleSettings.DEFAULT_ID);
        when(mapper.selectById(PaperScheduleSettings.DEFAULT_ID)).thenReturn(row);
        PaperScheduleService service = new PaperScheduleService(mapper, new PaperTradeProperties());

        PaperScheduleRequest request = new PaperScheduleRequest();
        request.setAnalysisMinScore(2);
        request.setAnalysisWatchEmailEnabled(false);
        service.update(request);
        assertThat(row.getAnalysisMinScore()).isEqualTo(2);
        assertThat(row.getAnalysisWatchEmailEnabled()).isFalse();

        PaperScheduleRequest bad = new PaperScheduleRequest();
        bad.setAnalysisMinScore(1);
        assertThatThrownBy(() -> service.update(bad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2–4");
    }
}
