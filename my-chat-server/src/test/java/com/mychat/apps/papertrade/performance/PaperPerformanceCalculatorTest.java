package com.mychat.apps.papertrade.performance;

import com.mychat.apps.papertrade.performance.PaperPerformanceCalculator.FillContribution;
import com.mychat.apps.papertrade.performance.PaperPerformanceCalculator.Point;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** 业绩指标口径：TWR、基准、回撤、波动/夏普、换手/成本。 */
class PaperPerformanceCalculatorTest {

    private static final LocalDate D1 = LocalDate.of(2026, 12, 18);
    private static final LocalDate D2 = LocalDate.of(2026, 12, 19);

    @Test
    void twrBenchmarkExcessAndDrawdown() {
        List<Point> points = List.of(
                new Point(D1, bd("1100"), bd("105")),
                new Point(D2, bd("990"), bd("102")));

        PerformanceMetricsVO m = PaperPerformanceCalculator.calculate(
                bd("1000"), bd("100"), points, List.of(), bd("0"));

        assertThat(m.getTwr()).isEqualByComparingTo("-0.010000");
        assertThat(m.getBenchmarkReturn()).isEqualByComparingTo("0.020000");
        assertThat(m.getExcessReturn()).isEqualByComparingTo("-0.030000");
        assertThat(m.getMaxDrawdown()).isEqualByComparingTo("0.100000");
        assertThat(m.getSnapshotCount()).isEqualTo(2);
        assertThat(m.getTotalFee()).isEqualByComparingTo("0");
    }

    @Test
    void volatilityAndSharpeUseAnnualizedSampleStd() {
        List<Point> points = List.of(
                new Point(D1, bd("101"), bd("100")),
                new Point(D2, bd("103.02"), bd("100")));

        PerformanceMetricsVO m = PaperPerformanceCalculator.calculate(
                bd("100"), bd("100"), points, List.of(), bd("0"));

        // returns [0.01, 0.02], std = 0.0070710678
        assertThat(m.getVolatility().doubleValue()).isCloseTo(0.1122497, within(1e-5));
        assertThat(m.getSharpe().doubleValue()).isCloseTo(33.6749, within(1e-2));
    }

    @Test
    void insufficientReturnsOrZeroStdReturnNull() {
        PerformanceMetricsVO one = PaperPerformanceCalculator.calculate(
                bd("100"), bd("100"), List.of(new Point(D1, bd("101"), bd("100"))), List.of(), bd("0"));
        assertThat(one.getTwr()).isEqualByComparingTo("0.010000");
        assertThat(one.getVolatility()).isNull();
        assertThat(one.getSharpe()).isNull();

        PerformanceMetricsVO zeroStd = PaperPerformanceCalculator.calculate(
                bd("100"), bd("100"),
                List.of(new Point(D1, bd("101"), bd("100")), new Point(D2, bd("102.01"), bd("100"))),
                List.of(), bd("0"));
        assertThat(zeroStd.getVolatility()).isEqualByComparingTo("0.000000");
        assertThat(zeroStd.getSharpe()).isNull();
    }

    @Test
    void turnoverAndCostUseAverageEquity() {
        List<Point> points = List.of(
                new Point(D1, bd("1100"), bd("100")),
                new Point(D2, bd("990"), bd("100")));
        List<FillContribution> fills = List.of(new FillContribution(D1, bd("500"), bd("5")));

        PerformanceMetricsVO m = PaperPerformanceCalculator.calculate(
                bd("1000"), bd("100"), points, fills, bd("0"));

        // avg equity = (1000+1100+990)/3 = 1030
        assertThat(m.getTurnoverRate()).isEqualByComparingTo("0.485437");
        assertThat(m.getCostRatio()).isEqualByComparingTo("0.004854");
        assertThat(m.getTotalTradedNotional()).isEqualByComparingTo("500.0000");
        assertThat(m.getTotalFee()).isEqualByComparingTo("5.0000");
    }

    @Test
    void noPointsReturnsNullAndBenchmarkMissingStaysNull() {
        assertThat(PaperPerformanceCalculator.calculate(
                bd("1000"), bd("100"), List.of(), List.of(), bd("0"))).isNull();
        PerformanceMetricsVO m = PaperPerformanceCalculator.calculate(
                bd("1000"), null, List.of(new Point(D1, bd("1010"), null)), List.of(), bd("0"));
        assertThat(m.getTwr()).isEqualByComparingTo("0.010000");
        assertThat(m.getBenchmarkReturn()).isNull();
        assertThat(m.getExcessReturn()).isNull();
    }

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }
}
