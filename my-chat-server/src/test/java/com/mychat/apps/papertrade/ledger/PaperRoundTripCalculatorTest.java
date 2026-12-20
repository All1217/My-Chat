package com.mychat.apps.papertrade.ledger;

import com.mychat.apps.papertrade.ledger.PaperRoundTripCalculator.Fill;
import com.mychat.apps.papertrade.ledger.PaperRoundTripCalculator.Summary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** FIFO 回合统计：费用、部分卖出、多批次与空值边界。 */
class PaperRoundTripCalculatorTest {

    private static final LocalDate D1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate D2 = LocalDate.of(2026, 12, 2);
    private static final LocalDate D3 = LocalDate.of(2026, 12, 3);

    @Test
    void singleRoundTripIncludesBuyAndSellFees() {
        Summary s = PaperRoundTripCalculator.calculate(List.of(
                new Fill(D1, "600519", "BUY", 100, bd("10"), bd("5"), null),
                new Fill(D2, "600519", "SELL", 100, bd("11"), bd("5"), "TAKE_PROFIT")));

        assertThat(s.roundTrips()).isEqualTo(1);
        assertThat(s.details().get(0).pnl()).isEqualByComparingTo("90.0000");
        assertThat(s.winRate()).isEqualByComparingTo("1.000000");
        assertThat(s.payoffRatio()).isNull();
        assertThat(s.avgHoldDays()).isEqualByComparingTo("1.00");
    }

    @Test
    void partialSellsAndMultipleBuyLotsUseFifo() {
        Summary s = PaperRoundTripCalculator.calculate(List.of(
                new Fill(D1, "600519", "BUY", 100, bd("10"), bd("5"), null),
                new Fill(D2, "600519", "BUY", 100, bd("12"), bd("5"), null),
                new Fill(D2, "600519", "SELL", 150, bd("13"), bd("6"), "MA_DEATH_CROSS"),
                new Fill(D3, "600519", "SELL", 50, bd("8"), bd("5"), "STOP_LOSS")));

        assertThat(s.roundTrips()).isEqualTo(2);
        // 卖1：100 股成本 1005 + 50 股成本 (1205/100*50)=602.5；卖出净额 1950-6=1944；pnl=336.5
        assertThat(s.details().get(0).qty()).isEqualTo(150);
        assertThat(s.details().get(0).pnl()).isEqualByComparingTo("336.5000");
        // 卖2：剩余 50 股成本 602.5；卖出净额 400-5=395；pnl=-207.5
        assertThat(s.details().get(1).pnl()).isEqualByComparingTo("-207.5000");
        assertThat(s.winRate()).isEqualByComparingTo("0.500000");
        assertThat(s.payoffRatio()).isEqualByComparingTo("1.621687");
    }

    @Test
    void emptySellAndZeroPnlBoundaries() {
        Summary none = PaperRoundTripCalculator.calculate(List.of(
                new Fill(D1, "600519", "BUY", 100, bd("10"), bd("5"), null)));
        assertThat(none.roundTrips()).isZero();
        assertThat(none.winRate()).isNull();
        assertThat(none.payoffRatio()).isNull();
        assertThat(none.avgHoldDays()).isNull();

        Summary flat = PaperRoundTripCalculator.calculate(List.of(
                new Fill(D1, "600519", "BUY", 100, bd("10"), bd("0"), null),
                new Fill(D2, "600519", "SELL", 100, bd("10"), bd("0"), "MAX_HOLD")));
        assertThat(flat.roundTrips()).isEqualTo(1);
        assertThat(flat.winRate()).isEqualByComparingTo("0.000000");
        assertThat(flat.payoffRatio()).isNull();
    }

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }
}
