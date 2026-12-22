package com.mychat.apps.papertrade.performance;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.PaperOrderSettlementService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import com.mychat.apps.papertrade.performance.entity.po.PaperEquitySnapshot;
import com.mychat.apps.papertrade.performance.entity.po.PaperPerformanceSettings;
import com.mychat.apps.papertrade.performance.entity.vo.PaperEquitySnapshotVO;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformancePointVO;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceReportVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.performance.mapper.PaperEquitySnapshotMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.DayOfWeek;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 业绩服务：每日净值快照与当前阶段报告。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperPerformanceService {

    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final LocalTime SNAPSHOT_READY = LocalTime.of(15, 5);

    private final PaperTradeService tradeService;
    private final PaperPerformanceSettingsService settingsService;
    private final PaperEquitySnapshotMapper snapshotMapper;
    private final PaperTradeFillMapper fillMapper;
    private final MarketQuoteClient quoteClient;
    private final PaperAccountMapper accountMapper;
    private final PaperOrderSettlementService settlementService;

    /** 生成/更新最新已完成交易日的净值快照。 */
    @Transactional
    public PaperEquitySnapshotVO refreshSnapshot() {
        // 先结算当日挂单，避免 15:05 后快照抓到未成交的现金/持仓
        settlementService.settleDue();
        PaperAccount account = tradeService.requireAccountForUpdate();
        ensureStageStart(account);
        PaperPerformanceSettings settings = settingsService.requireSettings();
        String benchmark = settings.getBenchmarkSymbol();
        MarketQuoteVO benchQuote = quoteClient.fetchFresh(benchmark, "1M");
        KlinePointVO latestBar = latestBar(benchQuote);
        if (latestBar == null) {
            throw new IllegalStateException("基准行情缺少日 K，无法生成净值快照");
        }
        LocalDate snapshotDate = parseDate(latestBar);
        if (snapshotDate == null) {
            throw new IllegalStateException("基准行情日期无效，无法生成净值快照");
        }
        LocalDate stageStartDate = account.getStageStartedAt().toLocalDate();
        LocalDateTime now = nowCn();
        if (stageStartDate != null && snapshotDate.isBefore(stageStartDate)) {
            throw new IllegalStateException("阶段开始后尚无已完成交易日，无需生成净值快照");
        }
        if (snapshotDate.isBefore(now.toLocalDate()) && !isWeekend(now.toLocalDate())) {
            throw new IllegalStateException("基准行情未更新至最新交易日，无法生成净值快照");
        }
        if (snapshotDate.equals(now.toLocalDate()) && now.toLocalTime().isBefore(SNAPSHOT_READY)) {
            throw new IllegalStateException("A 股收盘后（15:05）才能生成当日净值快照");
        }
        if (!snapshotAllowed(snapshotDate, stageStartDate, now)) {
            throw new IllegalStateException("当前无法生成净值快照");
        }
        BigDecimal benchClose = latestBar.getClose() == null
                ? BigDecimal.ZERO : BigDecimal.valueOf(latestBar.getClose());
        if (benchClose.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("基准收盘价无效，无法生成净值快照");
        }
        PaperTradeService.EquityMark mark = tradeService.markEquity();
        if (mark == null || !mark.complete() || mark.equity() == null) {
            throw new IllegalStateException("持仓行情缺失，无法生成净值快照");
        }
        BigDecimal cash = nz(account.getCash());
        BigDecimal equity = mark.equity().setScale(4, RoundingMode.HALF_UP);
        BigDecimal marketValue = equity.subtract(cash).setScale(4, RoundingMode.HALF_UP);
        PaperEquitySnapshot existing = snapshotMapper.selectOne(new LambdaQueryWrapper<PaperEquitySnapshot>()
                .eq(PaperEquitySnapshot::getAccountId, account.getId())
                .eq(PaperEquitySnapshot::getSnapshotDate, snapshotDate)
                .eq(PaperEquitySnapshot::getStageStartedAt, account.getStageStartedAt())
                .last("LIMIT 1"));
        LocalDateTime nowTs = LocalDateTime.now();
        PaperEquitySnapshot row;
        if (existing == null) {
            row = new PaperEquitySnapshot();
            row.setId(UUID.randomUUID().toString().replace("-", ""));
            row.setAccountId(account.getId());
            row.setSnapshotDate(snapshotDate);
            row.setStageStartedAt(account.getStageStartedAt());
            row.setCreatedAt(nowTs);
            row.setUpdatedAt(nowTs);
            fillSnapshot(row, cash, marketValue, equity, benchmark, benchClose);
            snapshotMapper.insert(row);
        } else {
            row = existing;
            row.setUpdatedAt(nowTs);
            fillSnapshot(row, cash, marketValue, equity, benchmark, benchClose);
            snapshotMapper.updateById(row);
        }
        return toSnapshotVo(row);
    }

    /** 阶段总结前尝试补快照；失败不阻断总结。 */
    public void refreshSnapshotForEvaluation() {
        try {
            refreshSnapshot();
        } catch (Exception e) {
            log.warn("评估前刷新净值快照跳过: {}", e.getMessage());
        }
    }

    /** 当前阶段业绩报告；无快照返回空指标与空曲线。 */
    public PaperPerformanceReportVO report() {
        PaperAccount account = tradeService.requireAccount();
        PaperPerformanceSettings settings = settingsService.requireSettings();
        LocalDateTime startedAt = account.getStageStartedAt();
        if (startedAt == null) {
            startedAt = account.getCreatedAt() == null ? LocalDateTime.now() : account.getCreatedAt();
        }
        LocalDate startDate = startedAt.toLocalDate();
        BigDecimal startCash = account.getInitialCash() == null
                ? nz(account.getCash()) : account.getInitialCash();
        BigDecimal rf = settings.getRiskFreeRate() == null
                ? PaperPerformanceSettings.DEFAULT_RISK_FREE_RATE : settings.getRiskFreeRate();
        PaperPerformanceReportVO report = new PaperPerformanceReportVO();
        report.setStartedAt(startedAt.format(TS));
        report.setStartCash(startCash.setScale(4, RoundingMode.HALF_UP));
        report.setBenchmarkSymbol(settings.getBenchmarkSymbol());
        report.setSampleCutoffDate(settings.getSampleCutoffDate() == null
                ? null : settings.getSampleCutoffDate().toString());
        report.setRiskFreeRate(rf);
        report.setGeneratedAt(LocalDateTime.now().format(TS));
        List<PaperEquitySnapshot> snaps = snapshotMapper.selectList(new LambdaQueryWrapper<PaperEquitySnapshot>()
                .eq(PaperEquitySnapshot::getAccountId, account.getId())
                .eq(PaperEquitySnapshot::getStageStartedAt, startedAt)
                .orderByAsc(PaperEquitySnapshot::getSnapshotDate));
        report.setSnapshotCount(snaps.size());
        if (snaps.isEmpty()) {
            return report;
        }
        LocalDate lastDate = snaps.get(snaps.size() - 1).getSnapshotDate();
        report.setLastSnapshotDate(lastDate.toString());
        report.setEndEquity(nz(snaps.get(snaps.size() - 1).getEquity())
                .setScale(4, RoundingMode.HALF_UP));
        // 1. 基准行情与成交数据
        TreeMap<LocalDate, BigDecimal> benchCloses = loadBenchmarkCloses(
                settings.getBenchmarkSymbol(), startDate, lastDate);
        BigDecimal baseBenchmark = closeOnOrBefore(benchCloses, startDate);
        if (baseBenchmark == null && !benchCloses.isEmpty()) {
            baseBenchmark = benchCloses.firstEntry().getValue();
        }
        // 阶段成交统计覆盖阶段内全部成交，避免快照缺失时漏掉费用/换手
        List<PaperTradeFill> fills = fillMapper.selectList(new LambdaQueryWrapper<PaperTradeFill>()
                .eq(PaperTradeFill::getAccountId, account.getId())
                .ge(PaperTradeFill::getTradeDate, startDate));
        List<FillRow> fillRows = new ArrayList<>();
        for (PaperTradeFill fill : fills) {
            BigDecimal notional = nz(fill.getFillPrice())
                    .multiply(BigDecimal.valueOf(fill.getQty() == null ? 0 : fill.getQty()));
            fillRows.add(new FillRow(fill.getTradeDate(), notional,
                    fill.getTotalFee() == null ? BigDecimal.ZERO : fill.getTotalFee()));
        }
        // 2. 构建每日点与基准指数
        List<PaperPerformancePointVO> points = new ArrayList<>();
        List<PaperPerformanceCalculator.Point> calcPoints = new ArrayList<>();
        BigDecimal peak = startCash;
        LocalDate cutoff = settings.getSampleCutoffDate();
        for (PaperEquitySnapshot s : snaps) {
            BigDecimal equity = nz(s.getEquity());
            if (equity.compareTo(peak) > 0) {
                peak = equity;
            }
            BigDecimal dd = peak.compareTo(BigDecimal.ZERO) > 0
                    ? peak.subtract(equity).max(BigDecimal.ZERO).divide(peak, 6, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            BigDecimal benchClose = closeOnOrBefore(benchCloses, s.getSnapshotDate());
            PaperPerformancePointVO p = new PaperPerformancePointVO();
            p.setDate(s.getSnapshotDate().toString());
            p.setCash(scale4(s.getCash()));
            p.setMarketValue(scale4(s.getMarketValue()));
            p.setEquity(scale4(equity));
            p.setBenchmarkClose(scale4(benchClose));
            p.setEquityIndex(startCash.compareTo(BigDecimal.ZERO) > 0
                    ? equity.multiply(BigDecimal.valueOf(100))
                    .divide(startCash, 4, RoundingMode.HALF_UP) : null);
            p.setBenchmarkIndex(baseBenchmark != null && baseBenchmark.compareTo(BigDecimal.ZERO) > 0
                    && benchClose != null
                    ? benchClose.multiply(BigDecimal.valueOf(100))
                    .divide(baseBenchmark, 4, RoundingMode.HALF_UP) : null);
            p.setDrawdown(dd);
            p.setInSample(cutoff == null || !s.getSnapshotDate().isAfter(cutoff));
            points.add(p);
            calcPoints.add(new PaperPerformanceCalculator.Point(s.getSnapshotDate(), equity, benchClose));
        }
        report.setSeries(points);
        // 3. 整体指标
        List<PaperPerformanceCalculator.FillContribution> allFills = fillContributions(fillRows, null, null);
        PerformanceMetricsVO overall = PaperPerformanceCalculator.calculate(
                startCash, baseBenchmark, calcPoints, allFills, rf);
        report.setMetrics(overall);
        // 4. 样本内/外拆分
        if (cutoff == null) {
            report.setInSample(overall);
            report.setOutSample(null);
        } else {
            List<PaperPerformanceCalculator.Point> inPoints = new ArrayList<>();
            List<PaperPerformanceCalculator.Point> outPoints = new ArrayList<>();
            for (PaperPerformanceCalculator.Point p : calcPoints) {
                if (p.date().isAfter(cutoff)) {
                    outPoints.add(p);
                } else {
                    inPoints.add(p);
                }
            }
            report.setInSample(PaperPerformanceCalculator.calculate(startCash, baseBenchmark,
                    inPoints, fillContributions(fillRows, null, cutoff), rf));
            BigDecimal outBaseEquity = startCash;
            LocalDate outBaseDate = startDate;
            if (!inPoints.isEmpty()) {
                PaperPerformanceCalculator.Point lastIn = inPoints.get(inPoints.size() - 1);
                outBaseEquity = lastIn.equity();
                outBaseDate = lastIn.date();
            }
            BigDecimal outBaseBenchmark = closeOnOrBefore(benchCloses, outBaseDate);
            if (outBaseBenchmark == null) {
                outBaseBenchmark = baseBenchmark;
            }
            report.setOutSample(PaperPerformanceCalculator.calculate(outBaseEquity, outBaseBenchmark,
                    outPoints, fillContributions(fillRows, cutoff, null), rf));
        }
        return report;
    }

    /** 快照日期守卫：阶段开始日后、非未来、当日需过 15:05，周末/节假日允许上一交易日。 */
    static boolean snapshotAllowed(LocalDate latestTradingDate, LocalDate stageStartDate, LocalDateTime now) {
        if (latestTradingDate == null || now == null) {
            return false;
        }
        if (stageStartDate != null && latestTradingDate.isBefore(stageStartDate)) {
            return false;
        }
        LocalDate today = now.toLocalDate();
        if (latestTradingDate.isAfter(today)) {
            return false;
        }
        if (latestTradingDate.isBefore(today)) {
            // 仅周末允许补最近一个交易日；工作日陈旧/停牌基准不写入历史日期
            return isWeekend(today);
        }
        if (latestTradingDate.equals(today) && now.toLocalTime().isBefore(SNAPSHOT_READY)) {
            return false;
        }
        return true;
    }

    /** 当前上海时间；抽出便于测试固定时钟。 */
    LocalDateTime nowCn() {
        return LocalDateTime.now(CN_ZONE);
    }

    private static boolean isWeekend(LocalDate date) {
        DayOfWeek d = date.getDayOfWeek();
        return d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY;
    }

    private void ensureStageStart(PaperAccount account) {
        if (account.getStageStartedAt() == null) {
            account.setStageStartedAt(LocalDateTime.now(CN_ZONE));
            account.setUpdatedAt(LocalDateTime.now());
            accountMapper.updateById(account);
        }
    }

    private static void fillSnapshot(PaperEquitySnapshot row, BigDecimal cash, BigDecimal marketValue,
                                     BigDecimal equity, String benchmark, BigDecimal benchClose) {
        row.setCash(cash);
        row.setMarketValue(marketValue);
        row.setEquity(equity);
        row.setBenchmarkSymbol(benchmark);
        row.setBenchmarkClose(benchClose);
    }

    /** 拉取基准日 K 并转成日期→收盘价；失败返回空表（报告降级）。 */
    private TreeMap<LocalDate, BigDecimal> loadBenchmarkCloses(String symbol, LocalDate start, LocalDate end) {
        TreeMap<LocalDate, BigDecimal> map = new TreeMap<>();
        if (symbol == null || symbol.isBlank()) {
            return map;
        }
        try {
            MarketQuoteVO quote = quoteClient.fetchFresh(symbol, rangeFor(start, end));
            if (quote == null || quote.getHistory() == null) {
                return map;
            }
            for (KlinePointVO bar : quote.getHistory()) {
                LocalDate date = parseDate(bar);
                if (date == null || bar.getClose() == null || bar.getClose() <= 0) {
                    continue;
                }
                if (end != null && date.isAfter(end)) {
                    continue;
                }
                map.put(date, BigDecimal.valueOf(bar.getClose()));
            }
        } catch (Exception e) {
            log.warn("基准行情获取失败 symbol={}: {}", symbol, e.getMessage());
        }
        return map;
    }

    private static String rangeFor(LocalDate start, LocalDate end) {
        LocalDate base = end == null ? LocalDate.now(CN_ZONE) : end;
        long days = Math.max(0, ChronoUnit.DAYS.between(start, base));
        if (days <= 25) {
            return "1M";
        }
        if (days <= 80) {
            return "3M";
        }
        if (days <= 160) {
            return "6M";
        }
        if (days <= 330) {
            return "1Y";
        }
        if (days <= 1000) {
            return "3Y";
        }
        return "5Y";
    }

    private static List<PaperPerformanceCalculator.FillContribution> fillContributions(
            List<FillRow> rows, LocalDate after, LocalDate onOrBefore) {
        List<PaperPerformanceCalculator.FillContribution> out = new ArrayList<>();
        for (FillRow r : rows) {
            if (r.date() == null) {
                continue;
            }
            if (after != null && !r.date().isAfter(after)) {
                continue;
            }
            if (onOrBefore != null && r.date().isAfter(onOrBefore)) {
                continue;
            }
            out.add(new PaperPerformanceCalculator.FillContribution(r.date(), r.notional(), r.fee()));
        }
        return out;
    }

    private static BigDecimal closeOnOrBefore(TreeMap<LocalDate, BigDecimal> map, LocalDate date) {
        if (map == null || map.isEmpty() || date == null) {
            return null;
        }
        Map.Entry<LocalDate, BigDecimal> e = map.floorEntry(date);
        return e == null ? null : e.getValue();
    }

    private static KlinePointVO latestBar(MarketQuoteVO quote) {
        if (quote == null || quote.getHistory() == null) {
            return null;
        }
        KlinePointVO best = null;
        LocalDate bestDate = null;
        for (KlinePointVO bar : quote.getHistory()) {
            LocalDate date = parseDate(bar);
            if (date == null) {
                continue;
            }
            if (bestDate == null || date.isAfter(bestDate)) {
                bestDate = date;
                best = bar;
            }
        }
        return best;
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

    private static PaperEquitySnapshotVO toSnapshotVo(PaperEquitySnapshot row) {
        PaperEquitySnapshotVO vo = new PaperEquitySnapshotVO();
        vo.setId(row.getId());
        vo.setSnapshotDate(row.getSnapshotDate() == null ? null : row.getSnapshotDate().toString());
        vo.setStageStartedAt(row.getStageStartedAt() == null ? null : row.getStageStartedAt().format(TS));
        vo.setCash(row.getCash());
        vo.setMarketValue(row.getMarketValue());
        vo.setEquity(row.getEquity());
        vo.setBenchmarkSymbol(row.getBenchmarkSymbol());
        vo.setBenchmarkClose(row.getBenchmarkClose());
        if (row.getUpdatedAt() != null) {
            vo.setUpdatedAt(row.getUpdatedAt().format(TS));
        } else if (row.getCreatedAt() != null) {
            vo.setUpdatedAt(row.getCreatedAt().format(TS));
        }
        return vo;
    }

    private static BigDecimal scale4(BigDecimal v) {
        return v == null ? null : v.setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private record FillRow(LocalDate date, BigDecimal notional, BigDecimal fee) {
    }
}
