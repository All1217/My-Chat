package com.mychat.apps.papertrade.replay;

import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.ledger.PaperFeeCalculator;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.ReplayFill;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.RunInput;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.SymbolData;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.VariantInput;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.VariantResult;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 回放引擎：均线交叉次日开盘、止盈卖出、缩量、停牌与样本拆分。 */
class PaperReplayEngineTest {

    private PaperReplayEngine engine;
    private PaperTradeProperties props;

    @BeforeEach
    void setUp() {
        props = new PaperTradeProperties();
        props.setCommissionRate(BigDecimal.ZERO);
        props.setMinCommission(BigDecimal.ZERO);
        props.setStampDutyRate(BigDecimal.ZERO);
        props.setTransferFeeRate(BigDecimal.ZERO);
        props.setSlippageBps(0);
        props.setSpreadBps(0);
        props.setMaxVolumeParticipationPct(1.0);
        engine = new PaperReplayEngine(props, new PaperFeeCalculator(props));
    }

    @Test
    void goldenCrossBuysNextOpenAndSampleSplitUsesCutoff() {
        RunInput input = input(cutoff(LocalDate.of(2026, 12, 4)), params("0.5", "0.5"));

        List<VariantResult> results = engine.run(input);

        VariantResult r = results.get(0);
        assertThat(r.fills()).hasSize(1);
        ReplayFill buy = r.fills().get(0);
        assertThat(buy.side()).isEqualTo("BUY");
        assertThat(buy.tradeDate()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(buy.qty()).isEqualTo(700);
        assertThat(buy.fillPrice()).isEqualByComparingTo("13.0000");
        assertThat(r.series().get(3).getEquity()).isEqualByComparingTo("10000");
        assertThat(r.series().get(3).getInSample()).isTrue();
        assertThat(r.series().get(4).getInSample()).isFalse();
        assertThat(r.series().get(6).getEquity()).isEqualByComparingTo("10700");
        assertThat(r.finalEquity()).isEqualByComparingTo("10700");
        // 样本内 12-01~12-05 无收益；样本外从 12-05 的 10000 到 12-07 的 10700
        assertThat(r.inSample().getTwr()).isEqualByComparingTo("0.000000");
        assertThat(r.outSample().getTwr()).isEqualByComparingTo("0.070000");
        assertThat(r.metrics().getTwr()).isEqualByComparingTo("0.070000");
    }

    @Test
    void takeProfitSellsNextOpenAndCountsRoundTrip() {
        RunInput input = input(cutoff(null), params("0.10", "0.05"));
        // 把 D6 收盘改为触发止盈的 15，D7 开盘 15.5 卖出
        List<SymbolData> symbols = List.of(new SymbolData("600519", profitBars(), 1));
        RunInput run = new RunInput(symbols, benchmarkBars(), LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 7), new BigDecimal("10000"), null, BigDecimal.ZERO,
                input.variants());

        VariantResult r = engine.run(run).get(0);

        assertThat(r.fills()).hasSize(2);
        ReplayFill sell = r.fills().get(1);
        assertThat(sell.side()).isEqualTo("SELL");
        assertThat(sell.tradeDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(sell.fillPrice()).isEqualByComparingTo("15.5000");
        assertThat(sell.exitReason()).isEqualTo("TAKE_PROFIT");
        assertThat(sell.realizedPnl()).isEqualByComparingTo("1750.0000");
        assertThat(r.roundTrips().roundTrips()).isEqualTo(1);
        assertThat(r.roundTrips().winRate()).isEqualByComparingTo("1.000000");
        assertThat(r.series().get(6).getEquity()).isEqualByComparingTo("11750");
    }

    @Test
    void stopLossSellsNextOpenWithPriority() {
        RunInput base = input(cutoff(null), params("0.5", "0.05"));
        List<KlinePointVO> bars = baseBars();
        bars.set(5, bar("2026-12-06", 13, 12, 13, 12, 1_000_000L, 1_000_000_000d));
        bars.set(6, bar("2026-12-07", 11.5, 11.5, 12, 11, 1_000_000L, 1_000_000_000d));
        RunInput run = new RunInput(List.of(new SymbolData("600519", bars, 1)), benchmarkBars(),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), new BigDecimal("10000"),
                null, BigDecimal.ZERO, base.variants());

        VariantResult r = engine.run(run).get(0);

        assertThat(r.fills()).hasSize(2);
        ReplayFill sell = r.fills().get(1);
        assertThat(sell.side()).isEqualTo("SELL");
        assertThat(sell.tradeDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(sell.exitReason()).isEqualTo("STOP_LOSS");
        assertThat(sell.realizedPnl()).isEqualByComparingTo("-1050.0000");
        assertThat(r.roundTrips().roundTrips()).isEqualTo(1);
        assertThat(r.roundTrips().winRate()).isEqualByComparingTo("0.000000");
    }

    @Test
    void volumeCapShrinksBuyToAvailableLots() {
        props.setMaxVolumeParticipationPct(0.1);
        engine = new PaperReplayEngine(props, new PaperFeeCalculator(props));
        List<KlinePointVO> bars = baseBars();
        // D5 成交额 13000、收盘 13 -> 1000 股可交易，10% = 100 股
        bars.set(4, bar("2026-12-05", 13, 13, 14, 12, 1_000_000L, 13_000d));
        RunInput input = new RunInput(List.of(new SymbolData("600519", bars, 1)), benchmarkBars(),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), new BigDecimal("10000"),
                null, BigDecimal.ZERO, List.of(new VariantInput("A", params("0.5", "0.5"))));

        VariantResult r = engine.run(input).get(0);

        assertThat(r.fills()).hasSize(1);
        assertThat(r.fills().get(0).qty()).isEqualTo(100);
    }

    @Test
    void suspendedExecutionBarDropsPendingBuy() {
        List<KlinePointVO> bars = baseBars();
        bars.set(4, bar("2026-12-05", 13, 13, 13, 13, 0L, 0d));
        RunInput input = new RunInput(List.of(new SymbolData("600519", bars, 1)), benchmarkBars(),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), new BigDecimal("10000"),
                null, BigDecimal.ZERO, List.of(new VariantInput("A", params("0.5", "0.5"))));

        VariantResult r = engine.run(input).get(0);

        assertThat(r.fills()).isEmpty();
        assertThat(r.finalEquity()).isEqualByComparingTo("10000");
    }

    @Test
    void missingBenchmarkOrInvalidParamsRejected() {
        RunInput noBench = new RunInput(List.of(new SymbolData("600519", baseBars(), 1)), List.of(),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), new BigDecimal("10000"),
                null, BigDecimal.ZERO, List.of(new VariantInput("A", params("0.5", "0.5"))));
        assertThatThrownBy(() -> engine.run(noBench))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("基准行情");
        PaperReplayParams bad = params("0.5", "0.5");
        bad.setLongMa(2);
        assertThatThrownBy(bad::validate).isInstanceOf(IllegalArgumentException.class);
    }

    private RunInput input(LocalDate cutoff, PaperReplayParams params) {
        return new RunInput(List.of(new SymbolData("600519", baseBars(), 1)), benchmarkBars(),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), new BigDecimal("10000"),
                cutoff, BigDecimal.ZERO, List.of(new VariantInput("A", params)));
    }

    private static PaperReplayParams params(String takeProfit, String stopLoss) {
        PaperReplayParams p = new PaperReplayParams();
        p.setShortMa(2);
        p.setLongMa(3);
        p.setMaxPositions(1);
        p.setPositionPct(BigDecimal.ONE);
        p.setTakeProfitPct(new BigDecimal(takeProfit));
        p.setStopLossPct(new BigDecimal(stopLoss));
        p.setMaxHoldBars(10);
        p.setCooldownBars(0);
        return p;
    }

    private static LocalDate cutoff(LocalDate d) {
        return d;
    }

    private static List<KlinePointVO> baseBars() {
        List<KlinePointVO> bars = new ArrayList<>();
        bars.add(bar("2026-12-01", 10, 10, 10, 10, 1_000_000L, 1_000_000_000d));
        bars.add(bar("2026-12-02", 9, 9, 9, 9, 1_000_000L, 1_000_000_000d));
        bars.add(bar("2026-12-03", 8, 8, 8, 8, 1_000_000L, 1_000_000_000d));
        bars.add(bar("2026-12-04", 12, 12, 12, 11, 1_000_000L, 1_000_000_000d));
        bars.add(bar("2026-12-05", 13, 13, 14, 12, 1_000_000L, 1_000_000_000d));
        bars.add(bar("2026-12-06", 14, 14, 14, 13, 1_000_000L, 1_000_000_000d));
        bars.add(bar("2026-12-07", 14, 14, 14, 13, 1_000_000L, 1_000_000_000d));
        return bars;
    }

    private static List<KlinePointVO> profitBars() {
        List<KlinePointVO> bars = baseBars();
        bars.set(5, bar("2026-12-06", 14, 15, 15, 14, 1_000_000L, 1_000_000_000d));
        bars.set(6, bar("2026-12-07", 15.5, 15.5, 16, 15, 1_000_000L, 1_000_000_000d));
        return bars;
    }

    private static List<KlinePointVO> benchmarkBars() {
        List<KlinePointVO> bars = new ArrayList<>();
        String[] dates = {"2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04",
                "2026-12-05", "2026-12-06", "2026-12-07"};
        for (String d : dates) {
            bars.add(bar(d, 100, 100, 100, 100, 1_000_000L, 1_000_000_000d));
        }
        return bars;
    }

    private static KlinePointVO bar(String date, double open, double close, double high, double low,
                                    long volume, double amount) {
        return new KlinePointVO(date, open, close, high, low, volume, amount, null);
    }
}
