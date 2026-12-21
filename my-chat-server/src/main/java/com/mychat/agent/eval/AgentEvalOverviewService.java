package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 评估概览聚合：质量覆盖（按场景契约 + 按定义）、事故、复核、成本、告警与待办。
 * <p>运行事实由 AgentMonitorService 传入；本服务只读评估台账/事故/契约，不写库。
 */
@Service
public class AgentEvalOverviewService {

    private final AgentEvalAssessmentService assessments;
    private final AgentEvalIncidentService incidents;
    private final ScenarioEvaluationContractRegistry contracts;
    private final AgentEvalProperties properties;

    /** 注入台账、事故、契约与配置。 */
    public AgentEvalOverviewService(AgentEvalAssessmentService assessments,
                                    AgentEvalIncidentService incidents,
                                    ScenarioEvaluationContractRegistry contracts,
                                    AgentEvalProperties properties) {
        this.assessments = assessments;
        this.incidents = incidents;
        this.contracts = contracts;
        this.properties = properties;
    }

    /** 每个 Run 的最新质量结论（供运行明细列展示）；无服务时返回空。 */
    public Map<String, AgentEvalAssessment> latestQualityByRun(java.util.Collection<String> runIds) {
        return assessments.latestQualityByRun(runIds);
    }

    /** 人工复核队列（供闭环页签）。 */
    public List<AgentEvalAssessment> reviewQueue() {
        return assessments.reviewQueue();
    }

    /** 某 Run 的全部评估记录（供诊断抽屉）。 */
    public List<AgentEvalAssessment> assessmentsForRun(String runId) {
        return assessments.listByRun(runId);
    }

    /** 某会话的全部评估记录（供角色扮演复盘查看）。 */
    public List<AgentEvalAssessment> assessmentsForSession(String sessionId) {
        return assessments.listBySubject("SESSION", sessionId);
    }

    /** 计算评估概览。 */
    public AgentEvalOverviewVO overview(EvaluationWindow window, String scenarioFilter,
                                        List<AgentRun> runs) {
        List<AgentRun> safeRuns = runs == null ? List.of() : runs;
        List<AgentRun> succeeded = safeRuns.stream()
                .filter(run -> "SUCCEEDED".equals(run.getStatus()))
                .toList();
        List<AgentEvalAssessment> rows = assessments.listInWindow(window, scenarioFilter);
        int minSample = Math.max(1, properties.getMinSampleForRate());

        List<AgentEvalOverviewVO.DefinitionQuality> byDefinition = byDefinition(
                succeeded, rows, scenarioFilter, minSample);
        List<AgentEvalOverviewVO.QualityByScenario> byScenario = byScenario(
                succeeded, rows, scenarioFilter, minSample);
        int eligible = 0;
        int evaluated = 0;
        int skipped = 0;
        int missing = 0;
        int evalFailed = 0;
        int pass = 0;
        int warn = 0;
        int fail = 0;
        for (AgentEvalOverviewVO.QualityByScenario item : byScenario) {
            eligible += item.eligible();
            evaluated += item.evaluated();
            skipped += item.skipped();
            missing += item.missing();
            evalFailed += item.evalFailed();
            pass += item.pass();
            warn += item.warn();
            fail += item.fail();
        }
        int rateN = pass + warn + fail;
        Double passRate = rateN >= minSample && rateN > 0
                ? round3((double) pass / rateN) : null;
        AgentEvalOverviewVO.QualitySummary quality = new AgentEvalOverviewVO.QualitySummary(
                eligible, evaluated, skipped, missing, evalFailed, pass, warn, fail,
                passRate, rateN, byScenario, byDefinition);

        // 事故
        List<AgentEvalIncident> incidentRows = incidents.list(null, scenarioFilter, 500);
        Map<String, Integer> statusCount = new LinkedHashMap<>();
        Map<String, Integer> rootCount = new LinkedHashMap<>();
        int closedInWindow = 0;
        for (AgentEvalIncident row : incidentRows) {
            statusCount.merge(row.getStatus(), 1, Integer::sum);
            boolean closed = "CLOSED".equals(row.getStatus()) || "WONTFIX".equals(row.getStatus());
            if (closed) {
                LocalDateTime closedAt = row.getClosedAt() != null
                        ? row.getClosedAt() : row.getLastSeenAt();
                if (window.contains(closedAt)) {
                    closedInWindow++;
                }
            }
            if (!closed || window.contains(row.getLastSeenAt())) {
                rootCount.merge(row.getRootCauseCode(), 1, Integer::sum);
            }
        }
        List<AgentEvalOverviewVO.RootCauseCount> topRoots = rootCount.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(5)
                .map(entry -> new AgentEvalOverviewVO.RootCauseCount(entry.getKey(),
                        FailurePlaybook.get(entry.getKey()).title(), entry.getValue()))
                .toList();
        AgentEvalOverviewVO.IncidentSummary incidentSummary = new AgentEvalOverviewVO.IncidentSummary(
                statusCount.getOrDefault("OPEN", 0), statusCount.getOrDefault("TRIAGED", 0),
                statusCount.getOrDefault("REPRODUCED", 0), statusCount.getOrDefault("FIXED", 0),
                statusCount.getOrDefault("VERIFIED", 0), closedInWindow, topRoots);

        // 人工复核
        AgentEvalAssessmentService.ReviewStats reviewStats = assessments.reviewStats();
        AgentEvalOverviewVO.ReviewSummary reviewSummary = new AgentEvalOverviewVO.ReviewSummary(
                reviewStats.pending(), reviewStats.oldestPendingHours(),
                reviewStats.reviewed(), reviewStats.overrideRate());

        // 成本
        long generationTokens = safeRuns.stream()
                .mapToLong(run -> run.getTotalTokens() == null ? 0L : run.getTotalTokens())
                .sum();
        long evalTokens = rows.stream()
                .filter(row -> "LLM".equals(row.getEvaluatorType()))
                .mapToLong(row -> row.getTokens() == null ? 0 : row.getTokens())
                .sum();
        int weeklyEvalTokens = assessments.llmTokensThisWeek();
        int weeklyBudget = properties.getWeeklyTokenBudget();
        boolean weeklyExceeded = weeklyBudget > 0 && weeklyEvalTokens >= weeklyBudget;
        double ratio = generationTokens > 0 ? round3((double) evalTokens / generationTokens) : 0.0;
        List<AgentEvalOverviewVO.RunCost> topRuns = safeRuns.stream()
                .sorted(Comparator.comparingLong((AgentRun run) ->
                        run.getTotalTokens() == null ? 0L : run.getTotalTokens()).reversed())
                .limit(5)
                .map(run -> new AgentEvalOverviewVO.RunCost(run.getId(), run.getScenario(),
                        run.getTotalTokens() == null ? 0L : run.getTotalTokens()))
                .toList();
        AgentEvalOverviewVO.CostSummary costSummary = new AgentEvalOverviewVO.CostSummary(
                generationTokens, evalTokens, ratio, weeklyEvalTokens, weeklyBudget,
                weeklyExceeded, topRuns);

        // 告警与待办
        List<AgentEvalOverviewVO.AlertItem> alerts = new ArrayList<>();
        if (weeklyExceeded) {
            alerts.add(new AgentEvalOverviewVO.AlertItem("BUDGET_EXCEEDED", "评估 Token 超周预算",
                    "HIGH", "本周评估已用 " + weeklyEvalTokens + " / " + weeklyBudget
                    + " token，LLM 评估已暂停", weeklyEvalTokens));
        }
        if (evalFailed > 0) {
            alerts.add(new AgentEvalOverviewVO.AlertItem("EVAL_FAILED", "评估失败",
                    "MEDIUM", evalFailed + " 条评估未产出结果（UNKNOWN），需人工复核或重跑", evalFailed));
        }
        int repeatCount = 0;
        int oldOpenCount = 0;
        LocalDateTime now = LocalDateTime.now();
        for (AgentEvalIncident row : incidentRows) {
            boolean closed = "CLOSED".equals(row.getStatus()) || "WONTFIX".equals(row.getStatus());
            if (closed) {
                continue;
            }
            if (row.getOccurrenceCount() != null && row.getOccurrenceCount() >= 2) {
                repeatCount++;
            }
            if (row.getFirstSeenAt() != null
                    && Duration.between(row.getFirstSeenAt(), now).toDays() >= 7) {
                oldOpenCount++;
            }
        }
        if (repeatCount > 0) {
            alerts.add(new AgentEvalOverviewVO.AlertItem("INCIDENT_REPEAT", "事故重复发生",
                    "HIGH", repeatCount + " 个未关闭事故重复出现（≥2 次）", repeatCount));
        }
        if (oldOpenCount > 0) {
            alerts.add(new AgentEvalOverviewVO.AlertItem("INCIDENT_OPEN_OVER_7D", "事故超 7 天未关",
                    "MEDIUM", oldOpenCount + " 个未关闭事故已超过 7 天", oldOpenCount));
        }

        List<AgentEvalOverviewVO.TodoItem> todo = new ArrayList<>();
        if (reviewStats.pending() > 0) {
            todo.add(new AgentEvalOverviewVO.TodoItem("REVIEW_PENDING", "待人工复核",
                    reviewStats.pending(), reviewStats.oldestPendingHours(), "reviews"));
        }
        int openIncidents = 0;
        Double oldestIncidentHours = null;
        for (AgentEvalIncident row : incidentRows) {
            boolean closed = "CLOSED".equals(row.getStatus()) || "WONTFIX".equals(row.getStatus());
            if (closed) {
                continue;
            }
            openIncidents++;
            if (row.getFirstSeenAt() != null) {
                double hours = Duration.between(row.getFirstSeenAt(), now).toMinutes() / 60.0;
                if (oldestIncidentHours == null || hours > oldestIncidentHours) {
                    oldestIncidentHours = Math.round(hours * 10.0) / 10.0;
                }
            }
        }
        if (openIncidents > 0) {
            todo.add(new AgentEvalOverviewVO.TodoItem("INCIDENT_OPEN", "待处理事故",
                    openIncidents, oldestIncidentHours, "incidents"));
        }
        if (evalFailed > 0) {
            todo.add(new AgentEvalOverviewVO.TodoItem("EVAL_FAILED", "评估失败待处理",
                    evalFailed, null, "reviews"));
        }
        if (weeklyExceeded) {
            todo.add(new AgentEvalOverviewVO.TodoItem("BUDGET_EXCEEDED", "评估 Token 超周预算",
                    1, null, "cost"));
        }

        AgentEvalOverviewVO.WindowInfo windowInfo = new AgentEvalOverviewVO.WindowInfo(
                window.days(), window.from().toString(), window.to().toString(),
                EvaluationWindow.ZONE.getId());
        return new AgentEvalOverviewVO(windowInfo, quality, incidentSummary, reviewSummary,
                costSummary, alerts, todo);
    }

    /** 按启用定义计算覆盖率（质量单位跟随定义：RUN / SESSION）。 */
    private List<AgentEvalOverviewVO.DefinitionQuality> byDefinition(
            List<AgentRun> succeeded, List<AgentEvalAssessment> rows, String scenarioFilter,
            int minSample) {
        List<AgentEvalOverviewVO.DefinitionQuality> out = new ArrayList<>();
        for (EvalDefinitions.Spec spec : EvalDefinitions.active()) {
            String unit = EvalDefinitions.ROLEPLAY_RECAP.equals(spec.id()) ? "SESSION" : "RUN";
            if (StringUtils.hasText(scenarioFilter) && !spec.scenarioScope().isEmpty()
                    && !spec.scenarioScope().contains(scenarioFilter)) {
                continue;
            }
            Set<String> keys = eligibleKeys(spec.id(), spec.scenarioScope(), succeeded);
            List<AgentEvalAssessment> relevant = rows.stream()
                    .filter(row -> spec.id().equals(row.getDefinitionId()))
                    .toList();
            Counts c = count(keys, relevant, unit, minSample);
            out.add(new AgentEvalOverviewVO.DefinitionQuality(
                    spec.id(), spec.family(), unit, spec.scenarioScope(),
                    c.eligible, c.evaluated, c.skipped, c.missing, c.evalFailed,
                    c.pass, c.warn, c.fail, c.passRate, c.rateN));
        }
        return out;
    }

    /** 按场景契约聚合质量卡（只展示窗口内有成功运行或评估记录的场景）。 */
    private List<AgentEvalOverviewVO.QualityByScenario> byScenario(
            List<AgentRun> succeeded, List<AgentEvalAssessment> rows, String scenarioFilter,
            int minSample) {
        List<AgentEvalOverviewVO.QualityByScenario> out = new ArrayList<>();
        for (ScenarioEvaluationContractRegistry.Contract contract : contracts.all()) {
            String scenario = contract.scenario().name();
            if (StringUtils.hasText(scenarioFilter) && !scenario.equals(scenarioFilter)) {
                continue;
            }
            List<AgentRun> runs = succeeded.stream()
                    .filter(run -> scenario.equals(run.getScenario())).toList();
            Set<String> keys = new LinkedHashSet<>();
            if ("SESSION".equals(contract.unit())) {
                for (AgentRun run : runs) {
                    keys.add(sessionKey(run));
                }
            } else {
                for (AgentRun run : runs) {
                    keys.add(run.getId());
                }
            }
            List<String> primaryDefs = new ArrayList<>();
            for (String defId : contract.definitionIds()) {
                if (!EvalDefinitions.QUALITY_DETERMINISTIC.equals(defId)) {
                    primaryDefs.add(defId);
                }
            }
            if (primaryDefs.isEmpty()) {
                primaryDefs.add(EvalDefinitions.QUALITY_DETERMINISTIC);
            }
            List<AgentEvalAssessment> relevant = rows.stream()
                    .filter(row -> primaryDefs.contains(row.getDefinitionId()))
                    .toList();
            if (keys.isEmpty() && relevant.isEmpty()) {
                continue;
            }
            Counts c = count(keys, relevant, contract.unit(), minSample);
            LinkedHashSet<String> skipReasons = new LinkedHashSet<>();
            for (AgentEvalAssessment row : relevant) {
                if ("SKIPPED".equals(row.getVerdict()) && StringUtils.hasText(row.getSkipReason())) {
                    skipReasons.add(row.getSkipReason());
                }
            }
            if (c.missing > 0) {
                skipReasons.add("SESSION".equals(contract.unit())
                        ? "会话未结束或未提交复盘" : "未评估（未抽样/未产出/记录缺失）");
            }
            List<String> reasons = skipReasons.stream().limit(5).toList();
            out.add(new AgentEvalOverviewVO.QualityByScenario(
                    scenario, contract.unit(), c.eligible, c.evaluated, c.skipped, c.missing,
                    c.evalFailed, c.pass, c.warn, c.fail, c.passRate, c.rateN,
                    contract.sampling(), contract.note(), reasons));
        }
        return out;
    }

    /** 计算某定义/场景的合格对象键集合。 */
    private Set<String> eligibleKeys(String definitionId, List<String> scope,
                                     List<AgentRun> succeeded) {
        Set<String> keys = new LinkedHashSet<>();
        if (EvalDefinitions.ROLEPLAY_RECAP.equals(definitionId)) {
            for (AgentRun run : succeeded) {
                if ("ROLEPLAY".equals(run.getScenario())) {
                    keys.add(sessionKey(run));
                }
            }
            return keys;
        }
        for (AgentRun run : succeeded) {
            if (scope == null || scope.isEmpty() || scope.contains(run.getScenario())) {
                keys.add(run.getId());
            }
        }
        return keys;
    }

    /** 按对象键汇总结论；同一对象有多个定义时优先任意 PASS/WARN/FAIL，其次 UNKNOWN，最后 SKIPPED。 */
    private Counts count(Set<String> keys, List<AgentEvalAssessment> rows, String unit,
                         int minSample) {
        Map<String, List<AgentEvalAssessment>> byKey = new LinkedHashMap<>();
        for (AgentEvalAssessment row : rows) {
            String key = "SESSION".equals(unit) ? row.getSubjectId() : row.getRunId();
            if (key != null && keys.contains(key)) {
                byKey.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
            }
        }
        int evaluated = 0;
        int skipped = 0;
        int evalFailed = 0;
        int pass = 0;
        int warn = 0;
        int fail = 0;
        int missing = 0;
        for (String key : keys) {
            List<AgentEvalAssessment> list = byKey.get(key);
            if (list == null || list.isEmpty()) {
                missing++;
                continue;
            }
            AgentEvalAssessment decisive = null;
            AgentEvalAssessment unknown = null;
            for (AgentEvalAssessment row : list) {
                String verdict = row.getVerdict();
                if ("PASS".equals(verdict) || "WARN".equals(verdict) || "FAIL".equals(verdict)) {
                    if (decisive == null || later(row, decisive)) {
                        decisive = row;
                    }
                } else if ("UNKNOWN".equals(verdict) || "INFO".equals(verdict)) {
                    if (unknown == null || later(row, unknown)) {
                        unknown = row;
                    }
                }
            }
            if (decisive != null) {
                evaluated++;
                switch (decisive.getVerdict()) {
                    case "PASS" -> pass++;
                    case "WARN" -> warn++;
                    default -> fail++;
                }
            } else if (unknown != null) {
                evalFailed++;
            } else {
                skipped++;
            }
        }
        int rateN = pass + warn + fail;
        Double passRate = rateN >= minSample && rateN > 0 ? round3((double) pass / rateN) : null;
        return new Counts(keys.size(), evaluated, skipped, missing, evalFailed, pass, warn, fail,
                passRate, rateN);
    }

    /** 是否比当前结论更晚（按发生时间/创建时间）。 */
    private static boolean later(AgentEvalAssessment candidate, AgentEvalAssessment current) {
        LocalDateTime a = candidate.getOccurredAt() != null
                ? candidate.getOccurredAt() : candidate.getCreatedAt();
        LocalDateTime b = current.getOccurredAt() != null
                ? current.getOccurredAt() : current.getCreatedAt();
        if (a == null) {
            return false;
        }
        return b == null || a.isAfter(b);
    }

    /** 会话键：优先 businessRef，其次 conversationId，最后 runId。 */
    private static String sessionKey(AgentRun run) {
        if (StringUtils.hasText(run.getBusinessRef())) {
            return run.getBusinessRef();
        }
        if (StringUtils.hasText(run.getConversationId())) {
            return run.getConversationId();
        }
        return run.getId();
    }

    /** 保留三位小数。 */
    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    /** 计数中间态。 */
    private static final class Counts {
        private final int eligible;
        private final int evaluated;
        private final int skipped;
        private final int missing;
        private final int evalFailed;
        private final int pass;
        private final int warn;
        private final int fail;
        private final Double passRate;
        private final int rateN;

        private Counts(int eligible, int evaluated, int skipped, int missing, int evalFailed,
                       int pass, int warn, int fail, Double passRate, int rateN) {
            this.eligible = eligible;
            this.evaluated = evaluated;
            this.skipped = skipped;
            this.missing = missing;
            this.evalFailed = evalFailed;
            this.pass = pass;
            this.warn = warn;
            this.fail = fail;
            this.passRate = passRate;
            this.rateN = rateN;
        }
    }
}
