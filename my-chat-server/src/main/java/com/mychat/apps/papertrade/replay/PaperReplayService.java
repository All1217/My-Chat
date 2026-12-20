package com.mychat.apps.papertrade.replay;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.performance.PaperPerformanceSettingsService;
import com.mychat.apps.papertrade.performance.entity.po.PaperPerformanceSettings;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformancePointVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.RunInput;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.SymbolData;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.VariantInput;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.VariantResult;
import com.mychat.apps.papertrade.replay.entity.dto.PaperReplayRequest;
import com.mychat.apps.papertrade.replay.entity.dto.PaperReplayVariantRequest;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayFill;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayRun;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplaySnapshot;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayVariant;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayFillVO;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayParams;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayRunVO;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayVariantDetailVO;
import com.mychat.apps.papertrade.replay.entity.vo.PaperReplayVariantVO;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayFillMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayRunMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplaySnapshotMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayVariantMapper;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiSubmitVO;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 历史回放：提交、异步执行、结果查询与删除。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperReplayService {

    public static final String JOB_TYPE = "paper_trade_replay";
    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter NAME_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final LocalTime READY_TIME = LocalTime.of(15, 5);
    private static final int MAX_SYMBOLS = 10;
    private static final int MAX_VARIANTS = 4;

    private final PaperReplayRunMapper runMapper;
    private final PaperReplayVariantMapper variantMapper;
    private final PaperReplaySnapshotMapper snapshotMapper;
    private final PaperReplayFillMapper fillMapper;
    private final PaperReplayEngine engine;
    private final PaperReplayStore store;
    private final MarketQuoteClient quoteClient;
    private final PaperPerformanceSettingsService settingsService;
    private final PaperTradeService tradeService;
    private final PaperTradeProperties properties;
    private final PaperRunLifecycle lifecycle;
    private final AsyncJobService asyncJobService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 校验并提交一轮回放。 */
    @Transactional
    public PaperAiSubmitVO submit(PaperReplayRequest req) {
        if (!properties.isReplayEnabled()) {
            throw new IllegalStateException("历史回放功能已关闭");
        }
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        List<String> symbols = normalizeSymbols(req.getSymbols());
        LocalDate start = req.getStartDate();
        LocalDate end = req.getEndDate();
        LocalDate today = LocalDate.now(CN_ZONE);
        if (start == null || end == null || start.isAfter(end)) {
            throw new IllegalArgumentException("回放开始日期不能晚于结束日期");
        }
        if (end.isAfter(today)) {
            throw new IllegalArgumentException("回放结束日期不能晚于今天");
        }
        if (start.isBefore(today.minusYears(3))) {
            throw new IllegalArgumentException("回放区间超出最近 3 年日 K 数据范围");
        }
        BigDecimal initialCash = req.getInitialCash();
        if (initialCash == null) {
            initialCash = tradeService.requireAccount().getInitialCash();
        }
        if (initialCash == null || initialCash.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("初始资金必须大于 0");
        }
        if (initialCash.compareTo(new BigDecimal("1000000000")) > 0) {
            throw new IllegalArgumentException("初始资金过大（上限 10 亿）");
        }
        List<VariantRow> variants = normalizeVariants(req.getVariants());
        lifecycle.requireNoActive(runMapper, q -> q.in(PaperReplayRun::getStatus,
                PaperRunLifecycle.activeStatuses(PaperReplayRun.STATUS_PENDING, PaperReplayRun.STATUS_RUNNING)));
        PaperPerformanceSettings cfg = settingsService.requireSettings();
        ResolvedSymbol bench = MarketSymbolParser.parse(cfg.getBenchmarkSymbol());
        if (!bench.cn()) {
            throw new IllegalArgumentException("业绩基准暂只支持 A 股指数或 ETF");
        }
        String name = StringUtils.hasText(req.getName())
                ? req.getName().trim() : "策略回放 " + LocalDateTime.now(CN_ZONE).format(NAME_TS);
        if (name.length() > 120) {
            name = name.substring(0, 120);
        }
        PaperReplayRun run = new PaperReplayRun();
        run.setId(UUID.randomUUID().toString().replace("-", ""));
        run.setName(name);
        run.setStatus(PaperReplayRun.STATUS_PENDING);
        run.setSymbolsJson(writeJson(symbols));
        run.setBenchmarkSymbol(cfg.getBenchmarkSymbol());
        run.setStartDate(start);
        run.setEndDate(end);
        run.setInitialCash(initialCash.setScale(4, RoundingMode.HALF_UP));
        run.setSampleCutoffDate(cfg.getSampleCutoffDate());
        run.setCreatedAt(LocalDateTime.now());
        try {
            runMapper.insert(run);
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("已有进行中的回放，请等待结束后再提交");
        }
        for (VariantRow vr : variants) {
            PaperReplayVariant row = new PaperReplayVariant();
            row.setId(UUID.randomUUID().toString().replace("-", ""));
            row.setRunId(run.getId());
            row.setLabel(vr.label());
            row.setParamsJson(writeJson(vr.params()));
            row.setCreatedAt(LocalDateTime.now());
            variantMapper.insert(row);
        }
        AsyncJobVO job = asyncJobService.submit(JOB_TYPE, "策略回放: " + name, run.getId(), null, true);
        run.setJobId(job.getId());
        runMapper.updateById(run);
        PaperAiSubmitVO vo = new PaperAiSubmitVO();
        vo.setRunId(run.getId());
        vo.setJobId(job.getId());
        vo.setStatus(run.getStatus());
        return vo;
    }

    /** 异步任务入口。 */
    public void run(String runId) throws Exception {
        if (!StringUtils.hasText(runId)) {
            throw new IllegalArgumentException("paper_trade_replay 缺少 refId");
        }
        PaperReplayRun run = runMapper.selectById(runId.trim());
        if (run == null) {
            throw new IllegalArgumentException("回放运行不存在");
        }
        boolean marked = lifecycle.tryMarkRunning(runMapper, u -> u
                .eq(PaperReplayRun::getId, runId.trim())
                .eq(PaperReplayRun::getStatus, PaperReplayRun.STATUS_PENDING)
                .set(PaperReplayRun::getStatus, PaperReplayRun.STATUS_RUNNING));
        if (!marked) {
            log.info("回放已非 PENDING，跳过 runId={}", runId);
            return;
        }
        run.setStatus(PaperReplayRun.STATUS_RUNNING);
        try {
            if (!properties.isReplayEnabled()) {
                throw new IllegalStateException("历史回放功能已关闭");
            }
            execute(run);
        } catch (Exception e) {
            run.setStatus(PaperReplayRun.STATUS_FAILED);
            run.setErrorMessage(clip(e.getMessage(), 1000));
            run.setFinishedAt(LocalDateTime.now());
            runMapper.updateById(run);
            log.warn("历史回放失败 runId={}: {}", runId, e.getMessage());
            throw e;
        }
    }

    private void execute(PaperReplayRun run) throws Exception {
        List<String> symbols = readSymbols(run.getSymbolsJson());
        LocalDateTime nowCn = LocalDateTime.now(CN_ZONE);
        LocalDate today = nowCn.toLocalDate();
        LocalDate effectiveEnd = run.getEndDate();
        List<SymbolData> symbolData = new ArrayList<>();
        for (String symbol : symbols) {
            MarketQuoteVO quote = quoteClient.fetch(symbol, "3Y");
            List<KlinePointVO> bars = completedBars(quote, effectiveEnd, today, nowCn);
            boolean hasInRange = bars.stream().map(PaperReplayService::parseDate)
                    .anyMatch(d -> d != null && !d.isBefore(run.getStartDate())
                            && !d.isAfter(effectiveEnd));
            if (bars.isEmpty() || !hasInRange) {
                throw new IllegalArgumentException("标的在回放区间内没有有效已收盘日 K: " + symbol);
            }
            symbolData.add(new SymbolData(symbol, bars, quote.getVolumeMultiplier()));
        }
        MarketQuoteVO benchQuote = quoteClient.fetch(run.getBenchmarkSymbol(), "3Y");
        List<KlinePointVO> benchBars = completedBars(benchQuote, effectiveEnd, today, nowCn);
        if (benchBars.isEmpty()) {
            throw new IllegalArgumentException("基准行情不可用: " + run.getBenchmarkSymbol());
        }
        List<PaperReplayVariant> variants = variantMapper.selectList(
                new LambdaQueryWrapper<PaperReplayVariant>()
                        .eq(PaperReplayVariant::getRunId, run.getId())
                        .orderByAsc(PaperReplayVariant::getCreatedAt)
                        .orderByAsc(PaperReplayVariant::getId));
        List<VariantInput> inputs = new ArrayList<>();
        for (PaperReplayVariant v : variants) {
            inputs.add(new VariantInput(v.getLabel(), objectMapper.readValue(v.getParamsJson(), PaperReplayParams.class)));
        }
        PaperPerformanceSettings cfg = settingsService.requireSettings();
        BigDecimal rf = cfg.getRiskFreeRate() == null ? BigDecimal.ZERO : cfg.getRiskFreeRate();
        RunInput input = new RunInput(symbolData, benchBars, run.getStartDate(), effectiveEnd,
                run.getInitialCash(), run.getSampleCutoffDate(), rf, inputs);
        List<VariantResult> results = engine.run(input);
        store.saveResult(run, variants, results);
        log.info("历史回放完成 runId={} symbols={} variants={}", run.getId(), symbols.size(), variants.size());
    }

    /** 回放列表（新→旧）。 */
    public List<PaperReplayRunVO> list(int limit) {
        int n = Math.max(1, Math.min(100, limit));
        List<PaperReplayRun> runs = runMapper.selectList(new LambdaQueryWrapper<PaperReplayRun>()
                .orderByDesc(PaperReplayRun::getCreatedAt)
                .last("LIMIT " + n));
        List<PaperReplayRunVO> out = new ArrayList<>();
        for (PaperReplayRun run : runs) {
            out.add(toRunVo(run, variantsOf(run.getId())));
        }
        return out;
    }

    /** 运行详情（含参数组摘要）。 */
    public PaperReplayRunVO getRun(String id) {
        PaperReplayRun run = requireRun(id);
        return toRunVo(run, variantsOf(run.getId()));
    }

    /** 参数组详情：曲线 + 成交。 */
    public PaperReplayVariantDetailVO getVariant(String runId, String variantId) {
        PaperReplayRun run = requireRun(runId);
        PaperReplayVariant variant = variantMapper.selectById(variantId);
        if (variant == null || !run.getId().equals(variant.getRunId())) {
            throw new IllegalArgumentException("回放参数组不存在");
        }
        PaperReplayVariantDetailVO detail = new PaperReplayVariantDetailVO();
        detail.setVariant(toVariantVo(variant));
        List<PaperReplaySnapshot> snaps = snapshotMapper.selectList(
                new LambdaQueryWrapper<PaperReplaySnapshot>()
                        .eq(PaperReplaySnapshot::getVariantId, variantId)
                        .orderByAsc(PaperReplaySnapshot::getTradeDate));
        List<PaperPerformancePointVO> series = new ArrayList<>();
        for (PaperReplaySnapshot s : snaps) {
            PaperPerformancePointVO p = new PaperPerformancePointVO();
            p.setDate(s.getTradeDate().toString());
            p.setCash(s.getCash());
            p.setMarketValue(s.getMarketValue());
            p.setEquity(s.getEquity());
            p.setBenchmarkClose(s.getBenchmarkClose());
            p.setEquityIndex(s.getEquityIndex());
            p.setBenchmarkIndex(s.getBenchmarkIndex());
            p.setDrawdown(s.getDrawdown());
            p.setInSample(s.getInSample());
            series.add(p);
        }
        detail.setSeries(series);
        List<PaperReplayFill> fills = fillMapper.selectList(new LambdaQueryWrapper<PaperReplayFill>()
                .eq(PaperReplayFill::getVariantId, variantId)
                .orderByAsc(PaperReplayFill::getTradeDate)
                .orderByAsc(PaperReplayFill::getCreatedAt));
        List<PaperReplayFillVO> fillVos = new ArrayList<>();
        for (PaperReplayFill f : fills) {
            PaperReplayFillVO vo = new PaperReplayFillVO();
            vo.setId(f.getId());
            vo.setTradeDate(f.getTradeDate() == null ? null : f.getTradeDate().toString());
            vo.setSide(f.getSide());
            vo.setSymbol(f.getSymbol());
            vo.setQty(f.getQty());
            vo.setOpenPrice(f.getOpenPrice());
            vo.setFillPrice(f.getFillPrice());
            vo.setCommission(f.getCommission());
            vo.setStampDuty(f.getStampDuty());
            vo.setTransferFee(f.getTransferFee());
            vo.setTotalFee(f.getTotalFee());
            vo.setRealizedPnl(f.getRealizedPnl());
            vo.setExitReason(f.getExitReason());
            fillVos.add(vo);
        }
        detail.setFills(fillVos);
        return detail;
    }

    /** 删除回放及明细；运行中拒绝。 */
    @Transactional
    public void delete(String id) {
        PaperReplayRun run = requireRun(id);
        if (PaperReplayRun.STATUS_RUNNING.equals(run.getStatus())
                || PaperReplayRun.STATUS_PENDING.equals(run.getStatus())) {
            throw new IllegalStateException("回放未结束或运行中，不能删除");
        }
        int deleted = runMapper.deleteFinished(id);
        if (deleted == 0) {
            throw new IllegalStateException("回放状态已变化，取消失败");
        }
        fillMapper.delete(new LambdaQueryWrapper<PaperReplayFill>().eq(PaperReplayFill::getRunId, id));
        snapshotMapper.delete(new LambdaQueryWrapper<PaperReplaySnapshot>().eq(PaperReplaySnapshot::getRunId, id));
        variantMapper.delete(new LambdaQueryWrapper<PaperReplayVariant>().eq(PaperReplayVariant::getRunId, id));
    }

    /** 应用启动时把上次进程残留的 PENDING/RUNNING 回放置为失败，解除活动占用。 */
    @Transactional
    public int recoverStaleRuns() {
        List<PaperReplayRun> active = runMapper.selectList(new LambdaQueryWrapper<PaperReplayRun>()
                .in(PaperReplayRun::getStatus, PaperReplayRun.STATUS_PENDING, PaperReplayRun.STATUS_RUNNING));
        int count = 0;
        for (PaperReplayRun run : active) {
            run.setStatus(PaperReplayRun.STATUS_FAILED);
            run.setErrorMessage("应用重启，回放已终止，请重新提交");
            run.setFinishedAt(LocalDateTime.now());
            runMapper.updateById(run);
            count++;
        }
        if (count > 0) {
            log.warn("启动恢复：终止残留回放 {} 条", count);
        }
        return count;
    }

    private PaperReplayRun requireRun(String id) {
        PaperReplayRun run = StringUtils.hasText(id) ? runMapper.selectById(id.trim()) : null;
        if (run == null) {
            throw new IllegalArgumentException("回放运行不存在");
        }
        return run;
    }

    private List<PaperReplayVariant> variantsOf(String runId) {
        return variantMapper.selectList(new LambdaQueryWrapper<PaperReplayVariant>()
                .eq(PaperReplayVariant::getRunId, runId)
                .orderByAsc(PaperReplayVariant::getCreatedAt)
                .orderByAsc(PaperReplayVariant::getId));
    }

    private PaperReplayRunVO toRunVo(PaperReplayRun run, List<PaperReplayVariant> variants) {
        PaperReplayRunVO vo = new PaperReplayRunVO();
        vo.setId(run.getId());
        vo.setName(run.getName());
        vo.setStatus(run.getStatus());
        vo.setSymbols(readSymbols(run.getSymbolsJson()));
        vo.setBenchmarkSymbol(run.getBenchmarkSymbol());
        vo.setStartDate(run.getStartDate() == null ? null : run.getStartDate().toString());
        vo.setEndDate(run.getEndDate() == null ? null : run.getEndDate().toString());
        vo.setInitialCash(run.getInitialCash());
        vo.setSampleCutoffDate(run.getSampleCutoffDate() == null ? null : run.getSampleCutoffDate().toString());
        vo.setJobId(run.getJobId());
        vo.setErrorMessage(run.getErrorMessage());
        if (run.getCreatedAt() != null) {
            vo.setCreatedAt(run.getCreatedAt().format(TS));
        }
        if (run.getFinishedAt() != null) {
            vo.setFinishedAt(run.getFinishedAt().format(TS));
        }
        List<PaperReplayVariantVO> vVos = new ArrayList<>();
        for (PaperReplayVariant v : variants) {
            vVos.add(toVariantVo(v));
        }
        vo.setVariants(vVos);
        return vo;
    }

    private PaperReplayVariantVO toVariantVo(PaperReplayVariant v) {
        PaperReplayVariantVO vo = new PaperReplayVariantVO();
        vo.setId(v.getId());
        vo.setLabel(v.getLabel());
        try {
            vo.setParams(objectMapper.readValue(v.getParamsJson(), PaperReplayParams.class));
        } catch (Exception e) {
            vo.setParams(new PaperReplayParams());
        }
        vo.setFinalEquity(v.getFinalEquity());
        vo.setMetrics(metrics(v, true));
        vo.setRoundTripCount(v.getRoundTripCount());
        vo.setWinRate(v.getWinRate());
        vo.setPayoffRatio(v.getPayoffRatio());
        vo.setAvgHoldDays(v.getAvgHoldDays());
        vo.setInSample(sampleMetrics(v, true));
        vo.setOutSample(sampleMetrics(v, false));
        return vo;
    }

    private static PerformanceMetricsVO metrics(PaperReplayVariant v, boolean overall) {
        PerformanceMetricsVO m = new PerformanceMetricsVO();
        m.setTwr(v.getTwr());
        m.setBenchmarkReturn(v.getBenchmarkReturn());
        m.setExcessReturn(v.getExcessReturn());
        m.setSharpe(v.getSharpe());
        m.setVolatility(v.getVolatility());
        m.setMaxDrawdown(v.getMaxDrawdown());
        m.setTurnoverRate(v.getTurnoverRate());
        m.setCostRatio(v.getCostRatio());
        m.setTotalFee(v.getTotalFee());
        m.setTotalTradedNotional(v.getTotalTradedNotional());
        m.setSnapshotCount(v.getSnapshotCount());
        return m;
    }

    private static PerformanceMetricsVO sampleMetrics(PaperReplayVariant v, boolean in) {
        PerformanceMetricsVO m = new PerformanceMetricsVO();
        if (in) {
            m.setTwr(v.getInSampleTwr());
            m.setBenchmarkReturn(v.getInSampleBenchmarkReturn());
            m.setExcessReturn(v.getInSampleExcessReturn());
            m.setSharpe(v.getInSampleSharpe());
            m.setMaxDrawdown(v.getInSampleMaxDrawdown());
        } else {
            m.setTwr(v.getOutSampleTwr());
            m.setBenchmarkReturn(v.getOutSampleBenchmarkReturn());
            m.setExcessReturn(v.getOutSampleExcessReturn());
            m.setSharpe(v.getOutSampleSharpe());
            m.setMaxDrawdown(v.getOutSampleMaxDrawdown());
        }
        return m;
    }

    private List<String> normalizeSymbols(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("请至少输入 1 个标的代码");
        }
        Set<String> seen = new HashSet<>();
        List<String> out = new ArrayList<>();
        for (String s : raw) {
            if (!StringUtils.hasText(s)) {
                continue;
            }
            ResolvedSymbol rs = MarketSymbolParser.parse(s.trim());
            if (!rs.cn()) {
                throw new IllegalArgumentException("历史回放暂只支持 A 股/ETF 代码: " + s);
            }
            if (seen.add(rs.symbol())) {
                out.add(rs.symbol());
            }
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("请至少输入 1 个标的代码");
        }
        if (out.size() > MAX_SYMBOLS) {
            throw new IllegalArgumentException("回放最多支持 10 个标的");
        }
        return out;
    }

    private List<VariantRow> normalizeVariants(List<PaperReplayVariantRequest> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("请至少配置 1 组回放参数");
        }
        if (raw.size() > MAX_VARIANTS) {
            throw new IllegalArgumentException("回放最多支持 4 组参数");
        }
        Set<String> labels = new HashSet<>();
        List<VariantRow> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            PaperReplayVariantRequest r = raw.get(i);
            if (r == null) {
                throw new IllegalArgumentException("参数组不能为空");
            }
            String label = StringUtils.hasText(r.getLabel()) ? r.getLabel().trim() : String.valueOf((char) ('A' + i));
            if (label.length() > 60) {
                throw new IllegalArgumentException("参数组标签过长");
            }
            if (!labels.add(label)) {
                throw new IllegalArgumentException("参数组标签不能重复: " + label);
            }
            PaperReplayParams p = new PaperReplayParams();
            if (r.getShortMa() != null) p.setShortMa(r.getShortMa());
            if (r.getLongMa() != null) p.setLongMa(r.getLongMa());
            if (r.getMaxPositions() != null) p.setMaxPositions(r.getMaxPositions());
            if (r.getPositionPct() != null) p.setPositionPct(r.getPositionPct());
            if (r.getTakeProfitPct() != null) p.setTakeProfitPct(r.getTakeProfitPct());
            if (r.getStopLossPct() != null) p.setStopLossPct(r.getStopLossPct());
            if (r.getMaxHoldBars() != null) p.setMaxHoldBars(r.getMaxHoldBars());
            if (r.getCooldownBars() != null) p.setCooldownBars(r.getCooldownBars());
            p.validate();
            out.add(new VariantRow(label, p));
        }
        return out;
    }

    /** 只保留已收盘日 K；今天需过 15:05。 */
    private static List<KlinePointVO> completedBars(MarketQuoteVO quote, LocalDate endDate,
                                                    LocalDate today, LocalDateTime nowCn) {
        List<KlinePointVO> out = new ArrayList<>();
        if (quote == null || quote.getHistory() == null) {
            return out;
        }
        for (KlinePointVO bar : quote.getHistory()) {
            LocalDate d = parseDate(bar);
            if (d == null || d.isAfter(endDate)) {
                continue;
            }
            if (d.equals(today) && nowCn.toLocalTime().isBefore(READY_TIME)) {
                continue;
            }
            if (d.isAfter(today)) {
                continue;
            }
            out.add(bar);
        }
        return out;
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

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("序列化回放参数失败");
        }
    }

    private List<String> readSymbols(String json) {
        try {
            if (!StringUtils.hasText(json)) {
                return List.of();
            }
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "回放执行失败";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private record VariantRow(String label, PaperReplayParams params) {
    }
}
