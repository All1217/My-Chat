package com.mychat.apps.papertrade.monitor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiRun;
import com.mychat.apps.papertrade.trader.entity.vo.PaperAiDecisionVO;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import com.mychat.apps.papertrade.trader.mapper.PaperAiRunMapper;
import com.mychat.apps.papertrade.workflow.entity.vo.PaperWorkflowStepStatusVO;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 模拟炒股交易轮只读监测。 */
@Service
public class PaperTradeMonitorService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");
    private static final int MAX_RUNS = 1000;

    private final PaperAiRunMapper runMapper;
    private final PaperAiDecisionMapper decisionMapper;
    private final PaperOrderMapper orderMapper;
    private final AgentRunMapper agentRunMapper;
    private final AgentRunStepMapper agentStepMapper;
    private final ObjectMapper objectMapper;

    /** 注入交易/Agent 只读依赖。 */
    public PaperTradeMonitorService(PaperAiRunMapper runMapper,
                                    PaperAiDecisionMapper decisionMapper,
                                    PaperOrderMapper orderMapper,
                                    AgentRunMapper agentRunMapper,
                                    AgentRunStepMapper agentStepMapper,
                                    ObjectMapper objectMapper) {
        this.runMapper = runMapper;
        this.decisionMapper = decisionMapper;
        this.orderMapper = orderMapper;
        this.agentRunMapper = agentRunMapper;
        this.agentStepMapper = agentStepMapper;
        this.objectMapper = objectMapper;
    }

    /** 汇总交易轮。 */
    public PaperTradeMonitorSummaryVO summary(int days) {
        int window = normalizeDays(days);
        List<Snapshot> snapshots = snapshots(loadRuns(window));
        long terminal = snapshots.stream().filter(s -> terminal(s.run())).count();
        long succeeded = snapshots.stream()
                .filter(s -> "SUCCEEDED".equals(s.run().getStatus())).count();
        long failed = snapshots.stream()
                .filter(s -> "FAILED".equals(s.run().getStatus())).count();
        long idle = snapshots.stream().filter(s -> "NO_CANDIDATE".equals(s.outcome())).count();
        long knownOutcome = snapshots.stream()
                .filter(s -> StringUtils.hasText(s.outcome())).count();
        long retried = snapshots.stream()
                .filter(s -> s.attempts() != null && s.attempts() > 1).count();
        long knownAttempts = snapshots.stream()
                .filter(s -> s.attempts() != null).count();
        long contractPassed = snapshots.stream()
                .filter(s -> "PASSED".equals(s.contract())).count();
        long contractViolated = snapshots.stream()
                .filter(s -> "VIOLATED".equals(s.contract())).count();
        long knownContract = contractPassed + contractViolated;
        long decisions = snapshots.stream().mapToLong(s -> s.decisions().size()).sum();
        long orders = snapshots.stream().mapToLong(s -> s.orderCount()).sum();
        PaperTradeMonitorSummaryVO.Totals totals = new PaperTradeMonitorSummaryVO.Totals(
                snapshots.size(), terminal, succeeded, failed, idle, retried,
                contractPassed, contractViolated, snapshots.size() - knownContract,
                decisions, orders);
        PaperTradeMonitorSummaryVO.Rates rates = new PaperTradeMonitorSummaryVO.Rates(
                rate(succeeded, terminal), rate(idle, knownOutcome),
                rate(retried, knownAttempts), rate(contractPassed, knownContract));
        return new PaperTradeMonitorSummaryVO(window,
                LocalDateTime.now(ZONE).format(TS), totals, rates,
                trend(snapshots, window), failures(snapshots), sources(snapshots));
    }

    /** 交易轮明细。 */
    public List<PaperTradeMonitorRunVO> runs(int days) {
        List<Snapshot> snapshots = snapshots(loadRuns(normalizeDays(days)));
        List<PaperTradeMonitorRunVO> out = new ArrayList<>();
        for (Snapshot snapshot : snapshots) {
            out.add(toRunVo(snapshot));
        }
        return out;
    }

    /** 单轮详情。 */
    public PaperTradeMonitorDetailVO detail(String id) {
        PaperAiRun run = runMapper.selectById(id);
        if (run == null) {
            throw new IllegalArgumentException("AI 轮次不存在");
        }
        Snapshot snapshot = snapshots(List.of(run)).get(0);
        List<PaperAiDecisionVO> decisions = new ArrayList<>();
        for (PaperAiDecision decision : snapshot.decisions()) {
            decisions.add(toDecisionVo(decision));
        }
        return new PaperTradeMonitorDetailVO(toRunVo(snapshot), snapshot.domainSteps(),
                decisions, run.getRawResponse(), run.getContextJson(), run.getErrorMessage());
    }

    /** 读取窗口内交易轮。 */
    private List<PaperAiRun> loadRuns(int days) {
        LocalDateTime since = LocalDateTime.now(ZONE).minusDays(days);
        return runMapper.selectList(new LambdaQueryWrapper<PaperAiRun>()
                .ge(PaperAiRun::getCreatedAt, since)
                .orderByDesc(PaperAiRun::getCreatedAt)
                .last("LIMIT " + MAX_RUNS));
    }

    /** 批量组装交易轮、决策、订单、Agent 与契约。 */
    private List<Snapshot> snapshots(List<PaperAiRun> runs) {
        if (runs.isEmpty()) {
            return List.of();
        }
        List<String> runIds = runs.stream().map(PaperAiRun::getId).toList();
        List<PaperAiDecision> decisions = decisionMapper.selectList(
                new LambdaQueryWrapper<PaperAiDecision>()
                        .in(PaperAiDecision::getRunId, runIds)
                        .orderByAsc(PaperAiDecision::getCreatedAt));
        Map<String, List<PaperAiDecision>> decisionsByRun = new HashMap<>();
        for (PaperAiDecision decision : decisions) {
            decisionsByRun.computeIfAbsent(decision.getRunId(), key -> new ArrayList<>())
                    .add(decision);
        }
        List<String> decisionIds = decisions.stream().map(PaperAiDecision::getId).toList();
        Map<String, Integer> ordersByDecision = new HashMap<>();
        if (!decisionIds.isEmpty()) {
            for (PaperOrder order : orderMapper.selectList(new LambdaQueryWrapper<PaperOrder>()
                    .in(PaperOrder::getDecisionId, decisionIds))) {
                ordersByDecision.merge(order.getDecisionId(), 1, Integer::sum);
            }
        }
        List<AgentRun> agents = agentRunMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .in(AgentRun::getBusinessRef, runIds)
                .eq(AgentRun::getScenario, "PAPER_TRADER")
                .orderByDesc(AgentRun::getCreatedAt));
        Map<String, AgentRun> agentByRun = new HashMap<>();
        for (AgentRun agent : agents) {
            agentByRun.putIfAbsent(agent.getBusinessRef(), agent);
        }
        List<String> agentIds = agents.stream().map(AgentRun::getId).toList();
        Map<String, String> contractByAgent = new HashMap<>();
        if (!agentIds.isEmpty()) {
            for (AgentRunStep step : agentStepMapper.selectList(
                    new LambdaQueryWrapper<AgentRunStep>()
                            .in(AgentRunStep::getRunId, agentIds)
                            .eq(AgentRunStep::getActionId, "paper_trade_review")
                            .orderByAsc(AgentRunStep::getSequenceNo))) {
                String contract = step.getMetadata() == null ? null
                        : String.valueOf(step.getMetadata().get("outputContract"));
                if (StringUtils.hasText(contract) && !"null".equals(contract)) {
                    contractByAgent.put(step.getRunId(), contract);
                }
            }
        }
        List<Snapshot> out = new ArrayList<>();
        for (PaperAiRun run : runs) {
            List<PaperAiDecision> runDecisions = decisionsByRun.getOrDefault(run.getId(), List.of());
            int orderCount = 0;
            for (PaperAiDecision decision : runDecisions) {
                orderCount += ordersByDecision.getOrDefault(decision.getId(), 0);
            }
            TraceFields trace = parseTrace(run.getFrameworkTrace());
            AgentRun agent = agentByRun.get(run.getId());
            String contract = agent == null ? null : contractByAgent.get(agent.getId());
            out.add(new Snapshot(run, trace.outcome(), trace.attempts(), trace.failureClass(),
                    trace.emptyWithCandidates(), contract, agent, runDecisions,
                    orderCount, trace.steps()));
        }
        return out;
    }

    /** 解析 framework_trace 的监测字段与 domainSteps。 */
    private TraceFields parseTrace(String trace) {
        if (!StringUtils.hasText(trace)) {
            return new TraceFields(null, null, null, false, List.of());
        }
        try {
            JsonNode root = objectMapper.readTree(trace);
            Integer attempts = root.has("aiAttempts") && root.get("aiAttempts").canConvertToInt()
                    ? root.get("aiAttempts").asInt() : null;
            boolean emptyWithCandidates = root.has("emptyWithCandidates")
                    && root.get("emptyWithCandidates").asBoolean(false);
            List<PaperWorkflowStepStatusVO> steps = new ArrayList<>();
            JsonNode domain = root.path("domainSteps");
            if (domain.isArray()) {
                for (JsonNode node : domain) {
                    PaperWorkflowStepStatusVO step = new PaperWorkflowStepStatusVO();
                    step.setStep(text(node, "step"));
                    step.setStatus(text(node, "status"));
                    step.setSummary(text(node, "summary"));
                    step.setError(text(node, "error"));
                    steps.add(step);
                }
            }
            return new TraceFields(text(root, "roundOutcome"), attempts,
                    text(root, "failureClass"), emptyWithCandidates, steps);
        } catch (Exception exception) {
            return new TraceFields(null, null, null, false, List.of());
        }
    }

    /** 汇总趋势。 */
    private List<PaperTradeMonitorSummaryVO.TrendPoint> trend(List<Snapshot> snapshots, int days) {
        Map<LocalDate, long[]> byDay = new HashMap<>();
        for (Snapshot snapshot : snapshots) {
            LocalDateTime created = snapshot.run().getCreatedAt();
            if (created == null) {
                continue;
            }
            long[] values = byDay.computeIfAbsent(created.toLocalDate(), key -> new long[4]);
            if ("SUCCEEDED".equals(snapshot.run().getStatus())) {
                values[0]++;
            }
            if ("NO_CANDIDATE".equals(snapshot.outcome())) {
                values[1]++;
            }
            if ("FAILED".equals(snapshot.run().getStatus())) {
                values[2]++;
            }
            if (snapshot.attempts() != null && snapshot.attempts() > 1) {
                values[3]++;
            }
        }
        List<PaperTradeMonitorSummaryVO.TrendPoint> out = new ArrayList<>();
        LocalDate today = LocalDate.now(ZONE);
        for (int i = days - 1; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            long[] values = byDay.getOrDefault(date, new long[4]);
            out.add(new PaperTradeMonitorSummaryVO.TrendPoint(
                    date.format(DAY), values[0], values[1], values[2], values[3]));
        }
        return out;
    }

    /** 失败类型；旧失败归未分类并标记 unknown。 */
    private List<PaperTradeMonitorSummaryVO.FailureStat> failures(List<Snapshot> snapshots) {
        Map<String, long[]> counts = new LinkedHashMap<>();
        for (Snapshot snapshot : snapshots) {
            if (!"FAILED".equals(snapshot.run().getStatus())) {
                continue;
            }
            boolean unknown = !StringUtils.hasText(snapshot.failureClass());
            String key = unknown ? "未分类" : snapshot.failureClass();
            long[] value = counts.computeIfAbsent(key, k -> new long[2]);
            value[0]++;
            if (unknown) {
                value[1] = 1;
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new PaperTradeMonitorSummaryVO.FailureStat(
                        entry.getKey(), entry.getValue()[0], entry.getValue()[1] == 1))
                .toList();
    }

    /** 决策来源计数；null/空归 UNKNOWN。 */
    private List<PaperTradeMonitorSummaryVO.DecisionSourceStat> sources(List<Snapshot> snapshots) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Snapshot snapshot : snapshots) {
            for (PaperAiDecision decision : snapshot.decisions()) {
                String source = StringUtils.hasText(decision.getSource())
                        ? decision.getSource() : "UNKNOWN";
                counts.merge(source, 1L, Long::sum);
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new PaperTradeMonitorSummaryVO.DecisionSourceStat(
                        entry.getKey(), entry.getValue()))
                .toList();
    }

    /** 转明细行。 */
    private PaperTradeMonitorRunVO toRunVo(Snapshot snapshot) {
        PaperAiRun run = snapshot.run();
        return new PaperTradeMonitorRunVO(
                run.getId(), format(run.getCreatedAt()), format(run.getFinishedAt()),
                run.getStatus(), snapshot.outcome(), snapshot.attempts(),
                snapshot.contract(), snapshot.failureClass(), snapshot.emptyWithCandidates(),
                snapshot.decisions().size(), snapshot.orderCount(),
                snapshot.agent() == null ? null : snapshot.agent().getTotalTokens(),
                snapshot.agent() == null ? null : snapshot.agent().getId(),
                durationMs(run), run.getErrorMessage());
    }

    /** 决策 VO；包含来源。 */
    private PaperAiDecisionVO toDecisionVo(PaperAiDecision decision) {
        PaperAiDecisionVO vo = new PaperAiDecisionVO();
        vo.setId(decision.getId());
        vo.setRunId(decision.getRunId());
        vo.setAction(decision.getAction());
        vo.setSymbol(decision.getSymbol());
        vo.setName(decision.getName());
        vo.setQty(decision.getQty());
        vo.setRefPrice(decision.getRefPrice());
        vo.setConfidence(decision.getConfidence());
        vo.setRationale(decision.getRationale());
        vo.setExecStatus(decision.getExecStatus());
        vo.setSkipReason(decision.getSkipReason());
        vo.setOrderId(decision.getOrderId());
        vo.setSource(decision.getSource());
        vo.setCreatedAt(format(decision.getCreatedAt()));
        return vo;
    }

    /** 业务终态。 */
    private static boolean terminal(PaperAiRun run) {
        return "SUCCEEDED".equals(run.getStatus()) || "FAILED".equals(run.getStatus());
    }

    /** 比率；无样本为 null。 */
    private static Double rate(long numerator, long denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }

    /** 时间格式。 */
    private static String format(LocalDateTime time) {
        return time == null ? null : time.format(TS);
    }

    /** JSON 字段文本。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    /** 轮次耗时。 */
    private static Long durationMs(PaperAiRun run) {
        if (run.getCreatedAt() == null || run.getFinishedAt() == null) {
            return null;
        }
        return Math.max(0, Duration.between(run.getCreatedAt(), run.getFinishedAt()).toMillis());
    }

    /** 允许 7/30 天窗口。 */
    private static int normalizeDays(int days) {
        return days == 30 ? 30 : 7;
    }

    private record TraceFields(String outcome, Integer attempts, String failureClass,
                               boolean emptyWithCandidates,
                               List<PaperWorkflowStepStatusVO> steps) {
    }

    private record Snapshot(PaperAiRun run, String outcome, Integer attempts,
                            String failureClass, boolean emptyWithCandidates,
                            String contract, AgentRun agent,
                            List<PaperAiDecision> decisions, int orderCount,
                            List<PaperWorkflowStepStatusVO> domainSteps) {
    }
}
