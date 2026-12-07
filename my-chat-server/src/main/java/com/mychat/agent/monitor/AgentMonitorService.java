package com.mychat.agent.monitor;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentApprovalMapper;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 通用 Agent 运行只读聚合；不依赖任何 apps 包。 */
@Service
public class AgentMonitorService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");
    private static final int MAX_RUNS = 1000;
    private static final int MAX_RUN_LIMIT = 500;
    private static final Set<String> TERMINAL = Set.of(
            "SUCCEEDED", "FAILED", "CANCELLED", "BUDGET_EXHAUSTED");
    private static final Set<String> PAUSED = Set.of("PAUSED", "WAITING_APPROVAL");

    private final AgentRunMapper runMapper;
    private final AgentRunStepMapper stepMapper;
    private final AgentApprovalMapper approvalMapper;

    /** 注入三个只读 Mapper。 */
    public AgentMonitorService(AgentRunMapper runMapper, AgentRunStepMapper stepMapper,
                               AgentApprovalMapper approvalMapper) {
        this.runMapper = runMapper;
        this.stepMapper = stepMapper;
        this.approvalMapper = approvalMapper;
    }

    /** 查询汇总。 */
    public AgentMonitorSummaryVO summary(int days, String scenario) {
        int window = normalizeDays(days);
        List<AgentRun> runs = loadRuns(window, scenario, null, MAX_RUNS);
        return buildSummary(runs, window, scenario);
    }

    /** 查询运行明细。 */
    public List<AgentMonitorRunVO> runs(int days, String scenario, String status, int limit) {
        List<AgentRun> runs = loadRuns(normalizeDays(days), scenario, status, normalizeLimit(limit));
        return toRunVos(runs);
    }

    /** 按时间窗口查询；单次最多 1000 条，避免全表扫描。 */
    private List<AgentRun> loadRuns(int days, String scenario, String status, int limit) {
        LocalDateTime since = LocalDateTime.now(ZONE).minusDays(days);
        return runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .ge(AgentRun::getCreatedAt, since)
                .eq(StringUtils.hasText(scenario), AgentRun::getScenario, scenario)
                .eq(StringUtils.hasText(status), AgentRun::getStatus, status)
                .orderByDesc(AgentRun::getCreatedAt)
                .last("LIMIT " + limit));
    }

    /** 组装汇总与趋势。 */
    private AgentMonitorSummaryVO buildSummary(List<AgentRun> runs, int days, String scenario) {
        RunStats stats = loadStats(runs);
        long succeeded = count(runs, "SUCCEEDED");
        long failed = count(runs, "FAILED");
        long paused = count(runs, "PAUSED");
        long waiting = count(runs, "WAITING_APPROVAL");
        long terminal = runs.stream().filter(run -> TERMINAL.contains(run.getStatus())).count();
        long pendingApprovals = stats.pendingApprovals.values().stream()
                .mapToLong(Integer::longValue).sum();
        List<Long> durations = runs.stream()
                .filter(run -> TERMINAL.contains(run.getStatus()))
                .map(AgentMonitorService::durationMs)
                .filter(java.util.Objects::nonNull)
                .toList();
        long tokenSamples = runs.stream()
                .filter(run -> run.getTotalTokens() != null).count();
        long totalTokens = runs.stream()
                .map(AgentRun::getTotalTokens)
                .filter(java.util.Objects::nonNull)
                .mapToLong(Long::longValue).sum();
        Double successRate = terminal == 0 ? null : (double) succeeded / terminal;
        Long avgDuration = durations.isEmpty() ? null
                : Math.round(durations.stream().mapToLong(Long::longValue).average().orElse(0));
        Long avgTokens = tokenSamples == 0 ? null : totalTokens / tokenSamples;
        AgentMonitorSummaryVO.Metrics metrics = new AgentMonitorSummaryVO.Metrics(
                successRate, avgDuration, totalTokens, avgTokens,
                stats.steps.values().stream().mapToLong(Integer::longValue).sum(),
                stats.tools.values().stream().mapToLong(Integer::longValue).sum());
        AgentMonitorSummaryVO.Totals totals = new AgentMonitorSummaryVO.Totals(
                runs.size(), succeeded, failed, paused, waiting, pendingApprovals);
        return new AgentMonitorSummaryVO(days, scenario,
                LocalDateTime.now(ZONE).format(TS), totals, metrics,
                trend(runs, days), scenarioStats(runs), failureStats(runs));
    }

    /** 明细行：批量附加步骤/工具/待审批数。 */
    private List<AgentMonitorRunVO> toRunVos(List<AgentRun> runs) {
        RunStats stats = loadStats(runs);
        List<AgentMonitorRunVO> out = new ArrayList<>();
        for (AgentRun run : runs) {
            out.add(new AgentMonitorRunVO(
                    run.getId(), run.getScenario(), run.getStatus(),
                    format(run.getCreatedAt()), format(run.getCompletedAt()),
                    durationMs(run), run.getTotalTokens(),
                    stats.steps.getOrDefault(run.getId(), 0),
                    stats.tools.getOrDefault(run.getId(), 0),
                    stats.pendingApprovals.getOrDefault(run.getId(), 0),
                    run.getErrorMessage()));
        }
        return out;
    }

    /** 批量统计步骤、工具、待审批，避免逐 Run N+1。 */
    private RunStats loadStats(List<AgentRun> runs) {
        Map<String, Integer> steps = new HashMap<>();
        Map<String, Integer> tools = new HashMap<>();
        Map<String, Integer> pending = new HashMap<>();
        if (runs.isEmpty()) {
            return new RunStats(steps, tools, pending);
        }
        List<String> ids = runs.stream().map(AgentRun::getId).toList();
        for (AgentRunStep step : stepMapper.selectList(new LambdaQueryWrapper<AgentRunStep>()
                .in(AgentRunStep::getRunId, ids))) {
            steps.merge(step.getRunId(), 1, Integer::sum);
            if ("TOOL".equals(step.getStepType())) {
                tools.merge(step.getRunId(), 1, Integer::sum);
            }
        }
        for (AgentApproval approval : approvalMapper.selectList(
                new LambdaQueryWrapper<AgentApproval>()
                        .in(AgentApproval::getRunId, ids)
                        .eq(AgentApproval::getStatus, "PENDING"))) {
            pending.merge(approval.getRunId(), 1, Integer::sum);
        }
        return new RunStats(steps, tools, pending);
    }

    /** 每日趋势按上海日期分桶，并补齐无数据日期。 */
    private List<AgentMonitorSummaryVO.TrendPoint> trend(List<AgentRun> runs, int days) {
        Map<LocalDate, long[]> byDay = new HashMap<>();
        for (AgentRun run : runs) {
            if (run.getCreatedAt() == null) {
                continue;
            }
            long[] values = byDay.computeIfAbsent(run.getCreatedAt().toLocalDate(),
                    key -> new long[3]);
            if ("SUCCEEDED".equals(run.getStatus())) {
                values[0]++;
            } else if ("FAILED".equals(run.getStatus())) {
                values[1]++;
            } else if (PAUSED.contains(run.getStatus())) {
                values[2]++;
            }
        }
        List<AgentMonitorSummaryVO.TrendPoint> out = new ArrayList<>();
        LocalDate today = LocalDate.now(ZONE);
        for (int i = days - 1; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            long[] values = byDay.getOrDefault(date, new long[3]);
            out.add(new AgentMonitorSummaryVO.TrendPoint(
                    date.format(DAY), values[0], values[1], values[2]));
        }
        return out;
    }

    /** 按场景聚合运行数、成功率、耗时与 Token。 */
    private List<AgentMonitorSummaryVO.ScenarioStat> scenarioStats(List<AgentRun> runs) {
        Map<String, List<AgentRun>> groups = new LinkedHashMap<>();
        for (AgentRun run : runs) {
            groups.computeIfAbsent(StringUtils.hasText(run.getScenario())
                    ? run.getScenario() : "UNKNOWN", key -> new ArrayList<>()).add(run);
        }
        List<AgentMonitorSummaryVO.ScenarioStat> out = new ArrayList<>();
        for (Map.Entry<String, List<AgentRun>> entry : groups.entrySet()) {
            List<AgentRun> group = entry.getValue();
            long terminal = group.stream()
                    .filter(run -> TERMINAL.contains(run.getStatus())).count();
            long succeeded = count(group, "SUCCEEDED");
            Double rate = terminal == 0 ? null : (double) succeeded / terminal;
            List<Long> durations = group.stream()
                    .filter(run -> TERMINAL.contains(run.getStatus()))
                    .map(AgentMonitorService::durationMs)
                    .filter(java.util.Objects::nonNull).toList();
            Long avg = durations.isEmpty() ? null
                    : Math.round(durations.stream().mapToLong(Long::longValue).average().orElse(0));
            long tokens = group.stream().map(AgentRun::getTotalTokens)
                    .filter(java.util.Objects::nonNull)
                    .mapToLong(Long::longValue).sum();
            out.add(new AgentMonitorSummaryVO.ScenarioStat(
                    entry.getKey(), group.size(), rate, avg, tokens));
        }
        out.sort(Comparator.comparingLong(AgentMonitorSummaryVO.ScenarioStat::runs).reversed());
        return out;
    }

    /** 失败原因 Top；优先用 failure_code，历史 Run 保留自由文本兜底。 */
    private List<AgentMonitorSummaryVO.FailureStat> failureStats(List<AgentRun> runs) {
        Map<String, Long> byCode = new LinkedHashMap<>();
        Map<String, Long> historical = new LinkedHashMap<>();
        for (AgentRun run : runs) {
            if (!isFailureRun(run.getStatus())) {
                continue;
            }
            if (StringUtils.hasText(run.getFailureCode())) {
                byCode.merge(run.getFailureCode(), 1L, Long::sum);
            } else {
                historical.merge(normalizeFailure(run.getErrorMessage()), 1L, Long::sum);
            }
        }
        List<AgentMonitorSummaryVO.FailureStat> out = byCode.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .map(entry -> new AgentMonitorSummaryVO.FailureStat(
                        entry.getKey(), failureLabel(entry.getKey()), entry.getValue()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        // 历史 Run 合并为一条，最多挤掉第 5 条，避免老数据在看板上消失。
        if (!historical.isEmpty()) {
            long count = historical.values().stream().mapToLong(Long::longValue).sum();
            if (out.size() >= 5) {
                out = new ArrayList<>(out.subList(0, 4));
            }
            out.add(new AgentMonitorSummaryVO.FailureStat("HISTORICAL", "未分类(历史)", count));
        }
        return out.size() <= 5 ? List.copyOf(out) : List.copyOf(out.subList(0, 5));
    }

    /** 失败码是否进入分布：排除成功、运行中与等待审批。 */
    private static boolean isFailureRun(String status) {
        return "FAILED".equals(status)
                || "CANCELLED".equals(status)
                || "BUDGET_EXHAUSTED".equals(status)
                || "PAUSED".equals(status);
    }

    /** 失败码转用户可读文案；未知码原样返回。 */
    private static String failureLabel(String code) {
        com.mychat.agent.api.AgentFailureCode failure =
                com.mychat.agent.api.AgentFailureCode.fromName(code);
        return failure == null ? code : failure.userMessage();
    }

    /** 错误前缀归一化，避免整段 Prompt 进入看板。 */
    private static String normalizeFailure(String error) {
        if (!StringUtils.hasText(error)) {
            return "未分类";
        }
        String text = error.trim();
        int cut = text.indexOf('\n');
        if (cut < 0) {
            cut = text.indexOf(':');
        }
        String prefix = cut > 0 ? text.substring(0, cut) : text;
        return prefix.length() <= 120 ? prefix : prefix.substring(0, 120) + "…";
    }

    /** 已结束 Run 的耗时；缺失返回 null。 */
    private static Long durationMs(AgentRun run) {
        LocalDateTime start = run.getStartedAt() != null ? run.getStartedAt() : run.getCreatedAt();
        LocalDateTime end = run.getCompletedAt() != null ? run.getCompletedAt() : run.getUpdatedAt();
        if (start == null || end == null) {
            return null;
        }
        return Math.max(0, java.time.Duration.between(start, end).toMillis());
    }

    /** 状态计数。 */
    private static long count(List<AgentRun> runs, String status) {
        return runs.stream().filter(run -> status.equals(run.getStatus())).count();
    }

    /** 统一时间格式。 */
    private static String format(LocalDateTime time) {
        return time == null ? null : time.format(TS);
    }

    /** 窗口只允许 7/30 天。 */
    private static int normalizeDays(int days) {
        return days == 30 ? 30 : 7;
    }

    /** 列表条数限制。 */
    private static int normalizeLimit(int limit) {
        return Math.max(1, Math.min(limit, MAX_RUN_LIMIT));
    }

    private record RunStats(Map<String, Integer> steps, Map<String, Integer> tools,
                            Map<String, Integer> pendingApprovals) {
    }
}
