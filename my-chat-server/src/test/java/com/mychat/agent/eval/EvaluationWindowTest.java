package com.mychat.agent.eval;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 统一统计窗口：上海自然日、7/30 归一、边界与日期列表。 */
class EvaluationWindowTest {

    /** 7 天窗口含今天共 7 个自然日，起点为 00:00，终点为 now。 */
    @Test
    void shouldBuildSevenDayNaturalWindow() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 21, 10, 30);

        EvaluationWindow window = EvaluationWindow.of(7, now);

        assertThat(window.days()).isEqualTo(7);
        assertThat(window.startDate()).isEqualTo(LocalDate.of(2026, 12, 15));
        assertThat(window.endDate()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(window.from()).isEqualTo(LocalDateTime.of(2026, 12, 15, 0, 0));
        assertThat(window.to()).isEqualTo(now);
        assertThat(window.dates()).hasSize(7)
                .startsWith(LocalDate.of(2026, 12, 15))
                .endsWith(LocalDate.of(2026, 12, 21));
    }

    /** 30 天窗口与归一：仅 30 保留，其余回落 7。 */
    @Test
    void shouldNormalizeDaysToSevenOrThirty() {
        assertThat(EvaluationWindow.normalizeDays(30)).isEqualTo(30);
        assertThat(EvaluationWindow.normalizeDays(7)).isEqualTo(7);
        assertThat(EvaluationWindow.normalizeDays(0)).isEqualTo(7);
        assertThat(EvaluationWindow.normalizeDays(14)).isEqualTo(7);
        assertThat(EvaluationWindow.of(30, LocalDateTime.of(2026, 12, 21, 0, 0)).dates())
                .hasSize(30);
    }

    /** 窗口包含边界，不包含窗口前与未来时间。 */
    @Test
    void shouldContainBoundariesOnly() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 21, 10, 30);
        EvaluationWindow window = EvaluationWindow.of(7, now);

        assertThat(window.contains(LocalDateTime.of(2026, 12, 15, 0, 0))).isTrue();
        assertThat(window.contains(now)).isTrue();
        assertThat(window.contains(LocalDateTime.of(2026, 12, 14, 23, 59, 59))).isFalse();
        assertThat(window.contains(now.plusSeconds(1))).isFalse();
        assertThat(window.contains(null)).isFalse();
    }

    /** 按上海时区取自然日。 */
    @Test
    void shouldMapInstantToShanghaiDate() {
        EvaluationWindow window = EvaluationWindow.of(7, LocalDateTime.of(2026, 12, 21, 10, 0));

        assertThat(window.dateOf(LocalDateTime.of(2026, 12, 21, 0, 5)))
                .isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(window.dateOf(null)).isNull();
    }
}
