package com.mychat.apps.papertrade.risk;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.papertrade.ledger.PaperTradeCalendar;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.PaperRoundTripCalculator;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.risk.entity.po.PaperStageSummary;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperAccountVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.performance.PaperPerformanceService;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceReportVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.risk.mapper.PaperStageSummaryMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 阶段总结：指标计算、插入；枯竭重置由评估员在总结后调用。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperStageService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaperTradeService tradeService;
    private final PaperOrderMapper orderMapper;
    private final PaperStageSummaryMapper summaryMapper;
    private final PaperPerformanceService performanceService;
    private final PaperTradeFillMapper fillMapper;

    /** 最近一条总结正文；没有则返回 null。 */
    public String latestText() {
        PaperStageSummary latest = summaryMapper.selectOne(new LambdaQueryWrapper<PaperStageSummary>()
                .orderByDesc(PaperStageSummary::getCreatedAt)
                .last("LIMIT 1"));
        return latest == null ? null : latest.getSummaryText();
    }

    /** 把总结贴到账户视图上。 */
    public PaperAccountVO attachLatest(PaperAccountVO vo) {
        if (vo != null) {
            vo.setLatestSummary(latestText());
        }
        return vo;
    }

    /**
     * @deprecated 枯竭路径改由交易评估员总结后重置；保留兼容调用。
     */
    @Deprecated
    @Transactional
    public void summarizeAndReset(BigDecimal endEquity) {
        PaperStageSummary row = insertSummary(endEquity, null);
        tradeService.resetAccount();
        log.info("兼容路径阶段总结+重置 #{}", row.getStageNo());
    }

    /**
     * 计算指标并写入阶段总结。
     *
     * @param endEquity 结束权益；null 则用当前现金
     * @param aiSummary AI 叙述；空则用模板 render
     */
    @Transactional
    public PaperStageSummary insertSummary(BigDecimal endEquity, String aiSummary) {
        // 先尝试补最新净值快照，失败不影响总结落库
        performanceService.refreshSnapshotForEvaluation();
        PaperAccount account = tradeService.requireAccount();
        List<PaperOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<PaperOrder>()
                .eq(PaperOrder::getAccountId, account.getId())
                .orderByAsc(PaperOrder::getCreatedAt));
        List<PaperTradeFill> fills = fillMapper.selectList(new LambdaQueryWrapper<PaperTradeFill>()
                .eq(PaperTradeFill::getAccountId, account.getId())
                .orderByAsc(PaperTradeFill::getTradeDate)
                .orderByAsc(PaperTradeFill::getCreatedAt)
                .orderByAsc(PaperTradeFill::getId));
        PaperPerformanceReportVO perf = null;
        try {
            perf = performanceService.report();
        } catch (Exception e) {
            log.warn("阶段总结读取业绩指标失败，使用既有统计: {}", e.getMessage());
        }
        PaperStageSummary row = build(account, orders, fills,
                endEquity == null ? account.getCash() : endEquity, perf);
        if (StringUtils.hasText(aiSummary)) {
            row.setSummaryText(aiSummary.trim());
        }
        summaryMapper.insert(row);
        log.info("阶段总结 #{} trades={} equity={}", row.getStageNo(), row.getTradeCount(), row.getEndEquity());
        return row;
    }

    /** 仅重置账本（评估员在总结后调用）。 */
    @Transactional
    public void resetAccountOnly() {
        tradeService.resetAccount();
    }

    private PaperStageSummary build(PaperAccount account, List<PaperOrder> orders, List<PaperTradeFill> fills,
                                    BigDecimal endEquity, PaperPerformanceReportVO perf) {
        List<PaperOrder> sells = new ArrayList<>();
        BigDecimal orderFee = BigDecimal.ZERO;
        Map<String, Integer> sources = new LinkedHashMap<>();
        Map<String, LocalDateTime> opened = new LinkedHashMap<>();
        List<Integer> holdDays = new ArrayList<>();
        BigDecimal winSum = BigDecimal.ZERO;
        BigDecimal lossSum = BigDecimal.ZERO;
        int wins = 0;
        int losses = 0;
        for (PaperOrder order : orders) {
            if (order.getFee() != null) {
                orderFee = orderFee.add(order.getFee());
            }
            if (!PaperOrder.STATUS_FILLED.equals(order.getStatus())) {
                continue;
            }
            if (PaperOrder.SIDE_BUY.equals(order.getSide())) {
                opened.putIfAbsent(order.getSymbol(), order.getCreatedAt());
                continue;
            }
            sells.add(order);
            String reason = order.getExitReason() == null ? "UNKNOWN" : order.getExitReason();
            sources.merge(reason, 1, Integer::sum);
            BigDecimal pnl = order.getRealizedPnl();
            if (pnl != null && pnl.compareTo(BigDecimal.ZERO) > 0) {
                wins++;
                winSum = winSum.add(pnl);
            } else if (pnl != null && pnl.compareTo(BigDecimal.ZERO) < 0) {
                losses++;
                lossSum = lossSum.add(pnl.abs());
            }
            LocalDateTime openAt = opened.remove(order.getSymbol());
            if (openAt != null && order.getCreatedAt() != null) {
                holdDays.add(PaperTradeCalendar.weekdaysSince(openAt.toLocalDate(), order.getCreatedAt().toLocalDate()));
            }
        }
        int stageNo = nextStageNo();
        BigDecimal winRate = sells.isEmpty() ? null
                : BigDecimal.valueOf(wins).divide(BigDecimal.valueOf(sells.size()), 6, RoundingMode.HALF_UP);
        BigDecimal payoff = losses == 0 || wins == 0 ? null
                : winSum.divide(BigDecimal.valueOf(wins), 6, RoundingMode.HALF_UP)
                .divide(lossSum.divide(BigDecimal.valueOf(losses), 6, RoundingMode.HALF_UP), 6, RoundingMode.HALF_UP);
        BigDecimal avgHold = holdDays.isEmpty() ? null : BigDecimal.valueOf(
                holdDays.stream().mapToInt(Integer::intValue).average().orElse(0))
                .setScale(2, RoundingMode.HALF_UP);
        // 有逐笔成交时按 FIFO 完整买卖回合统计；旧阶段无成交则回退订单口径
        int tradeCount = sells.size();
        BigDecimal totalFee = orderFee;
        if (fills != null && !fills.isEmpty()) {
            Map<String, String> exitByOrder = new LinkedHashMap<>();
            for (PaperOrder o : orders) {
                if (o.getId() != null) {
                    exitByOrder.put(o.getId(), o.getExitReason());
                }
            }
            List<PaperRoundTripCalculator.Fill> rtFills = new ArrayList<>();
            BigDecimal fillFee = BigDecimal.ZERO;
            for (PaperTradeFill f : fills) {
                if (f.getTradeDate() == null || f.getSymbol() == null || f.getQty() == null
                        || f.getFillPrice() == null) {
                    continue;
                }
                BigDecimal fee = f.getTotalFee() == null ? BigDecimal.ZERO : f.getTotalFee();
                fillFee = fillFee.add(fee);
                rtFills.add(new PaperRoundTripCalculator.Fill(f.getTradeDate(), f.getSymbol(),
                        f.getSide(), f.getQty(), f.getFillPrice(), fee,
                        "SELL".equalsIgnoreCase(f.getSide()) ? exitByOrder.get(f.getOrderId()) : null));
            }
            PaperRoundTripCalculator.Summary rt = PaperRoundTripCalculator.calculate(rtFills);
            totalFee = fillFee;
            int sellQty = 0;
            for (PaperRoundTripCalculator.Fill f : rtFills) {
                if ("SELL".equalsIgnoreCase(f.side())) {
                    sellQty += f.qty();
                }
            }
            int matchedQty = rt.details().stream().mapToInt(PaperRoundTripCalculator.RoundTrip::qty).sum();
            if (matchedQty < sellQty) {
                // 公司行为（送转/拆股/配股）会改变持仓数量但不产生成交，FIFO 无法完整匹配时回退订单口径
                log.warn("阶段回合统计 FIFO 未完全匹配（sellQty={} matched={}），回退订单口径",
                        sellQty, matchedQty);
            } else {
                tradeCount = rt.roundTrips();
                winRate = rt.winRate();
                payoff = rt.payoffRatio();
                avgHold = rt.avgHoldDays();
            }
        }
        LocalDateTime now = LocalDateTime.now();
        PaperStageSummary row = new PaperStageSummary();
        row.setId(UUID.randomUUID().toString().replace("-", ""));
        row.setStageNo(stageNo);
        row.setStartedAt(account.getStageStartedAt());
        row.setEndedAt(now);
        row.setStartCash(account.getInitialCash() == null ? BigDecimal.ZERO : account.getInitialCash());
        row.setEndEquity(endEquity.setScale(4, RoundingMode.HALF_UP));
        row.setTradeCount(tradeCount);
        row.setWinRate(winRate);
        row.setPayoffRatio(payoff);
        row.setMaxDrawdown(account.getMaxDrawdown() == null ? BigDecimal.ZERO : account.getMaxDrawdown());
        row.setAvgHoldDays(avgHold);
        row.setTotalFee(totalFee.setScale(4, RoundingMode.HALF_UP));
        row.setLossSources(sources.toString());
        applyPerformance(row, perf);
        row.setSummaryText(render(row, sources));
        return row;
    }

    /** 把业绩报告写入阶段总结；无快照时保留旧统计。 */
    private static void applyPerformance(PaperStageSummary row, PaperPerformanceReportVO perf) {
        if (perf == null) {
            return;
        }
        row.setBenchmarkSymbol(perf.getBenchmarkSymbol());
        row.setSnapshotCount(perf.getSnapshotCount());
        if (perf.getSampleCutoffDate() != null) {
            row.setSampleCutoffDate(java.time.LocalDate.parse(perf.getSampleCutoffDate()));
        }
        PerformanceMetricsVO m = perf.getMetrics();
        if (m != null) {
            row.setTwr(m.getTwr());
            row.setBenchmarkReturn(m.getBenchmarkReturn());
            row.setExcessReturn(m.getExcessReturn());
            row.setSharpe(m.getSharpe());
            row.setVolatility(m.getVolatility());
            row.setMaxDrawdown(m.getMaxDrawdown() == null ? row.getMaxDrawdown() : m.getMaxDrawdown());
            row.setTurnoverRate(m.getTurnoverRate());
            row.setCostRatio(m.getCostRatio());
            row.setTotalTradedNotional(m.getTotalTradedNotional());
            if (m.getTotalFee() != null) {
                row.setTotalFee(m.getTotalFee());
            }
        }
        PerformanceMetricsVO in = perf.getInSample();
        if (in != null) {
            row.setInSampleTwr(in.getTwr());
            row.setInSampleBenchmarkReturn(in.getBenchmarkReturn());
            row.setInSampleExcessReturn(in.getExcessReturn());
            row.setInSampleSharpe(in.getSharpe());
            row.setInSampleMaxDrawdown(in.getMaxDrawdown());
        }
        PerformanceMetricsVO out = perf.getOutSample();
        if (out != null) {
            row.setOutSampleTwr(out.getTwr());
            row.setOutSampleBenchmarkReturn(out.getBenchmarkReturn());
            row.setOutSampleExcessReturn(out.getExcessReturn());
            row.setOutSampleSharpe(out.getSharpe());
            row.setOutSampleMaxDrawdown(out.getMaxDrawdown());
        }
    }

    private int nextStageNo() {
        PaperStageSummary latest = summaryMapper.selectOne(new LambdaQueryWrapper<PaperStageSummary>()
                .orderByDesc(PaperStageSummary::getStageNo)
                .last("LIMIT 1"));
        return latest == null || latest.getStageNo() == null ? 1 : latest.getStageNo() + 1;
    }

    private static String render(PaperStageSummary row, Map<String, Integer> sources) {
        String started = row.getStartedAt() == null ? "未知" : row.getStartedAt().format(TS);
        String ended = row.getEndedAt().format(TS);
        String win = row.getWinRate() == null ? "无平仓" : row.getWinRate().toPlainString();
        String payoff = row.getPayoffRatio() == null ? "无法计算" : row.getPayoffRatio().toPlainString();
        String hold = row.getAvgHoldDays() == null ? "无" : row.getAvgHoldDays().toPlainString();
        String base = """
                阶段%d %s 至 %s。起始资金 %s，结束权益 %s。完整回合 %d 笔，胜率 %s，盈亏比 %s，最大回撤 %s，平均持有工作日 %s，费用合计 %s（滑点按 0 计）。出场原因 %s。
                """.formatted(
                row.getStageNo(),
                started,
                ended,
                row.getStartCash().toPlainString(),
                row.getEndEquity().toPlainString(),
                row.getTradeCount(),
                win,
                payoff,
                row.getMaxDrawdown().toPlainString(),
                hold,
                row.getTotalFee().toPlainString(),
                sources.isEmpty() ? "无" : sources.toString()
        ).trim();
        if (row.getTwr() == null) {
            return base;
        }
        StringBuilder perf = new StringBuilder(base)
                .append(" 业绩：TWR ").append(pct(row.getTwr()))
                .append("，基准 ").append(row.getBenchmarkSymbol() == null ? "—" : row.getBenchmarkSymbol())
                .append(" ").append(pct(row.getBenchmarkReturn()))
                .append("，超额 ").append(pct(row.getExcessReturn()))
                .append("，夏普 ").append(row.getSharpe() == null ? "—" : row.getSharpe().toPlainString())
                .append("，波动 ").append(pct(row.getVolatility()))
                .append("，换手 ").append(pct(row.getTurnoverRate()))
                .append("，成本占比 ").append(pct(row.getCostRatio()))
                .append("。");
        if (row.getSampleCutoffDate() != null) {
            perf.append(" 样本切线 ").append(row.getSampleCutoffDate())
                    .append("：样本内 ").append(pct(row.getInSampleTwr()))
                    .append(" / 基准 ").append(pct(row.getInSampleBenchmarkReturn()))
                    .append("；样本外 ").append(pct(row.getOutSampleTwr()))
                    .append(" / 基准 ").append(pct(row.getOutSampleBenchmarkReturn())).append("。");
        }
        return perf.toString();
    }

    private static String pct(BigDecimal ratio) {
        if (ratio == null) {
            return "—";
        }
        return ratio.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }
}
