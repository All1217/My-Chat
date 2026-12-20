package com.mychat.apps.papertrade.evaluator;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mychat.apps.papertrade.agent.PaperAgentRuntimeAdapter;
import com.mychat.apps.papertrade.agent.StageEvalBatch;
import com.mychat.apps.papertrade.evaluator.entity.po.PaperTradeEvaluatorRun;
import com.mychat.apps.papertrade.evaluator.mapper.PaperTradeEvaluatorRunMapper;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.mail.PaperMailService;
import com.mychat.apps.papertrade.performance.PaperPerformanceService;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceReportVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.research.entity.po.PaperResearchNote;
import com.mychat.apps.papertrade.research.entity.po.PaperResearchRun;
import com.mychat.apps.papertrade.research.mapper.PaperResearchNoteMapper;
import com.mychat.apps.papertrade.research.mapper.PaperResearchRunMapper;
import com.mychat.apps.papertrade.risk.PaperStageService;
import com.mychat.apps.papertrade.risk.entity.po.PaperStageSummary;
import com.mychat.apps.papertrade.risk.mapper.PaperStageSummaryMapper;
import com.mychat.apps.papertrade.schedule.PaperScheduleService;
import com.mychat.apps.papertrade.schedule.entity.po.PaperScheduleSettings;
import com.mychat.apps.papertrade.trader.PaperStrategyService;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiRun;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiSubmitVO;
import com.mychat.apps.papertrade.trader.entity.vo.PaperStrategyVO;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import com.mychat.apps.papertrade.trader.mapper.PaperAiRunMapper;
import com.mychat.apps.papertrade.workflow.PaperRunLifecycle;
import com.mychat.apps.papertrade.workflow.PaperWorkflowStep;
import com.mychat.apps.papertrade.workflow.PaperWorkflowTrace;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 交易评估员：周更或枯竭唤醒；写阶段总结、发信；枯竭时再重置。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperTradeEvaluatorService {

    public static final String JOB_TYPE = "paper_trade_evaluator";

    private final PaperTradeEvaluatorRunMapper runMapper;
    private final AsyncJobService asyncJobService;
    private final PaperRunLifecycle lifecycle;
    private final PaperStrategyService strategyService;
    private final PaperStageService stageService;
    private final PaperStageSummaryMapper stageSummaryMapper;
    private final PaperAiDecisionMapper decisionMapper;
    private final PaperAiRunMapper aiRunMapper;
    private final PaperResearchRunMapper researchRunMapper;
    private final PaperResearchNoteMapper noteMapper;
    private final PaperTradeService tradeService;
    private final PaperScheduleService scheduleService;
    private final PaperAgentRuntimeAdapter agentRuntime;
    private final PaperMailService mailService;
    private final PaperPerformanceService performanceService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 周更入口。 */
    @Transactional
    public PaperAiSubmitVO submitWeekly() {
        return submitRun(PaperTradeEvaluatorRun.TRIGGER_WEEKLY);
    }

    /** 提交一轮；枯竭时若已有活动轮则跳过。 */
    @Transactional
    public PaperAiSubmitVO submitRun(String trigger) {
        String trig = StringUtils.hasText(trigger) ? trigger.trim() : PaperTradeEvaluatorRun.TRIGGER_WEEKLY;
        if (hasActiveRun()) {
            if (PaperTradeEvaluatorRun.TRIGGER_LIQUIDITY_RESET.equals(trig)) {
                log.info("评估员已有活动轮，跳过重复枯竭唤醒");
                PaperAiSubmitVO skip = new PaperAiSubmitVO();
                skip.setStatus("SKIPPED_ACTIVE");
                return skip;
            }
            lifecycle.requireNoActive(runMapper, q -> q.in(
                    PaperTradeEvaluatorRun::getStatus,
                    PaperRunLifecycle.activeStatuses(
                            PaperTradeEvaluatorRun.STATUS_PENDING,
                            PaperTradeEvaluatorRun.STATUS_RUNNING)));
        }
        PaperTradeEvaluatorRun run = new PaperTradeEvaluatorRun();
        run.setId(UUID.randomUUID().toString().replace("-", ""));
        run.setStatus(PaperTradeEvaluatorRun.STATUS_PENDING);
        run.setTriggerType(trig);
        runMapper.insert(run);
        String title = PaperTradeEvaluatorRun.TRIGGER_LIQUIDITY_RESET.equals(trig)
                ? "交易评估员·枯竭总结" : "交易评估员·周复盘";
        AsyncJobVO job = asyncJobService.submit(JOB_TYPE, title, run.getId(), null, true);
        run.setJobId(job.getId());
        runMapper.updateById(run);
        PaperAiSubmitVO vo = new PaperAiSubmitVO();
        vo.setRunId(run.getId());
        vo.setJobId(job.getId());
        vo.setStatus(run.getStatus());
        return vo;
    }

    public PaperTradeEvaluatorRun getRun(String id) {
        PaperTradeEvaluatorRun run = runMapper.selectById(id);
        if (run == null) {
            throw new IllegalArgumentException("评估员轮次不存在");
        }
        return run;
    }

    public void run(String runId) throws Exception {
        if (!StringUtils.hasText(runId)) {
            throw new IllegalArgumentException("paper_trade_evaluator 缺少 refId");
        }
        PaperTradeEvaluatorRun run = runMapper.selectById(runId.trim());
        if (run == null) {
            throw new IllegalArgumentException("评估员轮次不存在");
        }
        boolean marked = lifecycle.tryMarkRunning(runMapper, u -> u
                .eq(PaperTradeEvaluatorRun::getId, runId.trim())
                .eq(PaperTradeEvaluatorRun::getStatus, PaperTradeEvaluatorRun.STATUS_PENDING)
                .set(PaperTradeEvaluatorRun::getStatus, PaperTradeEvaluatorRun.STATUS_RUNNING));
        if (!marked) {
            log.info("评估员轮次已非 PENDING，跳过 runId={}", runId);
            return;
        }
        PaperWorkflowTrace trace = new PaperWorkflowTrace();
        try {
            trace.ok(PaperWorkflowStep.START_RUN, "trigger=" + run.getTriggerType());
            BigDecimal endEquity = tradeService.markEquity().equity();
            String contextJson = buildContext(run.getTriggerType(), endEquity);
            trace.ok(PaperWorkflowStep.GATHER_EVIDENCE, "contextBytes=" + contextJson.length());

            // AI 失败时仍落阶段总结，避免 paper_stage_summary 空窗
            PaperAgentRuntimeAdapter.Outcome outcome = null;
            StageEvalBatch batch;
            boolean aiFailed = false;
            try {
                outcome = agentRuntime.evaluate(prompt(run.getTriggerType(), contextJson),
                        run.getId(), run.getJobId());
                if (StringUtils.hasText(outcome.agentRunId())) {
                    trace.bindAgentRun(outcome.agentRunId());
                }
                batch = parseBatch(outcome.answer(), outcome.observations());
                trace.ok(PaperWorkflowStep.AI_EVALUATE, "agentRunId=" + outcome.agentRunId());
            } catch (Exception aiEx) {
                aiFailed = true;
                log.warn("评估员 AI 失败，改用兜底总结: {}", aiEx.getMessage());
                trace.fail(PaperWorkflowStep.AI_EVALUATE, clip(aiEx.getMessage(), 400));
                batch = new StageEvalBatch(fallbackSummary(endEquity), "", "", List.of());
            }

            String summaryText = StringUtils.hasText(batch.summaryText())
                    ? batch.summaryText() : fallbackSummary(endEquity);
            PaperStageSummary stage = stageService.insertSummary(endEquity, summaryText);
            run.setStageSummaryId(stage.getId());
            trace.ok(PaperWorkflowStep.WRITE_STAGE_SUMMARY, "stageId=" + stage.getId());

            boolean reset = PaperTradeEvaluatorRun.TRIGGER_LIQUIDITY_RESET.equals(run.getTriggerType());
            if (reset) {
                stageService.resetAccountOnly();
            }

            PaperScheduleSettings sch = scheduleService.requireSettings();
            String to = sch.getEvaluatorEmail();
            String emailBody = buildEmailBody(batch, summaryText);
            String emailStatus = mailService.send(
                    to,
                    "模拟炒股评估 · " + run.getTriggerType(),
                    emailBody);
            run.setEmailStatus(emailStatus);
            trace.ok(PaperWorkflowStep.SEND_EMAIL, "status=" + emailStatus);
            trace.ok(PaperWorkflowStep.FINISH_RUN, reset ? "resetAccount" : (aiFailed ? "ok-fallback" : "ok"));

            ObjectNode stats = objectMapper.createObjectNode();
            stats.put("trigger", run.getTriggerType());
            stats.put("stageSummaryId", stage.getId());
            stats.put("emailStatus", emailStatus);
            stats.put("resetAccount", reset);
            stats.put("aiFailed", aiFailed);
            if (StringUtils.hasText(batch.strategyAdvice())) {
                stats.put("strategyAdvice", clip(batch.strategyAdvice(), 2000));
            }
            run.setStatsJson(objectMapper.writeValueAsString(stats));
            run.setFrameworkTrace(mergeTrace(trace, outcome == null ? null : outcome.traceJson()));
            run.setStatus(PaperTradeEvaluatorRun.STATUS_SUCCEEDED);
            run.setFinishedAt(LocalDateTime.now());
            runMapper.updateById(run);
        } catch (Exception e) {
            run.setFrameworkTrace(trace.toJson(objectMapper));
            run.setStatus(PaperTradeEvaluatorRun.STATUS_FAILED);
            run.setErrorMessage(clip(e.getMessage(), 1000));
            run.setFinishedAt(LocalDateTime.now());
            runMapper.updateById(run);
            throw e;
        }
    }

    private boolean hasActiveRun() {
        Long n = runMapper.selectCount(new LambdaQueryWrapper<PaperTradeEvaluatorRun>()
                .in(PaperTradeEvaluatorRun::getStatus,
                        PaperTradeEvaluatorRun.STATUS_PENDING,
                        PaperTradeEvaluatorRun.STATUS_RUNNING));
        return n != null && n > 0;
    }

    private String buildContext(String trigger, BigDecimal endEquity) throws Exception {
        // 上下文与阶段总结必须基于同一份最新快照
        performanceService.refreshSnapshotForEvaluation();
        ObjectNode root = objectMapper.createObjectNode();
        root.put("trigger", trigger);
        root.put("endEquity", endEquity == null ? 0 : endEquity.doubleValue());
        PaperStrategyVO strategy = strategyService.get();
        root.put("customContent", strategy.getCustomContent() == null ? "" : strategy.getCustomContent());
        root.put("lockedContentClip", clip(strategy.getLockedContent(), 2500));
        root.put("lastStageSummary", nullToEmpty(stageService.latestText()));

        ArrayNode decisions = root.putArray("recentDecisions");
        List<PaperAiDecision> decRows = decisionMapper.selectList(new LambdaQueryWrapper<PaperAiDecision>()
                .orderByDesc(PaperAiDecision::getCreatedAt)
                .last("LIMIT 30"));
        for (PaperAiDecision d : decRows) {
            ObjectNode n = decisions.addObject();
            n.put("action", d.getAction());
            n.put("symbol", d.getSymbol());
            n.put("execStatus", d.getExecStatus());
            n.put("skipReason", d.getSkipReason() == null ? "" : d.getSkipReason());
        }

        ArrayNode aiRuns = root.putArray("recentAiRuns");
        for (PaperAiRun r : aiRunMapper.selectList(new LambdaQueryWrapper<PaperAiRun>()
                .orderByDesc(PaperAiRun::getCreatedAt).last("LIMIT 8"))) {
            ObjectNode n = aiRuns.addObject();
            n.put("id", r.getId());
            n.put("status", r.getStatus());
        }

        ArrayNode researchRuns = root.putArray("recentResearchRuns");
        for (PaperResearchRun r : researchRunMapper.selectList(new LambdaQueryWrapper<PaperResearchRun>()
                .orderByDesc(PaperResearchRun::getCreatedAt).last("LIMIT 8"))) {
            ObjectNode n = researchRuns.addObject();
            n.put("id", r.getId());
            n.put("status", r.getStatus());
            n.put("keptCount", r.getKeptCount() == null ? 0 : r.getKeptCount());
        }

        ArrayNode notes = root.putArray("researchNotes");
        for (PaperResearchNote note : noteMapper.selectList(new LambdaQueryWrapper<PaperResearchNote>()
                .eq(PaperResearchNote::getKept, true)
                .orderByDesc(PaperResearchNote::getUpdatedAt)
                .last("LIMIT 20"))) {
            ObjectNode n = notes.addObject();
            n.put("symbol", note.getSymbol());
            n.put("valueTier", note.getValueTier() == null ? 2 : note.getValueTier());
            n.put("story", clip(note.getStory(), 120));
        }

        ObjectNode account = root.putObject("account");
        var acc = tradeService.requireAccount();
        account.put("cash", acc.getCash() == null ? 0 : acc.getCash().doubleValue());
        account.put("initialCash", acc.getInitialCash() == null ? 0 : acc.getInitialCash().doubleValue());
        try {
            PaperPerformanceReportVO perf = performanceService.report();
            ObjectNode pf = root.putObject("performance");
            pf.put("benchmarkSymbol", perf.getBenchmarkSymbol());
            pf.put("sampleCutoffDate", perf.getSampleCutoffDate());
            pf.set("overall", metricsNode(perf.getMetrics()));
            pf.set("inSample", metricsNode(perf.getInSample()));
            pf.set("outSample", metricsNode(perf.getOutSample()));
        } catch (Exception e) {
            log.debug("评估上下文读取业绩指标失败: {}", e.getMessage());
        }
        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(root);
    }

    /** 评估上下文里的紧凑指标节点。 */
    private ObjectNode metricsNode(PerformanceMetricsVO m) {
        ObjectNode n = objectMapper.createObjectNode();
        if (m == null) {
            return n;
        }
        putNum(n, "twr", m.getTwr());
        putNum(n, "benchmarkReturn", m.getBenchmarkReturn());
        putNum(n, "excessReturn", m.getExcessReturn());
        putNum(n, "sharpe", m.getSharpe());
        putNum(n, "volatility", m.getVolatility());
        putNum(n, "maxDrawdown", m.getMaxDrawdown());
        putNum(n, "turnoverRate", m.getTurnoverRate());
        putNum(n, "costRatio", m.getCostRatio());
        putNum(n, "totalFee", m.getTotalFee());
        return n;
    }

    private static void putNum(ObjectNode n, String key, java.math.BigDecimal v) {
        if (v == null) {
            n.putNull(key);
        } else {
            n.put(key, v.doubleValue());
        }
    }

    private String prompt(String trigger, String contextJson) {
        return """
                你是模拟炒股的交易评估员。trigger=%s。
                结合上下文复盘本阶段表现，输出 StageEvalBatch JSON（在 paper_trade_evaluate 观察中）。
                summaryText：阶段总结正文（可含指标解读与主要亏损来源）。
                strategyAdvice：仅针对「可编辑风格与偏好」的修改建议；禁止建议改锁定风控、value_tier、整手、平台硬约束。
                emailBody：给用户的邮件正文，含建议要点。
                上下文 performance 是确定性指标（TWR、基准、超额、夏普、回撤、换手、成本及样本内/外拆分）；
                请区分“行情好”与“策略有效”，优先引用这些指标而不是只做叙述性复盘。
                可按需调用只读工具补行情/爬虫证据，非强制。
                【上下文】
                %s
                """.formatted(trigger, contextJson);
    }

    private StageEvalBatch parseBatch(String answer, String observations) {
        for (String cand : List.of(answer, observations)) {
            if (!StringUtils.hasText(cand)) {
                continue;
            }
            try {
                String json = extractJsonObject(cand);
                if (json == null) {
                    continue;
                }
                StageEvalBatch batch = objectMapper.readValue(json, StageEvalBatch.class);
                if (batch != null && StringUtils.hasText(batch.summaryText())) {
                    return batch;
                }
            } catch (Exception ignored) {
                // try next
            }
        }
        return new StageEvalBatch("（评估员未产出结构化摘要，使用兜底模板）", "", "", List.of());
    }

    private static String extractJsonObject(String text) {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        return text.substring(start, end + 1);
    }

    private String fallbackSummary(BigDecimal endEquity) {
        StringBuilder sb = new StringBuilder("阶段结束权益 ")
                .append(endEquity == null ? "?" : endEquity.toPlainString())
                .append("。评估员结构化输出缺失，请人工复盘。");
        try {
            PaperPerformanceReportVO perf = performanceService.report();
            if (perf.getMetrics() != null && perf.getMetrics().getTwr() != null) {
                PerformanceMetricsVO m = perf.getMetrics();
                sb.append(" TWR ").append(pct(m.getTwr()))
                        .append("，基准 ").append(pct(m.getBenchmarkReturn()))
                        .append("，超额 ").append(pct(m.getExcessReturn()))
                        .append("，夏普 ").append(m.getSharpe() == null ? "—" : m.getSharpe().toPlainString())
                        .append("，最大回撤 ").append(pct(m.getMaxDrawdown())).append("。");
            }
        } catch (Exception ignored) {
            // 指标缺失不影响兜底总结
        }
        return sb.toString();
    }

    private static String pct(java.math.BigDecimal ratio) {
        if (ratio == null) {
            return "—";
        }
        return ratio.multiply(java.math.BigDecimal.valueOf(100))
                .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
    }

    private String buildEmailBody(StageEvalBatch batch, String summaryText) {
        if (StringUtils.hasText(batch.emailBody())) {
            return batch.emailBody().trim();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【阶段要点】\n").append(summaryText).append("\n\n");
        if (StringUtils.hasText(batch.strategyAdvice())) {
            sb.append("【可编辑策略修改建议】\n").append(batch.strategyAdvice().trim());
        } else {
            sb.append("【可编辑策略修改建议】\n（本期无额外建议）");
        }
        return sb.toString();
    }

    private String mergeTrace(PaperWorkflowTrace domain, String agentTraceJson) {
        try {
            var root = objectMapper.readTree(domain.toJson(objectMapper));
            if (agentTraceJson != null && !agentTraceJson.isBlank()) {
                ((ObjectNode) root).set("agent", objectMapper.readTree(agentTraceJson));
            }
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            return domain.toJson(objectMapper);
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
