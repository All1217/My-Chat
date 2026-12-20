package com.mychat.apps.papertrade.replay;

import com.mychat.apps.market.EtfPremiumClient;
import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.ledger.PaperFeeCalculator;
import com.mychat.apps.papertrade.ledger.PaperRoundTripCalculator;
import com.mychat.apps.papertrade.ledger.PaperTradePricing;
import com.mychat.apps.papertrade.performance.PaperPerformanceCalculator;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformancePointVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayParams;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 确定性历史回放引擎：日 K + 均线交叉 + 次日开盘执行，复用 P1a 成交/费用模型。
 */
@Component
@RequiredArgsConstructor
public class PaperReplayEngine {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal EPS = new BigDecimal("0.00000001");

    private final PaperTradeProperties properties;
    private final PaperFeeCalculator feeCalculator;

    /** 单个标的行情。 */
    public record SymbolData(String symbol, List<KlinePointVO> bars, int volumeMultiplier) {
    }

    /** 单组参数输入。 */
    public record VariantInput(String label, PaperReplayParams params) {
    }

    /** 一次回放输入；bars 需包含开始日前用于均线预热的历史。 */
    public record RunInput(List<SymbolData> symbols, List<KlinePointVO> benchmarkBars,
                           LocalDate startDate, LocalDate endDate, BigDecimal initialCash,
                           LocalDate sampleCutoffDate, BigDecimal riskFreeRate,
                           List<VariantInput> variants) {
    }

    /** 回放成交。 */
    public record ReplayFill(LocalDate tradeDate, String side, String symbol, int qty,
                             BigDecimal openPrice, BigDecimal fillPrice, BigDecimal commission,
                             BigDecimal stampDuty, BigDecimal transferFee, BigDecimal totalFee,
                             BigDecimal realizedPnl, String exitReason) {
    }

    /** 回放日终快照。 */
    public record ReplaySnapshot(LocalDate tradeDate, BigDecimal cash, BigDecimal marketValue,
                                 BigDecimal equity, BigDecimal benchmarkClose) {
    }

    /** 单组参数回放结果。 */
    public record VariantResult(String label, PaperReplayParams params, List<ReplayFill> fills,
                                List<ReplaySnapshot> snapshots,
                                List<PaperPerformancePointVO> series,
                                PerformanceMetricsVO metrics, PerformanceMetricsVO inSample,
                                PerformanceMetricsVO outSample,
                                PaperRoundTripCalculator.Summary roundTrips,
                                BigDecimal finalEquity) {
    }

    /** 运行全部参数组。 */
    public List<VariantResult> run(RunInput input) {
        MarketData data = prepare(input);
        List<VariantResult> out = new ArrayList<>();
        for (VariantInput v : input.variants()) {
            v.params().validate();
            out.add(new Simulation(input, data, v).run());
        }
        return out;
    }

    /** 预处理行情、交易日历与基准基础价。 */
    private MarketData prepare(RunInput input) {
        if (input.startDate() == null || input.endDate() == null
                || input.startDate().isAfter(input.endDate())) {
            throw new IllegalArgumentException("回放开始日期不能晚于结束日期");
        }
        Map<String, SymbolBars> symbols = new LinkedHashMap<>();
        TreeSet<LocalDate> calendar = new TreeSet<>();
        for (SymbolData sd : input.symbols()) {
            TreeMap<LocalDate, KlinePointVO> map = new TreeMap<>();
            if (sd.bars() != null) {
                for (KlinePointVO bar : sd.bars()) {
                    LocalDate d = parseDate(bar);
                    if (d == null || d.isAfter(input.endDate())) {
                        continue;
                    }
                    map.put(d, bar);
                    if (!d.isBefore(input.startDate())) {
                        calendar.add(d);
                    }
                }
            }
            if (map.isEmpty()) {
                throw new IllegalArgumentException("标的在回放区间内没有有效日 K: " + sd.symbol());
            }
            symbols.put(sd.symbol(), new SymbolBars(sd.symbol(), sd.volumeMultiplier(), map,
                    new ArrayList<>(map.values()), indexMap(map)));
        }
        TreeMap<LocalDate, BigDecimal> bench = new TreeMap<>();
        if (input.benchmarkBars() != null) {
            for (KlinePointVO bar : input.benchmarkBars()) {
                LocalDate d = parseDate(bar);
                if (d == null || d.isAfter(input.endDate()) || bar.getClose() == null
                        || bar.getClose() <= 0) {
                    continue;
                }
                bench.put(d, BigDecimal.valueOf(bar.getClose()));
                if (!d.isBefore(input.startDate())) {
                    calendar.add(d);
                }
            }
        }
        if (bench.isEmpty()) {
            throw new IllegalArgumentException("基准行情不可用，无法回放");
        }
        if (calendar.isEmpty()) {
            throw new IllegalArgumentException("回放区间内没有有效交易日行情");
        }
        BigDecimal baseBenchmark = closeOnOrBefore(bench, input.startDate());
        if (baseBenchmark == null) {
            baseBenchmark = bench.firstEntry().getValue();
        }
        return new MarketData(symbols, bench, new ArrayList<>(calendar), baseBenchmark);
    }

    private static Map<LocalDate, Integer> indexMap(TreeMap<LocalDate, KlinePointVO> map) {
        Map<LocalDate, Integer> idx = new HashMap<>();
        int i = 0;
        for (LocalDate d : map.keySet()) {
            idx.put(d, i++);
        }
        return idx;
    }

    private static LocalDate parseDate(KlinePointVO bar) {
        if (bar == null || bar.getDate() == null || bar.getDate().isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(bar.getDate().trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static BigDecimal closeOnOrBefore(TreeMap<LocalDate, BigDecimal> map, LocalDate date) {
        if (map == null || map.isEmpty() || date == null) {
            return null;
        }
        Map.Entry<LocalDate, BigDecimal> e = map.floorEntry(date);
        return e == null ? null : e.getValue();
    }

    /** 预处理后的行情数据。 */
    private record MarketData(Map<String, SymbolBars> symbols,
                              TreeMap<LocalDate, BigDecimal> benchmark,
                              List<LocalDate> calendar, BigDecimal baseBenchmark) {
    }

    private record SymbolBars(String symbol, int volumeMultiplier,
                              TreeMap<LocalDate, KlinePointVO> byDate,
                              List<KlinePointVO> bars, Map<LocalDate, Integer> indexByDate) {
    }

    /** 单组参数模拟器。 */
    private final class Simulation {
        private final RunInput input;
        private final MarketData data;
        private final VariantInput variantInput;
        private final PaperReplayParams params;
        private final BigDecimal initialCash;
        private final Map<String, Position> positions = new LinkedHashMap<>();
        private final Map<String, Pending> pending = new LinkedHashMap<>();
        private final Map<String, Integer> cooldownUntil = new HashMap<>();
        private final Map<String, BigDecimal> lastClose = new HashMap<>();
        private final List<ReplayFill> fills = new ArrayList<>();
        private final List<ReplaySnapshot> snapshots = new ArrayList<>();
        private final List<PaperPerformancePointVO> series = new ArrayList<>();
        private final Map<String, ResolvedSymbol> resolved = new HashMap<>();
        private final Map<String, Boolean> etf = new HashMap<>();
        private BigDecimal cash;

        private Simulation(RunInput input, MarketData data, VariantInput variantInput) {
            this.input = input;
            this.data = data;
            this.variantInput = variantInput;
            this.params = variantInput.params();
            this.initialCash = input.initialCash().setScale(4, RoundingMode.HALF_UP);
            this.cash = initialCash;
        }

        private VariantResult run() {
            List<LocalDate> cal = data.calendar();
            for (int i = 0; i < cal.size(); i++) {
                LocalDate date = cal.get(i);
                executeOpen(date, i);
                closeAndSignal(date, i);
            }
            return buildResult();
        }

        /** 开盘执行昨日收盘挂单：先卖后买、按代码升序。 */
        private void executeOpen(LocalDate date, int index) {
            BigDecimal dayStartEquity = equityAtLastClose();
            List<String> sellSymbols = new ArrayList<>();
            List<String> buySymbols = new ArrayList<>();
            for (Map.Entry<String, Pending> e : pending.entrySet()) {
                if ("SELL".equals(e.getValue().side())) {
                    sellSymbols.add(e.getKey());
                } else {
                    buySymbols.add(e.getKey());
                }
            }
            sellSymbols.sort(String::compareTo);
            buySymbols.sort(String::compareTo);
            for (String symbol : sellSymbols) {
                executeSell(symbol, date, index);
            }
            for (String symbol : buySymbols) {
                executeBuy(symbol, date, index, dayStartEquity);
            }
        }

        private void executeSell(String symbol, LocalDate date, int index) {
            Pending p = pending.get(symbol);
            Position pos = positions.get(symbol);
            if (p == null || pos == null) {
                pending.remove(symbol);
                return;
            }
            SymbolBars sb = data.symbols().get(symbol);
            KlinePointVO bar = sb.byDate().get(date);
            if (bar == null) {
                return;
            }
            if (!tradableBar(bar)) {
                pending.remove(symbol);
                return;
            }
            if (!date.isAfter(pos.buyDate)) {
                return;
            }
            BigDecimal fillPrice = fillPrice(bar, "SELL");
            if (fillPrice == null) {
                pending.remove(symbol);
                return;
            }
            int fillQty = PaperTradePricing.maxFillQty(
                    PaperTradePricing.tradableShares(bar, sb.volumeMultiplier()),
                    properties.getMaxVolumeParticipationPct(), pos.qty, "SELL", true);
            if (fillQty <= 0) {
                pending.remove(symbol);
                return;
            }
            BigDecimal notional = fillPrice.multiply(BigDecimal.valueOf(fillQty))
                    .setScale(4, RoundingMode.HALF_UP);
            ResolvedSymbol rs = resolved(symbol);
            PaperFeeCalculator.FeeBreakdown fee = feeCalculator.calculate("SELL", rs, notional, isEtf(symbol));
            BigDecimal realized = fillPrice.subtract(pos.avgCost).multiply(BigDecimal.valueOf(fillQty))
                    .subtract(fee.total()).setScale(4, RoundingMode.HALF_UP);
            cash = cash.add(notional).subtract(fee.total()).setScale(4, RoundingMode.HALF_UP);
            pos.qty -= fillQty;
            boolean partial = pos.qty > 0;
            if (!partial) {
                positions.remove(symbol);
            }
            fills.add(new ReplayFill(date, "SELL", symbol, fillQty,
                    BigDecimal.valueOf(bar.getOpen()).setScale(4, RoundingMode.HALF_UP), fillPrice,
                    fee.commission(), fee.stampDuty(), fee.transferFee(), fee.total(), realized, p.reason()));
            if (partial) {
                // 成交量上限导致部分卖出时，剩余仓位下一有效交易日继续卖出
                pending.put(symbol, new Pending("SELL", p.reason()));
            } else {
                pending.remove(symbol);
            }
            cooldownUntil.put(symbol, index + params.getCooldownBars());
        }

        private void executeBuy(String symbol, LocalDate date, int index, BigDecimal dayStartEquity) {
            Pending p = pending.get(symbol);
            if (p == null) {
                return;
            }
            if (positions.containsKey(symbol) || positions.size() >= params.getMaxPositions()) {
                pending.remove(symbol);
                return;
            }
            if (index < cooldownUntil.getOrDefault(symbol, -1)) {
                pending.remove(symbol);
                return;
            }
            SymbolBars sb = data.symbols().get(symbol);
            KlinePointVO bar = sb.byDate().get(date);
            if (bar == null) {
                return;
            }
            if (!tradableBar(bar)) {
                pending.remove(symbol);
                return;
            }
            BigDecimal fillPrice = fillPrice(bar, "BUY");
            if (fillPrice == null) {
                pending.remove(symbol);
                return;
            }
            BigDecimal budget = dayStartEquity.multiply(params.getPositionPct()).min(cash);
            long wantedLong = budget.divide(fillPrice, 0, RoundingMode.DOWN)
                    .min(BigDecimal.valueOf(100_000_000L)).longValue();
            int wanted = (int) ((wantedLong / 100) * 100);
            if (wanted < 100) {
                pending.remove(symbol);
                return;
            }
            int fillQty = PaperTradePricing.maxFillQty(
                    PaperTradePricing.tradableShares(bar, sb.volumeMultiplier()),
                    properties.getMaxVolumeParticipationPct(), wanted, "BUY", true);
            if (fillQty < 100) {
                pending.remove(symbol);
                return;
            }
            ResolvedSymbol rs = resolved(symbol);
            boolean etfFlag = isEtf(symbol);
            BigDecimal notional = BigDecimal.ZERO;
            PaperFeeCalculator.FeeBreakdown fee = null;
            // 含费用现金不足时逐手缩量
            for (int qty = fillQty; qty >= 100; qty -= 100) {
                BigDecimal n = fillPrice.multiply(BigDecimal.valueOf(qty)).setScale(4, RoundingMode.HALF_UP);
                PaperFeeCalculator.FeeBreakdown f = feeCalculator.calculate("BUY", rs, n, etfFlag);
                if (cash.compareTo(n.add(f.total())) >= 0) {
                    fillQty = qty;
                    notional = n;
                    fee = f;
                    break;
                }
                fee = null;
            }
            if (fee == null) {
                pending.remove(symbol);
                return;
            }
            cash = cash.subtract(notional).subtract(fee.total()).setScale(4, RoundingMode.HALF_UP);
            BigDecimal avgCost = notional.add(fee.total())
                    .divide(BigDecimal.valueOf(fillQty), 8, RoundingMode.HALF_UP);
            positions.put(symbol, new Position(fillQty, avgCost, date, index));
            fills.add(new ReplayFill(date, "BUY", symbol, fillQty,
                    BigDecimal.valueOf(bar.getOpen()).setScale(4, RoundingMode.HALF_UP), fillPrice,
                    fee.commission(), fee.stampDuty(), fee.transferFee(), fee.total(), null, null));
            pending.remove(symbol);
        }

        /** 收盘估值并生成下一交易日信号。 */
        private void closeAndSignal(LocalDate date, int index) {
            for (SymbolBars sb : data.symbols().values()) {
                KlinePointVO bar = sb.byDate().get(date);
                if (bar != null && validClose(bar)) {
                    lastClose.put(sb.symbol(), BigDecimal.valueOf(bar.getClose()));
                }
            }
            BigDecimal marketValue = BigDecimal.ZERO;
            for (Map.Entry<String, Position> e : positions.entrySet()) {
                BigDecimal px = lastClose.get(e.getKey());
                if (px != null) {
                    marketValue = marketValue.add(px.multiply(BigDecimal.valueOf(e.getValue().qty)));
                }
            }
            marketValue = marketValue.setScale(4, RoundingMode.HALF_UP);
            BigDecimal equity = cash.add(marketValue).setScale(4, RoundingMode.HALF_UP);
            BigDecimal benchClose = closeOnOrBefore(data.benchmark(), date);
            snapshots.add(new ReplaySnapshot(date, cash, marketValue, equity, benchClose));
            PaperPerformancePointVO point = new PaperPerformancePointVO();
            point.setDate(date.toString());
            point.setCash(cash);
            point.setMarketValue(marketValue);
            point.setEquity(equity);
            point.setBenchmarkClose(benchClose);
            point.setEquityIndex(initialCash.compareTo(BigDecimal.ZERO) > 0
                    ? equity.multiply(HUNDRED).divide(initialCash, 4, RoundingMode.HALF_UP) : null);
            point.setBenchmarkIndex(data.baseBenchmark() != null
                    && data.baseBenchmark().compareTo(BigDecimal.ZERO) > 0 && benchClose != null
                    ? benchClose.multiply(HUNDRED).divide(data.baseBenchmark(), 4, RoundingMode.HALF_UP) : null);
            BigDecimal dd = series.isEmpty() ? BigDecimal.ZERO : series.get(series.size() - 1).getDrawdown();
            BigDecimal prevPeak = peakOfSeries();
            BigDecimal peak = equity.compareTo(prevPeak) > 0 ? equity : prevPeak;
            BigDecimal drawdown = peak.compareTo(BigDecimal.ZERO) > 0
                    ? peak.subtract(equity).max(BigDecimal.ZERO).divide(peak, 6, RoundingMode.HALF_UP)
                    : (dd == null ? BigDecimal.ZERO : dd);
            point.setDrawdown(drawdown);
            point.setInSample(input.sampleCutoffDate() == null
                    || !date.isAfter(input.sampleCutoffDate()));
            series.add(point);
            generateSignals(date, index);
        }

        private BigDecimal peakOfSeries() {
            BigDecimal peak = initialCash;
            for (PaperPerformancePointVO p : series) {
                if (p.getEquity() != null && p.getEquity().compareTo(peak) > 0) {
                    peak = p.getEquity();
                }
            }
            return peak;
        }

        private void generateSignals(LocalDate date, int index) {
            List<String> symbols = new ArrayList<>(data.symbols().keySet());
            symbols.sort(String::compareTo);
            // 1. 持仓退出信号（优先止损/止盈，再死叉/到期）
            for (String symbol : symbols) {
                Position pos = positions.get(symbol);
                if (pos == null || pending.containsKey(symbol)) {
                    continue;
                }
                int idx = indexOf(symbol, date);
                KlinePointVO bar = idx < 0 ? null : data.symbols().get(symbol).bars().get(idx);
                if (bar == null || !signalBar(bar)) {
                    continue;
                }
                BigDecimal close = BigDecimal.valueOf(bar.getClose());
                String reason = null;
                if (close.compareTo(pos.avgCost.multiply(BigDecimal.ONE.subtract(params.getStopLossPct()))) <= 0) {
                    reason = "STOP_LOSS";
                } else if (close.compareTo(pos.avgCost.multiply(BigDecimal.ONE.add(params.getTakeProfitPct()))) >= 0) {
                    reason = "TAKE_PROFIT";
                } else if (deathCross(symbol, idx)) {
                    reason = "MA_DEATH_CROSS";
                } else if (index - pos.buyIndex >= params.getMaxHoldBars()) {
                    reason = "MAX_HOLD";
                }
                if (reason != null) {
                    pending.put(symbol, new Pending("SELL", reason));
                }
            }
            // 2. 空仓买入信号；只补足剩余持仓名额
            int slots = params.getMaxPositions() - positions.size();
            for (Pending p : pending.values()) {
                if ("BUY".equals(p.side())) {
                    slots--;
                }
            }
            for (String symbol : symbols) {
                if (slots <= 0) {
                    break;
                }
                if (positions.containsKey(symbol) || pending.containsKey(symbol)) {
                    continue;
                }
                if (index < cooldownUntil.getOrDefault(symbol, -1)) {
                    continue;
                }
                int idx = indexOf(symbol, date);
                if (idx < 0) {
                    continue;
                }
                KlinePointVO bar = data.symbols().get(symbol).bars().get(idx);
                if (!signalBar(bar) || !goldenCross(symbol, idx)) {
                    continue;
                }
                pending.put(symbol, new Pending("BUY", "MA_GOLDEN_CROSS"));
                slots--;
            }
        }

        private boolean goldenCross(String symbol, int idx) {
            BigDecimal curS = ma(symbol, idx, params.getShortMa());
            BigDecimal curL = ma(symbol, idx, params.getLongMa());
            BigDecimal prevS = ma(symbol, idx - 1, params.getShortMa());
            BigDecimal prevL = ma(symbol, idx - 1, params.getLongMa());
            return curS != null && curL != null && prevS != null && prevL != null
                    && prevS.compareTo(prevL) <= 0 && curS.compareTo(curL) > 0;
        }

        private boolean deathCross(String symbol, int idx) {
            BigDecimal curS = ma(symbol, idx, params.getShortMa());
            BigDecimal curL = ma(symbol, idx, params.getLongMa());
            BigDecimal prevS = ma(symbol, idx - 1, params.getShortMa());
            BigDecimal prevL = ma(symbol, idx - 1, params.getLongMa());
            return curS != null && curL != null && prevS != null && prevL != null
                    && prevS.compareTo(prevL) >= 0 && curS.compareTo(curL) < 0;
        }

        private BigDecimal ma(String symbol, int idx, int n) {
            List<KlinePointVO> list = data.symbols().get(symbol).bars();
            if (idx - n + 1 < 0 || idx < 0) {
                return null;
            }
            BigDecimal sum = BigDecimal.ZERO;
            for (int i = idx - n + 1; i <= idx; i++) {
                Double c = list.get(i).getClose();
                if (c == null || !Double.isFinite(c)) {
                    return null;
                }
                sum = sum.add(BigDecimal.valueOf(c));
            }
            return sum.divide(BigDecimal.valueOf(n), 12, RoundingMode.HALF_UP);
        }

        private int indexOf(String symbol, LocalDate date) {
            Integer idx = data.symbols().get(symbol).indexByDate().get(date);
            return idx == null ? -1 : idx;
        }

        private BigDecimal equityAtLastClose() {
            BigDecimal equity = cash;
            for (Map.Entry<String, Position> e : positions.entrySet()) {
                BigDecimal px = lastClose.get(e.getKey());
                if (px != null) {
                    equity = equity.add(px.multiply(BigDecimal.valueOf(e.getValue().qty)));
                }
            }
            return equity.setScale(4, RoundingMode.HALF_UP);
        }

        private BigDecimal fillPrice(KlinePointVO bar, String side) {
            if (bar.getOpen() == null || bar.getHigh() == null || bar.getLow() == null
                    || !Double.isFinite(bar.getOpen()) || !Double.isFinite(bar.getHigh())
                    || !Double.isFinite(bar.getLow()) || bar.getOpen() <= 0 || bar.getHigh() <= 0
                    || bar.getLow() <= 0 || bar.getHigh() < bar.getLow()) {
                return null;
            }
            return PaperTradePricing.executionPrice(BigDecimal.valueOf(bar.getOpen()),
                    BigDecimal.valueOf(bar.getHigh()), BigDecimal.valueOf(bar.getLow()), side,
                    properties.getSlippageBps(), properties.getSpreadBps());
        }

        private boolean tradableBar(KlinePointVO bar) {
            return bar.getVolume() != null && bar.getVolume() > 0
                    && bar.getClose() != null && Double.isFinite(bar.getClose()) && bar.getClose() > 0;
        }

        private boolean validClose(KlinePointVO bar) {
            return bar.getClose() != null && Double.isFinite(bar.getClose()) && bar.getClose() > 0;
        }

        /** 停牌/无成交日不产生新信号。 */
        private boolean signalBar(KlinePointVO bar) {
            return bar != null && bar.getVolume() != null && bar.getVolume() > 0 && validClose(bar);
        }

        private ResolvedSymbol resolved(String symbol) {
            return resolved.computeIfAbsent(symbol, MarketSymbolParser::parse);
        }

        private boolean isEtf(String symbol) {
            return etf.computeIfAbsent(symbol, s -> EtfPremiumClient.looksLikeEtf(s, null));
        }

        private VariantResult buildResult() {
            List<PaperPerformanceCalculator.Point> points = new ArrayList<>();
            for (ReplaySnapshot s : snapshots) {
                points.add(new PaperPerformanceCalculator.Point(s.tradeDate(), s.equity(), s.benchmarkClose()));
            }
            List<PaperPerformanceCalculator.FillContribution> contribs = new ArrayList<>();
            List<PaperRoundTripCalculator.Fill> rtFills = new ArrayList<>();
            for (ReplayFill f : fills) {
                BigDecimal notional = f.fillPrice().multiply(BigDecimal.valueOf(f.qty()));
                contribs.add(new PaperPerformanceCalculator.FillContribution(f.tradeDate(), notional, f.totalFee()));
                rtFills.add(new PaperRoundTripCalculator.Fill(f.tradeDate(), f.symbol(), f.side(), f.qty(),
                        f.fillPrice(), f.totalFee(), f.exitReason()));
            }
            BigDecimal rf = input.riskFreeRate() == null ? BigDecimal.ZERO : input.riskFreeRate();
            PerformanceMetricsVO overall = PaperPerformanceCalculator.calculate(
                    initialCash, data.baseBenchmark(), points, contribs, rf);
            PerformanceMetricsVO inSample;
            PerformanceMetricsVO outSample = null;
            LocalDate cutoff = input.sampleCutoffDate();
            if (cutoff == null) {
                inSample = overall;
            } else {
                List<PaperPerformanceCalculator.Point> inPts = new ArrayList<>();
                List<PaperPerformanceCalculator.Point> outPts = new ArrayList<>();
                for (PaperPerformanceCalculator.Point p : points) {
                    if (p.date().isAfter(cutoff)) {
                        outPts.add(p);
                    } else {
                        inPts.add(p);
                    }
                }
                inSample = PaperPerformanceCalculator.calculate(initialCash, data.baseBenchmark(),
                        inPts, filterFills(contribs, null, cutoff), rf);
                BigDecimal outBase = initialCash;
                LocalDate outBaseDate = input.startDate();
                if (!inPts.isEmpty()) {
                    PaperPerformanceCalculator.Point lastIn = inPts.get(inPts.size() - 1);
                    outBase = lastIn.equity();
                    outBaseDate = lastIn.date();
                }
                BigDecimal outBench = closeOnOrBefore(data.benchmark(), outBaseDate);
                if (outBench == null) {
                    outBench = data.baseBenchmark();
                }
                outSample = PaperPerformanceCalculator.calculate(outBase, outBench, outPts,
                        filterFills(contribs, cutoff, null), rf);
            }
            PaperRoundTripCalculator.Summary rt = PaperRoundTripCalculator.calculate(rtFills);
            BigDecimal finalEquity = snapshots.isEmpty() ? initialCash
                    : snapshots.get(snapshots.size() - 1).equity();
            return new VariantResult(variantInput.label(), params, List.copyOf(fills),
                    List.copyOf(snapshots), new ArrayList<>(series), overall, inSample, outSample,
                    rt, finalEquity);
        }

        private List<PaperPerformanceCalculator.FillContribution> filterFills(
                List<PaperPerformanceCalculator.FillContribution> all, LocalDate after, LocalDate onOrBefore) {
            List<PaperPerformanceCalculator.FillContribution> out = new ArrayList<>();
            for (PaperPerformanceCalculator.FillContribution f : all) {
                if (after != null && !f.date().isAfter(after)) {
                    continue;
                }
                if (onOrBefore != null && f.date().isAfter(onOrBefore)) {
                    continue;
                }
                out.add(f);
            }
            return out;
        }
    }

    private static final class Position {
        private int qty;
        private final BigDecimal avgCost;
        private final LocalDate buyDate;
        private final int buyIndex;

        private Position(int qty, BigDecimal avgCost, LocalDate buyDate, int buyIndex) {
            this.qty = qty;
            this.avgCost = avgCost;
            this.buyDate = buyDate;
            this.buyIndex = buyIndex;
        }
    }

    private record Pending(String side, String reason) {
    }
}
