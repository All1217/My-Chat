package com.mychat.apps.papertrade.performance;

import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 业绩指标纯计算：TWR、基准/超额、波动/夏普、回撤、换手与成本。 */
public final class PaperPerformanceCalculator {

    private static final int SCALE = 6;
    private static final double TRADING_DAYS = 252d;

    private PaperPerformanceCalculator() {
    }

    /** 一个净值点。 */
    public record Point(LocalDate date, BigDecimal equity, BigDecimal benchmarkClose) {
    }

    /** 一笔成交贡献。 */
    public record FillContribution(LocalDate date, BigDecimal notional, BigDecimal fee) {
    }

    /**
     * 按给定区间计算指标；points 为空返回 null。
     * 基准基准价 baseBenchmark 取区间开始前最近收盘价。
     */
    public static PerformanceMetricsVO calculate(BigDecimal startEquity, BigDecimal baseBenchmark,
                                                 List<Point> points, List<FillContribution> fills,
                                                 BigDecimal riskFreeRate) {
        if (points == null || points.isEmpty()) {
            return null;
        }
        List<Point> pts = points;
        PerformanceMetricsVO m = new PerformanceMetricsVO();
        // 1. 构造收益序列：首日相对 startEquity，其后相对前一快照
        List<BigDecimal> returns = new ArrayList<>();
        BigDecimal prev = startEquity == null ? BigDecimal.ZERO : startEquity;
        for (Point p : pts) {
            if (p.equity() != null && prev.compareTo(BigDecimal.ZERO) > 0) {
                returns.add(p.equity().subtract(prev).divide(prev, 12, RoundingMode.HALF_UP));
                prev = p.equity();
            }
        }
        m.setTwr(compound(returns));
        // 2. 基准收益取区间最后一根非空收盘
        BigDecimal lastBenchmark = null;
        for (Point p : pts) {
            if (p.benchmarkClose() != null && p.benchmarkClose().compareTo(BigDecimal.ZERO) > 0) {
                lastBenchmark = p.benchmarkClose();
            }
        }
        if (baseBenchmark != null && baseBenchmark.compareTo(BigDecimal.ZERO) > 0 && lastBenchmark != null) {
            m.setBenchmarkReturn(round(lastBenchmark.divide(baseBenchmark, 12, RoundingMode.HALF_UP)
                    .subtract(BigDecimal.ONE)));
        }
        if (m.getTwr() != null && m.getBenchmarkReturn() != null) {
            m.setExcessReturn(round(m.getTwr().subtract(m.getBenchmarkReturn())));
        }
        // 3. 最大回撤从起始权益开始扫描
        m.setMaxDrawdown(maxDrawdown(startEquity, pts));
        // 4. 收益分布：波动率与夏普
        double[] dist = stdAndSharpe(returns, riskFreeRate);
        if (dist != null) {
            m.setVolatility(round(BigDecimal.valueOf(dist[0])));
            if (!Double.isNaN(dist[1])) {
                m.setSharpe(round(BigDecimal.valueOf(dist[1])));
            }
        }
        // 5. 换手率与成本占比：成交额/费用 ÷ 平均权益
        BigDecimal totalNotional = BigDecimal.ZERO;
        BigDecimal totalFee = BigDecimal.ZERO;
        if (fills != null) {
            for (FillContribution f : fills) {
                if (f.notional() != null) {
                    totalNotional = totalNotional.add(f.notional());
                }
                if (f.fee() != null) {
                    totalFee = totalFee.add(f.fee());
                }
            }
        }
        m.setTotalTradedNotional(totalNotional.setScale(4, RoundingMode.HALF_UP));
        m.setTotalFee(totalFee.setScale(4, RoundingMode.HALF_UP));
        BigDecimal avgEquity = avgEquity(startEquity, pts);
        if (avgEquity.compareTo(BigDecimal.ZERO) > 0) {
            m.setTurnoverRate(round(totalNotional.divide(avgEquity, 12, RoundingMode.HALF_UP)));
            m.setCostRatio(round(totalFee.divide(avgEquity, 12, RoundingMode.HALF_UP)));
        }
        m.setSnapshotCount(pts.size());
        return m;
    }

    private static BigDecimal compound(List<BigDecimal> returns) {
        if (returns.isEmpty()) {
            return null;
        }
        BigDecimal product = BigDecimal.ONE;
        for (BigDecimal r : returns) {
            product = product.multiply(BigDecimal.ONE.add(r));
        }
        return round(product.subtract(BigDecimal.ONE));
    }

    private static BigDecimal maxDrawdown(BigDecimal startEquity, List<Point> pts) {
        BigDecimal peak = startEquity == null ? BigDecimal.ZERO : startEquity;
        if (peak.compareTo(BigDecimal.ZERO) <= 0) {
            for (Point p : pts) {
                if (p.equity() != null && p.equity().compareTo(peak) > 0) {
                    peak = p.equity();
                }
            }
        }
        if (peak.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal maxDd = BigDecimal.ZERO;
        for (Point p : pts) {
            if (p.equity() == null) {
                continue;
            }
            if (p.equity().compareTo(peak) > 0) {
                peak = p.equity();
            }
            BigDecimal dd = peak.subtract(p.equity()).max(BigDecimal.ZERO)
                    .divide(peak, 12, RoundingMode.HALF_UP);
            if (dd.compareTo(maxDd) > 0) {
                maxDd = dd;
            }
        }
        return round(maxDd);
    }

    /** 返回 [年化波动率, 夏普]；收益数不足 2 返回 null。 */
    private static double[] stdAndSharpe(List<BigDecimal> returns, BigDecimal riskFreeRate) {
        if (returns.size() < 2) {
            return null;
        }
        int n = returns.size();
        double mean = 0;
        for (BigDecimal r : returns) {
            mean += r.doubleValue();
        }
        mean /= n;
        double sumSq = 0;
        for (BigDecimal r : returns) {
            double d = r.doubleValue() - mean;
            sumSq += d * d;
        }
        double std = Math.sqrt(sumSq / (n - 1));
        double vol = std * Math.sqrt(TRADING_DAYS);
        double rfDaily = (riskFreeRate == null ? 0d : riskFreeRate.doubleValue()) / TRADING_DAYS;
        double sharpe = std > 0 ? (mean - rfDaily) / std * Math.sqrt(TRADING_DAYS) : Double.NaN;
        return new double[]{vol, sharpe};
    }

    private static BigDecimal avgEquity(BigDecimal startEquity, List<Point> pts) {
        BigDecimal sum = startEquity == null ? BigDecimal.ZERO : startEquity;
        int count = 1;
        for (Point p : pts) {
            if (p.equity() != null) {
                sum = sum.add(p.equity());
                count++;
            }
        }
        return sum.divide(BigDecimal.valueOf(count), 12, RoundingMode.HALF_UP);
    }

    private static BigDecimal round(BigDecimal v) {
        return v == null ? null : v.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
