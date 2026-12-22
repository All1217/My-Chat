package com.mychat.apps.papertrade.analysis;

import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 自选股低点四层判定：趋势、RSI(2) 超卖、布林下轨、放量止跌确认。
 * <p>
 * 四层等权，默认满足 3/4 触发（可按账户配置 2–4 层）；任何基础数据缺失都按 fail-closed 处理。
 */
@Component
public class PaperDipSignalEvaluator {

    /** A 股收盘后视为当日日 K 已完成的时间点。 */
    private static final LocalTime CN_CLOSE_READY = LocalTime.of(15, 5);

    private static final int TREND_BARS = 200;
    private static final int BAND_BARS = 20;
    private static final int VOLUME_BARS = 20;
    private static final int RSI_PERIOD = 2;
    private static final double RSI_OVERSOLD = 10.0;
    private static final double VOLUME_SURGE = 1.2;
    private static final int TRIGGER_SCORE = 3;

    /** 单层判定结果，供页面与邮件展示实际值和阈值。 */
    public record DipLayer(
            String code,
            String label,
            boolean passed,
            Double value,
            String unit,
            String threshold,
            String description) {
    }

    /** 单只标的在当前已完成交易日上的判定结果。 */
    public record DipEvaluation(
            LocalDate tradeDate,
            String name,
            Double closePrice,
            int score,
            boolean triggered,
            boolean dataOk,
            String dataNote,
            List<DipLayer> layers) {

        /** 构造数据不完整结果；信号层为空，避免误判。 */
        public static DipEvaluation dataIssue(LocalDate tradeDate, String name, String note) {
            return new DipEvaluation(tradeDate, name, null, 0, false, false, note, List.of());
        }

        /** 用数据问题覆盖结果，保留原始指标但不触发提醒。 */
        public DipEvaluation withDataIssue(String note) {
            return new DipEvaluation(tradeDate, name, closePrice, score, false, false, note, layers);
        }
    }

    /** 以当前上海时间评估最新一个已收盘交易日的日 K。 */
    public DipEvaluation evaluate(MarketQuoteVO quote, LocalDateTime shanghaiNow) {
        return evaluate(quote, shanghaiNow, TRIGGER_SCORE);
    }

    /** 按指定触发层数（2–4）评估；默认 3。 */
    public DipEvaluation evaluate(MarketQuoteVO quote, LocalDateTime shanghaiNow, int triggerScore) {
        if (triggerScore < 2 || triggerScore > 4) {
            throw new IllegalArgumentException("触发层数须在 2–4 之间");
        }
        String name = quote == null || quote.getName() == null ? "" : quote.getName();
        if (quote == null || quote.getHistory() == null || quote.getHistory().isEmpty()) {
            return DipEvaluation.dataIssue(null, name, "没有可用的日 K 行情");
        }
        LocalDateTime now = shanghaiNow == null ? LocalDateTime.now(ZoneId.of("Asia/Shanghai")) : shanghaiNow;
        List<KlinePointVO> bars = completedBars(quote.getHistory(), now);
        if (bars.isEmpty()) {
            return DipEvaluation.dataIssue(null, name, "没有已收盘的日 K 行情");
        }
        LocalDate tradeDate = dateOf(bars.get(bars.size() - 1));
        if (tradeDate == null) {
            return DipEvaluation.dataIssue(null, name, "最新日 K 缺少交易日期");
        }
        if (bars.size() < TREND_BARS) {
            return DipEvaluation.dataIssue(tradeDate, name,
                    "历史日 K 不足：当前 " + bars.size() + " 根，至少需要 " + TREND_BARS + " 根");
        }
        Double close = bars.get(bars.size() - 1).getClose();
        if (close == null || !Double.isFinite(close) || close <= 0) {
            return DipEvaluation.dataIssue(tradeDate, name, "最新收盘价缺失");
        }
        List<Double> closes = closesOf(bars);
        if (closes == null) {
            return DipEvaluation.dataIssue(tradeDate, name, "日 K 收盘价存在缺失");
        }
        double ma200 = sma(closes, TREND_BARS);
        Double rsi2 = rsi(closes, RSI_PERIOD);
        double[] band = bollinger(closes, BAND_BARS, 2.0);
        Double volumeRatio = volumeRatio(bars, VOLUME_BARS);
        if (rsi2 == null || band == null || volumeRatio == null) {
            return DipEvaluation.dataIssue(tradeDate, name, "指标计算所需的成交量或价格数据缺失");
        }
        double lowerBand = band[1];
        KlinePointVO last = bars.get(bars.size() - 1);
        KlinePointVO prev = bars.get(bars.size() - 2);
        double open = last.getOpen() == null ? close : last.getOpen();
        double prevClose = prev.getClose();

        // 1. 逐层计算四个布尔条件及实际值
        boolean trendPassed = close > ma200;
        boolean oversoldPassed = rsi2 <= RSI_OVERSOLD;
        boolean lowerBandPassed = close <= lowerBand;
        boolean reversalPassed = close > open && close > prevClose && volumeRatio >= VOLUME_SURGE;
        List<DipLayer> layers = List.of(
                new DipLayer("TREND", "长期趋势", trendPassed, round2(ma200), "元",
                        "收盘价 > MA200", "收盘价需高于 200 日均线"),
                new DipLayer("RSI2", "短期超卖", oversoldPassed, round2(rsi2), "",
                        "RSI(2) ≤ " + RSI_OVERSOLD, "2 周期 Wilder RSI 进入深度超卖区"),
                new DipLayer("LOWER_BAND", "触及下轨", lowerBandPassed, round2(lowerBand), "元",
                        "收盘价 ≤ 布林下轨", "20 日布林带下轨（MA20 - 2σ）"),
                new DipLayer("REVERSAL", "放量止跌", reversalPassed, round2(volumeRatio), "倍",
                        "放量 ≥ " + VOLUME_SURGE + " 倍且收阳", "收盘高于开盘与前收，量能高于前 20 日均量")
        );
        int score = (int) layers.stream().filter(DipLayer::passed).count();
        return new DipEvaluation(tradeDate, name, round4(close), score,
                score >= triggerScore, true, null, layers);
    }

    /** 过滤掉未收盘的当日日 K；盘前和周末自然只剩上一交易日。 */
    List<KlinePointVO> completedBars(List<KlinePointVO> history, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        boolean afterClose = !now.toLocalTime().isBefore(CN_CLOSE_READY);
        List<KlinePointVO> out = new ArrayList<>();
        for (KlinePointVO bar : history) {
            if (bar == null) {
                continue;
            }
            LocalDate date = dateOf(bar);
            if (date == null) {
                continue;
            }
            if (date.isAfter(today) || (date.equals(today) && !afterClose)) {
                continue;
            }
            out.add(bar);
        }
        return out;
    }

    /** 提取全部收盘价；任意一根缺失返回 null。 */
    private static List<Double> closesOf(List<KlinePointVO> bars) {
        List<Double> closes = new ArrayList<>(bars.size());
        for (KlinePointVO bar : bars) {
            Double close = bar.getClose();
            if (close == null || !Double.isFinite(close)) {
                return null;
            }
            closes.add(close);
        }
        return closes;
    }

    /** 最后 N 根收盘价简单均值。 */
    static double sma(List<Double> values, int window) {
        int from = values.size() - window;
        double sum = 0;
        for (int i = from; i < values.size(); i++) {
            sum += values.get(i);
        }
        return sum / window;
    }

    /** Wilder RSI，返回 null 表示历史不足。 */
    static Double rsi(List<Double> closes, int period) {
        if (closes.size() < period + 1) {
            return null;
        }
        double avgGain = 0;
        double avgLoss = 0;
        for (int i = 1; i <= period; i++) {
            double change = closes.get(i) - closes.get(i - 1);
            avgGain += Math.max(change, 0);
            avgLoss += Math.max(-change, 0);
        }
        avgGain /= period;
        avgLoss /= period;
        for (int i = period + 1; i < closes.size(); i++) {
            double change = closes.get(i) - closes.get(i - 1);
            avgGain = (avgGain * (period - 1) + Math.max(change, 0)) / period;
            avgLoss = (avgLoss * (period - 1) + Math.max(-change, 0)) / period;
        }
        if (avgLoss == 0) {
            return 100.0;
        }
        double rs = avgGain / avgLoss;
        return 100.0 - 100.0 / (1.0 + rs);
    }

    /** 返回 20 日布林带 [中轨, 下轨]；历史不足返回 null。 */
    static double[] bollinger(List<Double> closes, int window, double k) {
        if (closes.size() < window) {
            return null;
        }
        double mean = sma(closes, window);
        double sumSq = 0;
        int from = closes.size() - window;
        for (int i = from; i < closes.size(); i++) {
            double diff = closes.get(i) - mean;
            sumSq += diff * diff;
        }
        double std = Math.sqrt(sumSq / window);
        return new double[]{mean, mean - k * std};
    }

    /**
     * 当日成交量 / 前 N 日平均成交量（不含当日）。
     */
    static Double volumeRatio(List<KlinePointVO> bars, int window) {
        if (bars.size() < window + 1) {
            return null;
        }
        int end = bars.size() - 1;
        long sum = 0;
        for (int i = end - window; i < end; i++) {
            Long volume = bars.get(i).getVolume();
            if (volume == null || volume < 0) {
                return null;
            }
            sum += volume;
        }
        Long last = bars.get(end).getVolume();
        if (last == null || sum <= 0) {
            return null;
        }
        return last / (sum / (double) window);
    }

    /** 解析 K 线日期；格式不合法返回 null。 */
    private static LocalDate dateOf(KlinePointVO bar) {
        if (bar == null || !StringUtils.hasText(bar.getDate())) {
            return null;
        }
        try {
            return LocalDate.parse(bar.getDate().trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static Double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
