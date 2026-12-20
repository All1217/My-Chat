package com.mychat.apps.papertrade.analysis;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.analysis.PaperDipSignalEvaluator.DipEvaluation;
import com.mychat.apps.papertrade.analysis.PaperDipSignalEvaluator.DipLayer;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistAnalysisRun;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistItem;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistSignal;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistAnalysisRunVO;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistLatestVO;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistSignalVO;
import com.mychat.apps.papertrade.analysis.mapper.PaperWatchlistAnalysisRunMapper;
import com.mychat.apps.papertrade.analysis.mapper.PaperWatchlistSignalMapper;
import com.mychat.apps.papertrade.mail.PaperMailService;
import com.mychat.apps.papertrade.schedule.PaperScheduleService;
import com.mychat.apps.papertrade.schedule.entity.po.PaperScheduleSettings;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiSubmitVO;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 自选股低点分析：无 LLM，计算四层信号、按 3/4 阈值落库并发邮件。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperDipAnalysisService {

    public static final String JOB_TYPE = "paper_watchlist_dip_analysis";
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");
    private static final TypeReference<List<DipLayer>> LAYER_LIST = new TypeReference<>() {
    };

    private final PaperWatchlistService watchlistService;
    private final PaperDipSignalEvaluator evaluator;
    private final PaperWatchlistAnalysisRunMapper runMapper;
    private final PaperWatchlistSignalMapper signalMapper;
    private final MarketQuoteClient quoteClient;
    private final AsyncJobService asyncJobService;
    private final PaperRunLifecycle lifecycle;
    private final PaperMailService mailService;
    private final PaperScheduleService scheduleService;
    private final ObjectMapper objectMapper;

    /** 提交一轮分析；已有活动轮次时拒绝，避免并发重复发信。 */
    @Transactional
    public PaperAiSubmitVO submitRun(String trigger) {
        lifecycle.requireNoActive(runMapper, q -> q.in(
                PaperWatchlistAnalysisRun::getStatus,
                PaperRunLifecycle.activeStatuses(
                        PaperWatchlistAnalysisRun.STATUS_PENDING,
                        PaperWatchlistAnalysisRun.STATUS_RUNNING)));
        PaperWatchlistAnalysisRun run = new PaperWatchlistAnalysisRun();
        run.setId(UUID.randomUUID().toString().replace("-", ""));
        run.setStatus(PaperWatchlistAnalysisRun.STATUS_PENDING);
        run.setTriggerType(StringUtils.hasText(trigger) ? trigger.trim() : PaperWatchlistAnalysisRun.TRIGGER_MANUAL);
        run.setAnalyzedCount(0);
        run.setTriggeredCount(0);
        runMapper.insert(run);

        AsyncJobVO job = asyncJobService.submit(JOB_TYPE, "自选股低点分析", run.getId(), null, true);
        run.setJobId(job.getId());
        runMapper.updateById(run);
        PaperAiSubmitVO vo = new PaperAiSubmitVO();
        vo.setRunId(run.getId());
        vo.setJobId(job.getId());
        vo.setStatus(run.getStatus());
        return vo;
    }

    /** JobHandler 入口。 */
    public void run(String runId) throws Exception {
        if (!StringUtils.hasText(runId)) {
            throw new IllegalArgumentException("paper_watchlist_dip_analysis 缺少 refId");
        }
        PaperWatchlistAnalysisRun run = runMapper.selectById(runId.trim());
        if (run == null) {
            throw new IllegalArgumentException("自选股低点分析轮次不存在");
        }
        boolean marked = lifecycle.tryMarkRunning(runMapper, u -> u
                .eq(PaperWatchlistAnalysisRun::getId, runId.trim())
                .eq(PaperWatchlistAnalysisRun::getStatus, PaperWatchlistAnalysisRun.STATUS_PENDING)
                .set(PaperWatchlistAnalysisRun::getStatus, PaperWatchlistAnalysisRun.STATUS_RUNNING));
        if (!marked) {
            log.info("低点分析轮次已非 PENDING，跳过重复执行 runId={} status={}", runId, run.getStatus());
            return;
        }
        run.setStatus(PaperWatchlistAnalysisRun.STATUS_RUNNING);
        try {
            execute(run);
        } catch (Exception e) {
            run.setStatus(PaperWatchlistAnalysisRun.STATUS_FAILED);
            run.setErrorMessage(clip(e.getMessage(), 1000));
            run.setFinishedAt(LocalDateTime.now());
            runMapper.updateById(run);
            throw e;
        }
    }

    /** 执行一轮：逐票计算、同日 upsert、汇总触发标的并只发一封邮件。 */
    private void execute(PaperWatchlistAnalysisRun run) throws Exception {
        List<PaperWatchlistItem> items = watchlistService.listEntities();
        List<String> errors = new ArrayList<>();
        if (items.isEmpty()) {
            run.setEmailStatus(PaperMailService.STATUS_SKIPPED);
            finishRun(run, 0, 0, errors);
            return;
        }
        LocalDateTime now = LocalDateTime.now(CN_ZONE);
        List<DipEvaluation> evaluations = new ArrayList<>();
        List<PaperWatchlistItem> evaluatedItems = new ArrayList<>();
        // 1. 拉取每只自选行情并计算；单票失败不拖垮整轮
        for (PaperWatchlistItem item : items) {
            try {
                MarketQuoteVO quote = quoteClient.fetch(item.getSymbol(), "1Y");
                DipEvaluation eval = evaluator.evaluate(quote, now);
                if (!StringUtils.hasText(eval.name())) {
                    eval = new DipEvaluation(eval.tradeDate(), item.getName(), eval.closePrice(),
                            eval.score(), eval.triggered(), eval.dataOk(), eval.dataNote(), eval.layers());
                }
                if (eval.tradeDate() == null) {
                    errors.add(item.getSymbol() + ":" + (eval.dataNote() == null ? "无有效行情" : eval.dataNote()));
                    continue;
                }
                evaluations.add(eval);
                evaluatedItems.add(item);
            } catch (Exception e) {
                errors.add(item.getSymbol() + ":" + clip(e.getMessage(), 120));
                log.warn("低点分析行情失败 symbol={}: {}", item.getSymbol(), e.getMessage());
            }
        }
        if (evaluations.isEmpty()) {
            run.setEmailStatus(PaperMailService.STATUS_SKIPPED);
            run.setErrorMessage(errors.isEmpty() ? "自选股暂无有效行情" : clip(String.join("；", errors), 1000));
            finishRun(run, 0, 0, errors);
            return;
        }
        // 2. 以本轮最新交易日为基准，早于该日的停牌/陈旧行情按数据问题处理
        LocalDate latestTradeDate = evaluations.stream()
                .map(DipEvaluation::tradeDate)
                .max(LocalDate::compareTo)
                .orElse(null);
        boolean staleMarket = latestTradeDate.isBefore(now.toLocalDate().minusDays(4));
        List<PaperWatchlistSignal> triggered = new ArrayList<>();
        for (int i = 0; i < evaluations.size(); i++) {
            DipEvaluation eval = evaluations.get(i);
            if (staleMarket) {
                eval = eval.withDataIssue("行情日期 " + latestTradeDate + " 已超过 4 天未更新，本轮不触发");
            } else if (eval.tradeDate().isBefore(latestTradeDate)) {
                eval = eval.withDataIssue("行情日期 " + eval.tradeDate() + " 早于本轮交易日 " + latestTradeDate);
            }
            PaperWatchlistSignal saved = upsertSignal(evaluatedItems.get(i), eval, now);
            if (Boolean.TRUE.equals(saved.getTriggered())) {
                triggered.add(saved);
            }
        }
        // 3. 只把尚未成功发信的触发标的合并成一封邮件
        List<PaperWatchlistSignal> pendingMail = triggered.stream()
                .filter(s -> !PaperMailService.STATUS_SENT.equals(s.getEmailStatus()))
                .toList();
        String emailStatus;
        if (pendingMail.isEmpty()) {
            emailStatus = PaperMailService.STATUS_SKIPPED;
        } else {
            PaperScheduleSettings settings = scheduleService.requireSettings();
            String subject = "模拟炒股 · 自选股低点提醒（" + latestTradeDate + "，" + pendingMail.size() + " 只）";
            String body = buildEmailBody(latestTradeDate, pendingMail);
            emailStatus = mailService.send(settings.getEvaluatorEmail(), subject, body);
            for (PaperWatchlistSignal signal : pendingMail) {
                signal.setEmailStatus(emailStatus);
                signal.setUpdatedAt(now);
                signalMapper.updateById(signal);
            }
        }
        run.setTradeDate(latestTradeDate);
        run.setEmailStatus(emailStatus);
        run.setErrorMessage(errors.isEmpty() ? null : clip(String.join("；", errors), 1000));
        finishRun(run, evaluations.size(), triggered.size(), errors);
    }

    /** 同一标的同一交易日 upsert；已成功发信的日期重跑不重复发送。 */
    private PaperWatchlistSignal upsertSignal(PaperWatchlistItem item, DipEvaluation eval, LocalDateTime now)
            throws Exception {
        PaperWatchlistSignal existing = signalMapper.selectOne(new LambdaQueryWrapper<PaperWatchlistSignal>()
                .eq(PaperWatchlistSignal::getSymbol, item.getSymbol())
                .eq(PaperWatchlistSignal::getTradeDate, eval.tradeDate())
                .last("LIMIT 1"));
        PaperWatchlistSignal signal = existing == null ? new PaperWatchlistSignal() : existing;
        if (existing == null) {
            signal.setId(UUID.randomUUID().toString().replace("-", ""));
        }
        signal.setSymbol(item.getSymbol());
        signal.setName(StringUtils.hasText(eval.name()) ? eval.name() : item.getName());
        signal.setTradeDate(eval.tradeDate());
        signal.setClosePrice(eval.closePrice() == null ? null
                : BigDecimal.valueOf(eval.closePrice()).setScale(4, RoundingMode.HALF_UP));
        signal.setScore(eval.score());
        signal.setLayersJson(objectMapper.writeValueAsString(eval.layers()));
        signal.setTriggered(eval.triggered());
        signal.setDataOk(eval.dataOk());
        signal.setDataNote(clip(eval.dataNote(), 500));
        if (existing == null || !eval.triggered()) {
            signal.setEmailStatus(null);
        } else if (existing.getEmailStatus() == null
                || !PaperMailService.STATUS_SENT.equals(existing.getEmailStatus())) {
            signal.setEmailStatus(null);
        }
        signal.setUpdatedAt(now);
        if (existing == null) {
            signalMapper.insert(signal);
        } else {
            signalMapper.updateById(signal);
        }
        return signal;
    }

    /** 回写轮次终态与统计 JSON。 */
    private void finishRun(PaperWatchlistAnalysisRun run, int analyzed, int triggered, List<String> errors)
            throws Exception {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("analyzed", analyzed);
        stats.put("triggered", triggered);
        stats.put("errors", errors);
        run.setAnalyzedCount(analyzed);
        run.setTriggeredCount(triggered);
        run.setStatsJson(objectMapper.writeValueAsString(stats));
        run.setStatus(PaperWatchlistAnalysisRun.STATUS_SUCCEEDED);
        run.setFinishedAt(LocalDateTime.now());
        runMapper.updateById(run);
    }

    /** 生成汇总邮件正文：只列触发标的与四层明细。 */
    private String buildEmailBody(LocalDate tradeDate, List<PaperWatchlistSignal> signals) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("模拟炒股 · 自选股低点提醒\n");
        sb.append("交易日：").append(tradeDate).append("\n");
        sb.append("触发规则：四层条件满足至少 3 层（3/4）\n\n");
        for (PaperWatchlistSignal signal : signals) {
            sb.append(signal.getSymbol()).append(' ').append(signal.getName())
                    .append("  收盘 ").append(plain(signal.getClosePrice()))
                    .append("  ").append(signal.getScore()).append("/4\n");
            List<DipLayer> layers = objectMapper.readValue(signal.getLayersJson(), LAYER_LIST);
            for (DipLayer layer : layers) {
                sb.append("  [").append(layer.passed() ? "通过" : "未通过").append("] ")
                        .append(layer.label()).append("：实际 ")
                        .append(plain(layer.value())).append(layer.unit() == null ? "" : layer.unit())
                        .append("，阈值 ").append(layer.threshold()).append('\n');
            }
            sb.append('\n');
        }
        sb.append("说明：本提醒由确定性日 K 规则生成，不调用大模型，仅供观察，不构成投资建议。\n");
        return sb.toString();
    }

    /** 最近一次成功分析结果与当前自选列表。 */
    public PaperWatchlistLatestVO latest() {
        PaperWatchlistLatestVO vo = new PaperWatchlistLatestVO();
        vo.setWatchlist(watchlistService.list());
        PaperWatchlistAnalysisRun latest = runMapper.selectOne(new LambdaQueryWrapper<PaperWatchlistAnalysisRun>()
                .eq(PaperWatchlistAnalysisRun::getStatus, PaperWatchlistAnalysisRun.STATUS_SUCCEEDED)
                .isNotNull(PaperWatchlistAnalysisRun::getTradeDate)
                .orderByDesc(PaperWatchlistAnalysisRun::getCreatedAt)
                .last("LIMIT 1"));
        if (latest == null) {
            return vo;
        }
        vo.setLatestRun(toRunVo(latest));
        if (latest.getTradeDate() == null) {
            return vo;
        }
        List<PaperWatchlistSignal> signals = signalMapper.selectList(new LambdaQueryWrapper<PaperWatchlistSignal>()
                .eq(PaperWatchlistSignal::getTradeDate, latest.getTradeDate())
                .orderByDesc(PaperWatchlistSignal::getTriggered)
                .orderByDesc(PaperWatchlistSignal::getScore)
                .orderByAsc(PaperWatchlistSignal::getSymbol));
        List<PaperWatchlistSignalVO> rows = new ArrayList<>();
        for (PaperWatchlistSignal signal : signals) {
            rows.add(toSignalVo(signal));
        }
        vo.setSignals(rows);
        return vo;
    }

    /** 查询单轮状态。 */
    public PaperWatchlistAnalysisRunVO getRun(String id) {
        PaperWatchlistAnalysisRun run = runMapper.selectById(id);
        if (run == null) {
            throw new IllegalArgumentException("自选股低点分析轮次不存在");
        }
        return toRunVo(run);
    }

    /** 信号实体转视图并解析层 JSON。 */
    private PaperWatchlistSignalVO toSignalVo(PaperWatchlistSignal row) {
        PaperWatchlistSignalVO vo = new PaperWatchlistSignalVO();
        vo.setSymbol(row.getSymbol());
        vo.setName(row.getName());
        vo.setTradeDate(row.getTradeDate() == null ? null : row.getTradeDate().toString());
        vo.setClosePrice(row.getClosePrice() == null ? null : row.getClosePrice().doubleValue());
        vo.setScore(row.getScore());
        vo.setTriggered(row.getTriggered());
        vo.setDataOk(row.getDataOk());
        vo.setDataNote(row.getDataNote());
        vo.setEmailStatus(row.getEmailStatus());
        if (StringUtils.hasText(row.getLayersJson())) {
            try {
                vo.setLayers(objectMapper.readValue(row.getLayersJson(), LAYER_LIST));
            } catch (Exception e) {
                log.warn("解析低点层 JSON 失败 symbol={}: {}", row.getSymbol(), e.getMessage());
            }
        }
        return vo;
    }

    /** 轮次实体转视图。 */
    private static PaperWatchlistAnalysisRunVO toRunVo(PaperWatchlistAnalysisRun row) {
        PaperWatchlistAnalysisRunVO vo = new PaperWatchlistAnalysisRunVO();
        vo.setId(row.getId());
        vo.setJobId(row.getJobId());
        vo.setStatus(row.getStatus());
        vo.setTriggerType(row.getTriggerType());
        vo.setTradeDate(row.getTradeDate() == null ? null : row.getTradeDate().toString());
        vo.setAnalyzedCount(row.getAnalyzedCount());
        vo.setTriggeredCount(row.getTriggeredCount());
        vo.setEmailStatus(row.getEmailStatus());
        vo.setStatsJson(row.getStatsJson());
        vo.setErrorMessage(row.getErrorMessage());
        if (row.getCreatedAt() != null) {
            vo.setCreatedAt(row.getCreatedAt().format(TS));
        }
        if (row.getFinishedAt() != null) {
            vo.setFinishedAt(row.getFinishedAt().format(TS));
        }
        return vo;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "--" : value.stripTrailingZeros().toPlainString();
    }

    private static String plain(Double value) {
        if (value == null || !Double.isFinite(value)) {
            return "--";
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
