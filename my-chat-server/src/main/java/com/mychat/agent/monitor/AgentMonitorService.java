package com.mychat.agent.monitor;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.eval.AgentEvalIncidentService;
import com.mychat.agent.eval.AgentEvalOverviewService;
import com.mychat.agent.eval.AgentEvalOverviewVO;
import com.mychat.agent.eval.AgentFailureDiagnosisService;
import com.mychat.agent.eval.EvaluationWindow;
import com.mychat.agent.eval.FailurePlaybook;
import com.mychat.agent.eval.RunDiagnosis;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentApprovalMapper;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 通用 Agent 运行只读聚合：统一窗口/口径 + 根因失败 Top + 运行明细 + 评估概览。
 * <p>不依赖任何 apps 包；业务关联与评估由 agent.eval 提供（可选注入，便于旧测试构造）。
 */
@Service
public class AgentMonitorService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");
    private static final int MAX_RUNS = 1000;
    private static final int MAX_RUN_LIMIT = 500;
    private static final Set<String> TERMINAL = Set.of(
            "SUCCEEDED", "FAILED", "CANCELLED", "BUDGET_EXHAUSTED");
    private static final Set<String> ABNORMAL_STATUS = Set.of("FAILED", "BUDGET_EXHAUSTED");

    private final AgentRunMapper runMapper;
    private final AgentRunStepMapper stepMapper;
    private final AgentApprovalMapper approvalMapper;
    private final AgentFailureDiagnosisService diagnosisService;
    private final AgentEvalOverviewService evalOverview;
    private final AgentEvalIncidentService incidentService;

    /** 兼容既有测试：无评估概览/事故服务，仅运行口径。 */
    public AgentMonitorService(AgentRunMapper runMapper, AgentRunStepMapper stepMapper,
                               AgentApprovalMapper approvalMapper) {
        this(runMapper, stepMapper, approvalMapper, new AgentFailureDiagnosisService(), null, null);
    }

    /** 注入运行事实 Mapper、根因诊断、评估概览与事故台账。 */
    @Autowired
    public AgentMonitorService(AgentRunMapper runMapper, AgentRunStepMapper stepMapper,
                               AgentApprovalMapper approvalMapper,
                               AgentFailureDiagnosisService diagnosisService,
                               AgentEvalOverviewService evalOverview,
                               AgentEvalIncidentService incidentService) {
        this.runMapper = runMapper;
        this.stepMapper = stepMapper;
        this.approvalMapper = approvalMapper;
        this.diagnosisService = diagnosisService == null
                ? new AgentFailureDiagnosisService() : diagnosisService;
        this.evalOverview = evalOverview;
        this.incidentService = incidentService;
    }

    /** 查询汇总（统一窗口 + 运行口径 + 评估概览）。 */
    public AgentMonitorSummaryVO summary(int days, String scenario) {
        EvaluationWindow window = EvaluationWindow.of(days);
        List<AgentRun> runs = loadRuns(window, scenario, null, MAX_RUNS);
        RunStats stats = loadStats(runs);
        return buildSummary(runs, stats, window, scenario);
    }

    /** 查询运行明细（兼容旧签名）。 */
    public List<AgentMonitorRunVO> runs(int days, String scenario, String status, int limit) {
        return runs(days, scenario, status, null, null, null, limit);
    }

    /** 查询运行明细：支持按根因 / 质量 / 复核过滤。 */
    public List<AgentMonitorRunVO> runs(int days, String scenario, String status,
                                        String rootCause, String quality, String review,
                                        int limit) {
        EvaluationWindow window = EvaluationWindow.of(days);
        List<AgentRun> runs = loadRuns(window, scenario, status, normalizeLimit(limit));
        RunStats stats = loadStats(runs);
        return toRunVos(runs, stats, rootCause, quality, review);
    }

    /** 按窗口查询；单次最多 1000 条，避免全表扫描。 */
    private List<AgentRun> loadRuns(EvaluationWindow window, String scenario, String status,
                                    int limit) {
        return runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .ge(AgentRun::getCreatedAt, window.from())
                .le(AgentRun::getCreatedAt, window.to())
                .eq(StringUtils.hasText(scenario), AgentRun::getScenario, scenario)
                .eq(StringUtils.hasText(status), AgentRun::getStatus, status)
                .orderByDesc(AgentRun::getCreatedAt)
                .last("LIMIT " + limit));
    }

    /** 加载步骤/审批并计算步骤/工具口径。 */
    private RunStats loadStats(List<AgentRun> runs) {
        List<String> runIds = runs.stream().map(AgentRun::getId).toList();
        List<AgentRunStep> steps = runIds.isEmpty() ? List.of()
                : stepMapper.selectList(new LambdaQueryWrapper<AgentRunStep>()
                .in(AgentRunStep::getRunId, runIds)
                .orderByAsc(AgentRunStep::getSequenceNo));
        List<AgentApproval> approvals = runIds.isEmpty() ? List.of()
                : approvalMapper.selectList(new LambdaQueryWrapper<AgentApproval>()
                .in(AgentApproval::getRunId, runIds));
        Map<String, List<AgentRunStep>> stepsByRun = new LinkedHashMap<>();
        for (AgentRunStep step : steps) {
            if (step != null && step.getRunId() != null) {
                stepsByRun.computeIfAbsent(step.getRunId(), ignored -> new ArrayList<>()).add(step);
            }
        }
        Map<String, List<AgentApproval>> approvalsByRun = new LinkedHashMap<>();
        for (AgentApproval approval : approvals) {
            if (approval != null && approval.getRunId() != null) {
                approvalsByRun.computeIfAbsent(approval.getRunId(), ignored -> new ArrayList<>())
                        .add(approval);
            }
        }
        long pendingApprovals = approvals.stream()
                .filter(a -> a != null && "PENDING".equals(a.getStatus())).count();
        int modelCalls = 0;
        int tools = 0;
        int toolCalls = 0;
        for (AgentRunStep step : steps) {
            if (step == null) {
                continue;
            }
            if ("MODEL".equals(step.getStepType())) {
                modelCalls++;
            }
            if ("TOOL".equals(step.getStepType())) {
                tools++;
            }
            if ("ACTION".equals(step.getStepType()) && step.getMetadata() != null
                    && step.getMetadata().get("toolCalls") instanceof Number number) {
                toolCalls += number.intValue();
            }
        }
        int actionSteps = 0;
        for (AgentRun run : runs) {
            if (run == null) {
                continue;
            }
            if (run.getCurrentStep() != null && run.getCurrentStep() > 0) {
                actionSteps += run.getCurrentStep();
            } else {
                List<AgentRunStep> list = stepsByRun.getOrDefault(run.getId(), List.of());
                actionSteps += (int) list.stream()
                        .filter(step -> "ACTION".equals(step.getStepType())).count();
            }
        }
        return new RunStats(stepsByRun, approvalsByRun, pendingApprovals, steps.size(), tools,
                actionSteps, modelCalls, toolCalls);
    }

    /** 组装汇总：状态/成功率/耗时/步骤/趋势/场景/根因 Top/评估概览。 */
    private AgentMonitorSummaryVO buildSummary(List<AgentRun> runs, RunStats stats,
                                               EvaluationWindow window, String scenario) {
        long succeeded = count(runs, "SUCCEEDED");
        long failed = count(runs, "FAILED");
        long paused = count(runs, "PAUSED");
        long waiting = count(runs, "WAITING_APPROVAL");
        long budgetExhausted = count(runs, "BUDGET_EXHAUSTED");
        long cancelled = count(runs, "CANCELLED");
        long guardPaused = runs.stream().filter(run -> "PAUSED".equals(run.getStatus())
                && "GUARD_PAUSED".equals(run.getFailureCode())).count();
        long pausedBySignal = runs.stream().filter(run -> "PAUSED".equals(run.getStatus())
                && "PAUSED_BY_SIGNAL".equals(run.getFailureCode())).count();
        long unresolved = paused - guardPaused - pausedBySignal + waiting;
        long terminal = runs.stream().filter(run -> TERMINAL.contains(run.getStatus())).count();
        Double successRate = terminal > 0 ? round4((double) succeeded / terminal) : null;
        double[] ci = wilson(succeeded, terminal);

        List<Long> durations = new ArrayList<>();
        int withElapsed = 0;
        int withWall = 0;
        for (AgentRun run : runs) {
            if (!TERMINAL.contains(run.getStatus())) {
                continue;
            }
            if (run.getElapsedMs() != null) {
                durations.add(run.getElapsedMs());
                withElapsed++;
            } else {
                Long wall = wallClockMs(run);
                if (wall != null) {
                    durations.add(wall);
                    withWall++;
                }
            }
        }
        String durationBasis = withElapsed == 0 && withWall == 0 ? "NONE"
                : withWall == 0 ? "ELAPSED" : withElapsed == 0 ? "WALL_CLOCK" : "MIXED";
        Long avgDuration = durations.isEmpty() ? null
                : Math.round(durations.stream().mapToLong(Long::longValue).average().orElse(0));
        List<Long> sortedDurations = new ArrayList<>(durations);
        sortedDurations.sort(Long::compareTo);
        Long p50 = sortedDurations.isEmpty() ? null
                : sortedDurations.get((sortedDurations.size() - 1) / 2);
        Long max = sortedDurations.isEmpty() ? null
                : sortedDurations.get(sortedDurations.size() - 1);

        long tokenSamples = runs.stream().filter(run -> run.getTotalTokens() != null).count();
        long totalTokens = runs.stream().map(AgentRun::getTotalTokens)
                .filter(java.util.Objects::nonNull).mapToLong(Long::longValue).sum();
        Long avgTokens = tokenSamples == 0 ? null : Math.round((double) totalTokens / tokenSamples);

        AgentMonitorSummaryVO.Totals totals = new AgentMonitorSummaryVO.Totals(
                runs.size(), succeeded, failed, paused, waiting, stats.pendingApprovals,
                budgetExhausted, guardPaused, cancelled, pausedBySignal, unresolved);
        AgentMonitorSummaryVO.Metrics metrics = new AgentMonitorSummaryVO.Metrics(
                successRate, (int) terminal, terminal == 0 ? null : ci[0],
                terminal == 0 ? null : ci[1], avgDuration, p50, max, durationBasis,
                totalTokens, avgTokens, stats.spanCount, stats.tools,
                stats.actionSteps, stats.modelCalls, stats.toolCalls, stats.spanCount);

        // 每日趋势：自然日分桶，Σtrend == runs
        Map<LocalDate, long[]> buckets = new TreeMap<>();
        for (LocalDate day : window.dates()) {
            buckets.put(day, new long[4]);
        }
        for (AgentRun run : runs) {
            if (run.getCreatedAt() == null) {
                continue;
            }
            long[] bucket = buckets.get(run.getCreatedAt().toLocalDate());
            if (bucket == null) {
                continue;
            }
            String status = run.getStatus();
            if ("SUCCEEDED".equals(status)) {
                bucket[0]++;
            } else if (ABNORMAL_STATUS.contains(status)) {
                bucket[1]++;
            } else if ("PAUSED".equals(status) || "WAITING_APPROVAL".equals(status)) {
                bucket[2]++;
            } else {
                bucket[3]++;
            }
        }
        List<AgentMonitorSummaryVO.TrendPoint> trend = new ArrayList<>();
        for (Map.Entry<LocalDate, long[]> entry : buckets.entrySet()) {
            long[] value = entry.getValue();
            trend.add(new AgentMonitorSummaryVO.TrendPoint(entry.getKey().format(DAY),
                    value[0], value[1], value[2], value[3]));
        }

        // 场景对比
        Map<String, List<AgentRun>> byScenario = new LinkedHashMap<>();
        for (AgentRun run : runs) {
            byScenario.computeIfAbsent(run.getScenario() == null ? "UNKNOWN"
                    : run.getScenario(), ignored -> new ArrayList<>()).add(run);
        }
        List<AgentMonitorSummaryVO.ScenarioStat> scenarios = new ArrayList<>();
        for (Map.Entry<String, List<AgentRun>> entry : byScenario.entrySet()) {
            List<AgentRun> list = entry.getValue();
            long sTerminal = list.stream().filter(run -> TERMINAL.contains(run.getStatus())).count();
            long sSucceeded = count(list, "SUCCEEDED");
            Double sRate = sTerminal > 0 ? round4((double) sSucceeded / sTerminal) : null;
            List<Long> sDurations = list.stream().filter(run -> TERMINAL.contains(run.getStatus()))
                    .map(AgentMonitorService::durationForStats).filter(java.util.Objects::nonNull)
                    .toList();
            Long sAvg = sDurations.isEmpty() ? null
                    : Math.round(sDurations.stream().mapToLong(Long::longValue).average().orElse(0));
            long sTokens = list.stream().map(AgentRun::getTotalTokens)
                    .filter(java.util.Objects::nonNull).mapToLong(Long::longValue).sum();
            scenarios.add(new AgentMonitorSummaryVO.ScenarioStat(entry.getKey(), list.size(),
                    sRate, (int) sTerminal, sAvg, sTokens));
        }
        scenarios.sort(Comparator.comparingLong(AgentMonitorSummaryVO.ScenarioStat::runs).reversed());

        List<AgentMonitorSummaryVO.FailureStat> failures = buildFailureTop(runs, stats);
        AgentEvalOverviewVO evaluation = evalOverview == null ? null
                : evalOverview.overview(window, scenario, runs);
        AgentMonitorSummaryVO.Window windowInfo = new AgentMonitorSummaryVO.Window(
                window.from().toString(), window.to().toString(), EvaluationWindow.ZONE.getId());
        return new AgentMonitorSummaryVO(window.days(), scenario,
                LocalDateTime.now().format(TS), windowInfo, totals, metrics, trend, scenarios,
                failures, evaluation);
    }

    /** 失败根因 Top：异常终态（FAILED / BUDGET_EXHAUSTED / PAUSED+GUARD_PAUSED），不含控制类。 */
    private List<AgentMonitorSummaryVO.FailureStat> buildFailureTop(List<AgentRun> runs,
                                                                    RunStats stats) {
        Map<String, FailureAgg> aggs = new LinkedHashMap<>();
        Map<String, AgentEvalIncident> incidents = incidentService == null ? Map.of()
                : incidentService.byRunIds(runs.stream().map(AgentRun::getId).toList());
        for (AgentRun run : runs) {
            if (!isAbnormal(run)) {
                continue;
            }
            List<AgentRunStep> steps = stats.stepsByRun.getOrDefault(run.getId(), List.of());
            List<AgentApproval> approvals = stats.approvalsByRun.getOrDefault(run.getId(), List.of());
            RunDiagnosis diagnosis = diagnosisService.diagnose(run, steps, approvals);
            if (diagnosis == null || diagnosis.control()) {
                continue;
            }
            FailurePlaybook.Entry entry = FailurePlaybook.get(diagnosis.rootCauseCode());
            FailureAgg agg = aggs.computeIfAbsent(diagnosis.rootCauseCode(),
                    code -> new FailureAgg(code, entry));
            agg.count++;
            if (agg.latestAt == null || (run.getCreatedAt() != null
                    && run.getCreatedAt().isAfter(agg.latestAt))) {
                agg.latestAt = run.getCreatedAt();
                agg.latestRunId = run.getId();
            }
            if (run.getScenario() != null) {
                agg.scenarios.add(run.getScenario());
            }
            AgentEvalIncident incident = incidents.get(run.getId());
            if (incident != null && StringUtils.hasText(incident.getCaseRef())) {
                String fileName = incident.getCaseRef();
                int idx = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
                agg.regressionCaseIds.add(idx >= 0 ? fileName.substring(idx + 1) : fileName);
            }
        }
        return aggs.values().stream()
                .sorted(Comparator.comparingLong((FailureAgg agg) -> agg.count).reversed()
                        .thenComparing(agg -> agg.code))
                .limit(5)
                .map(agg -> new AgentMonitorSummaryVO.FailureStat(
                        agg.code, agg.code, agg.entry.title(), agg.entry.explanation(),
                        agg.entry.suggestion(), agg.entry.category(), agg.count,
                        agg.latestRunId,
                        agg.latestAt == null ? null : agg.latestAt.format(TS),
                        agg.scenarios.stream().limit(3).toList(),
                        agg.regressionCaseIds.stream().limit(3).toList()))
                .toList();
    }

    /** 组装运行明细行并应用过滤。 */
    private List<AgentMonitorRunVO> toRunVos(List<AgentRun> runs, RunStats stats,
                                             String rootCause, String quality, String review) {
        Map<String, AgentEvalIncident> incidents = incidentService == null ? Map.of()
                : incidentService.byRunIds(runs.stream().map(AgentRun::getId).toList());
        Map<String, AgentEvalAssessment> qualityByRun = evalOverview == null ? Map.of()
                : evalOverview.latestQualityByRun(runs.stream().map(AgentRun::getId).toList());
        String rootFilter = StringUtils.hasText(rootCause) ? rootCause.trim() : null;
        String qualityFilter = StringUtils.hasText(quality) ? quality.trim().toUpperCase() : null;
        String reviewFilter = StringUtils.hasText(review) ? review.trim().toUpperCase() : null;
        List<AgentMonitorRunVO> out = new ArrayList<>();
        for (AgentRun run : runs) {
            List<AgentRunStep> steps = stats.stepsByRun.getOrDefault(run.getId(), List.of());
            List<AgentApproval> approvals = stats.approvalsByRun.getOrDefault(run.getId(), List.of());
            RunDiagnosis diagnosis = "SUCCEEDED".equals(run.getStatus()) ? null
                    : diagnosisService.diagnose(run, steps, approvals);
            AgentEvalIncident incident = incidents.get(run.getId());
            AgentEvalAssessment assessment = qualityByRun.get(run.getId());
            Long duration = TERMINAL.contains(run.getStatus())
                    ? durationForStats(run) : null;
            int actionSteps;
            if (run.getCurrentStep() != null && run.getCurrentStep() > 0) {
                actionSteps = run.getCurrentStep();
            } else {
                actionSteps = (int) steps.stream()
                        .filter(step -> "ACTION".equals(step.getStepType())).count();
            }
            int modelCalls = (int) steps.stream()
                    .filter(step -> "MODEL".equals(step.getStepType())).count();
            int toolCount = (int) steps.stream()
                    .filter(step -> "TOOL".equals(step.getStepType())).count();
            int pendingApprovals = (int) approvals.stream()
                    .filter(a -> "PENDING".equals(a.getStatus())).count();
            String verdict = assessment == null ? null : assessment.getVerdict();
            String reviewStatus = assessment == null ? "NONE"
                    : (assessment.getReviewStatus() == null ? "NONE" : assessment.getReviewStatus());
            String skipReason = assessment == null ? null : assessment.getSkipReason();
            String rootCode = diagnosis == null ? null : diagnosis.rootCauseCode();
            String rootTitle = diagnosis == null ? null : diagnosis.rootCauseTitle();
            String businessRef = run.getBusinessRef();
            String businessLabel = StringUtils.hasText(businessRef) ? businessRef
                    : run.getConversationId();
            boolean matchesRoot = rootFilter == null || rootFilter.equals(rootCode);
            boolean matchesQuality = qualityFilter == null || matchQuality(qualityFilter, verdict);
            boolean matchesReview = reviewFilter == null || reviewFilter.equals(reviewStatus);
            if (!matchesRoot || !matchesQuality || !matchesReview) {
                continue;
            }
            out.add(new AgentMonitorRunVO(
                    run.getId(), run.getScenario(), run.getStatus(),
                    fmt(run.getCreatedAt()), fmt(run.getCompletedAt()), duration,
                    run.getTotalTokens(), steps.size(), toolCount, pendingApprovals,
                    run.getErrorMessage(), run.getFailureCode(),
                    Boolean.TRUE.equals(run.getDegraded()), actionSteps, modelCalls,
                    steps.size(), rootCode, rootTitle,
                    incident == null ? null : incident.getId(),
                    incident == null ? null : incident.getStatus(),
                    verdict,
                    assessment == null || assessment.getScore() == null
                            ? null : assessment.getScore().doubleValue(),
                    assessment == null ? null : assessment.getDefinitionId(),
                    skipReason, reviewStatus, businessLabel, businessRef, run.getAttemptNo()));
        }
        return out;
    }

    /** 质量过滤：EVALUATED / UNASSESSED / PASS / WARN / FAIL / SKIPPED / UNKNOWN。 */
    private static boolean matchQuality(String filter, String verdict) {
        return switch (filter) {
            case "EVALUATED" -> "PASS".equals(verdict) || "WARN".equals(verdict)
                    || "FAIL".equals(verdict);
            case "UNASSESSED" -> verdict == null || "SKIPPED".equals(verdict);
            default -> filter.equals(verdict);
        };
    }

    /** 是否异常终态（FAILED / BUDGET_EXHAUSTED，或 PAUSED 且 GUARD_PAUSED）。 */
    private static boolean isAbnormal(AgentRun run) {
        if (run == null) {
            return false;
        }
        if (ABNORMAL_STATUS.contains(run.getStatus())) {
            return true;
        }
        return "PAUSED".equals(run.getStatus()) && "GUARD_PAUSED".equals(run.getFailureCode());
    }

    /** Wilson 95% 置信区间；n=0 返回 [0,0]。 */
    static double[] wilson(long successes, long n) {
        if (n <= 0) {
            return new double[]{0.0, 0.0};
        }
        double z = 1.96;
        double p = (double) successes / n;
        double denom = 1 + z * z / n;
        double center = (p + z * z / (2 * n)) / denom;
        double half = z * Math.sqrt((p * (1 - p) + z * z / (4 * n)) / n) / denom;
        return new double[]{round4(Math.max(0, center - half)), round4(Math.min(1, center + half))};
    }

    /** 时长：优先 elapsed_ms，旧 Run 回退墙钟（含审批等待）。 */
    private static Long durationForStats(AgentRun run) {
        if (run == null) {
            return null;
        }
        if (run.getElapsedMs() != null) {
            return run.getElapsedMs();
        }
        return wallClockMs(run);
    }

    /** 墙钟时长：startedAt/createdAt → completedAt/updatedAt。 */
    private static Long wallClockMs(AgentRun run) {
        LocalDateTime start = run.getStartedAt() != null ? run.getStartedAt() : run.getCreatedAt();
        LocalDateTime end = run.getCompletedAt() != null ? run.getCompletedAt() : run.getUpdatedAt();
        if (start == null || end == null) {
            return null;
        }
        return Math.max(0, Duration.between(start, end).toMillis());
    }

    /** 状态计数。 */
    private static long count(List<AgentRun> runs, String status) {
        return runs.stream().filter(run -> status.equals(run.getStatus())).count();
    }

    /** 时间格式化。 */
    private static String fmt(LocalDateTime time) {
        return time == null ? null : time.format(TS);
    }

    /** 保留四位小数。 */
    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    /** 列表条数限制。 */
    private static int normalizeLimit(int limit) {
        if (limit <= 0) {
            return 200;
        }
        return Math.min(limit, MAX_RUN_LIMIT);
    }

    /** 统计中间态。 */
    private record RunStats(Map<String, List<AgentRunStep>> stepsByRun,
                            Map<String, List<AgentApproval>> approvalsByRun,
                            long pendingApprovals, int spanCount, int tools,
                            int actionSteps, int modelCalls, int toolCalls) {
    }

    /** 失败根因聚合。 */
    private static final class FailureAgg {
        private final String code;
        private final FailurePlaybook.Entry entry;
        private long count;
        private String latestRunId;
        private LocalDateTime latestAt;
        private final Set<String> scenarios = new LinkedHashSet<>();
        private final Set<String> regressionCaseIds = new LinkedHashSet<>();

        private FailureAgg(String code, FailurePlaybook.Entry entry) {
            this.code = code;
            this.entry = entry;
        }
    }
}
