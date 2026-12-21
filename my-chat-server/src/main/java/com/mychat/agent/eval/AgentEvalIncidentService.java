package com.mychat.agent.eval;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentEvalIncidentMapper;
import com.mychat.mapper.AgentRunMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 失败事故台账：异常终态自动建单、同指纹合并、状态机流转、转回归用例、历史回填。
 * <p>
 * 所有写操作对主链路 fail-open：事故写入失败只告警，不影响已落库 Run。
 */
@Service
public class AgentEvalIncidentService {

    private static final Logger log = LoggerFactory.getLogger(AgentEvalIncidentService.class);

    /** 合法状态流转。 */
    private static final Map<String, List<String>> TRANSITIONS = Map.of(
            "OPEN", List.of("TRIAGED", "WONTFIX"),
            "TRIAGED", List.of("REPRODUCED", "FIXED", "WONTFIX"),
            "REPRODUCED", List.of("FIXED", "WONTFIX"),
            "FIXED", List.of("VERIFIED", "WONTFIX"),
            "VERIFIED", List.of("CLOSED", "FIXED"),
            "CLOSED", List.of("OPEN"),
            "WONTFIX", List.of("OPEN"));

    private final AgentEvalIncidentMapper incidentMapper;
    private final AgentRunMapper runMapper;
    private final AgentRunRepository repository;
    private final AgentFailureDiagnosisService diagnosisService;
    private final AgentEvalProperties properties;
    private final ObjectMapper objectMapper;

    /** 注入台账/运行仓库/诊断/配置与 JSON 编解码。 */
    public AgentEvalIncidentService(AgentEvalIncidentMapper incidentMapper,
                                    AgentRunMapper runMapper,
                                    AgentRunRepository repository,
                                    AgentFailureDiagnosisService diagnosisService,
                                    AgentEvalProperties properties,
                                    ObjectMapper objectMapper) {
        this.incidentMapper = incidentMapper;
        this.runMapper = runMapper;
        this.repository = repository;
        this.diagnosisService = diagnosisService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * Run 结束后的钩子：异常终态生成/合并事故；控制类、等待审批与成功 Run 跳过。
     * 幂等：同一 run 已建单则直接返回旧单。
     */
    public AgentEvalIncident onRunTerminal(String runId) {
        if (!properties.isEnabled() || !StringUtils.hasText(runId)) {
            return null;
        }
        try {
            AgentRun run = repository.require(runId);
            if (run == null || "SUCCEEDED".equals(run.getStatus())
                    || "RUNNING".equals(run.getStatus())) {
                return null;
            }
            AgentEvalIncident existing = findByRunId(runId);
            if (existing != null) {
                return existing;
            }
            List<AgentRunStep> steps = repository.listSteps(runId);
            List<AgentApproval> approvals = repository.listApprovals(runId);
            RunDiagnosis diagnosis = diagnosisService.diagnose(run, steps, approvals);
            if (!diagnosisService.incidentWorthy(diagnosis)) {
                return null;
            }
            return upsert(run, diagnosis, steps);
        } catch (RuntimeException exception) {
            log.warn("生成失败事故失败 runId={}: {}", runId, exception.getMessage());
            return null;
        }
    }

    /** 按指纹创建或累加事故（部分唯一索引保证并发下仅一个未关闭单）。 */
    private AgentEvalIncident upsert(AgentRun run, RunDiagnosis diagnosis,
                                     List<AgentRunStep> steps) {
        LocalDateTime now = LocalDateTime.now();
        String fingerprint = fingerprint(run.getScenario(), diagnosis.failureCode(),
                diagnosis.rootCauseCode(), run.getErrorMessage());
        AgentEvalIncident open = findOpenByFingerprint(fingerprint);
        if (open != null) {
            open.setOccurrenceCount((open.getOccurrenceCount() == null ? 1
                    : open.getOccurrenceCount()) + 1);
            open.setLastRunId(run.getId());
            open.setLastSeenAt(now);
            open.setUpdatedAt(now);
            if (open.getEvidenceStepId() == null) {
                open.setEvidenceStepId(diagnosis.originStepId());
            }
            incidentMapper.updateById(open);
            return open;
        }
        AgentEvalIncident row = new AgentEvalIncident();
        row.setId("inc-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        row.setRunId(run.getId());
        row.setLastRunId(run.getId());
        row.setScenario(run.getScenario());
        row.setFailureCode(diagnosis.failureCode());
        row.setRootCauseCode(diagnosis.rootCauseCode());
        row.setRootCauseDetail(AgentEvalSanitizer.errorSummary(diagnosis.explanation()));
        row.setFingerprint(fingerprint);
        row.setOccurrenceCount(1);
        row.setEvidenceStepId(diagnosis.originStepId());
        row.setSeverity(diagnosis.severity());
        row.setStatus("OPEN");
        row.setFirstSeenAt(now);
        row.setLastSeenAt(now);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        try {
            incidentMapper.insert(row);
            return row;
        } catch (RuntimeException exception) {
            // 并发插入撞部分唯一索引：回读已存在的事故并累加
            AgentEvalIncident raced = findOpenByFingerprint(fingerprint);
            if (raced != null) {
                raced.setOccurrenceCount((raced.getOccurrenceCount() == null ? 1
                        : raced.getOccurrenceCount()) + 1);
                raced.setLastRunId(run.getId());
                raced.setLastSeenAt(now);
                raced.setUpdatedAt(now);
                incidentMapper.updateById(raced);
                return raced;
            }
            throw exception;
        }
    }

    /** 质量评估 FAIL 时的质量事故（rootCause=QUALITY_LOW），同指纹合并；不影响 Run 终态。 */
    public AgentEvalIncident onQualityFailed(AgentRun run, String definitionId, String verdict,
                                             String summary) {
        if (!properties.isEnabled() || run == null || run.getId() == null) {
            return null;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            String rootCause = "QUALITY_LOW";
            String fingerprint = fingerprint(run.getScenario(), "QUALITY", rootCause,
                    definitionId + "|" + verdict);
            AgentEvalIncident open = findOpenByFingerprint(fingerprint);
            if (open != null) {
                open.setOccurrenceCount((open.getOccurrenceCount() == null ? 1
                        : open.getOccurrenceCount()) + 1);
                open.setLastRunId(run.getId());
                open.setLastSeenAt(now);
                open.setUpdatedAt(now);
                incidentMapper.updateById(open);
                return open;
            }
            AgentEvalIncident row = new AgentEvalIncident();
            row.setId("inc-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
            row.setRunId(run.getId());
            row.setLastRunId(run.getId());
            row.setScenario(run.getScenario());
            row.setFailureCode("QUALITY");
            row.setRootCauseCode(rootCause);
            row.setRootCauseDetail(AgentEvalSanitizer.errorSummary(summary));
            row.setFingerprint(fingerprint);
            row.setOccurrenceCount(1);
            row.setSeverity("MEDIUM");
            row.setStatus("OPEN");
            row.setFirstSeenAt(now);
            row.setLastSeenAt(now);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            incidentMapper.insert(row);
            return row;
        } catch (RuntimeException exception) {
            log.warn("生成质量事故失败 runId={}: {}", run.getId(), exception.getMessage());
            return null;
        }
    }

    /** 历史回填：扫描窗口内非成功、非控制类、尚无事故的 Run，幂等补单。 */
    public int backfill(int days) {
        if (!properties.isEnabled()) {
            return 0;
        }
        EvaluationWindow window = EvaluationWindow.of(days <= 0
                ? properties.getIncidentBackfillDays() : days);
        List<AgentRun> runs = runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .ge(AgentRun::getCreatedAt, window.from())
                .orderByAsc(AgentRun::getCreatedAt));
        int created = 0;
        for (AgentRun run : runs) {
            if (run.getStatus() == null || "SUCCEEDED".equals(run.getStatus())
                    || "RUNNING".equals(run.getStatus())) {
                continue;
            }
            if (findByRunId(run.getId()) != null) {
                continue;
            }
            AgentEvalIncident result = onRunTerminal(run.getId());
            if (result != null) {
                created++;
            }
        }
        return created;
    }

    /** 查询事故列表；按最近出现倒序。 */
    public List<AgentEvalIncident> list(String status, String scenario, int limit) {
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 100 : limit, 500));
        return incidentMapper.selectList(new LambdaQueryWrapper<AgentEvalIncident>()
                .eq(StringUtils.hasText(status), AgentEvalIncident::getStatus, status)
                .eq(StringUtils.hasText(scenario), AgentEvalIncident::getScenario, scenario)
                .orderByDesc(AgentEvalIncident::getLastSeenAt)
                .last("LIMIT " + safeLimit));
    }

    /** 按 Run 批量取事故（取最新一条），供明细/诊断视图关联。 */
    public Map<String, AgentEvalIncident> byRunIds(Collection<String> runIds) {
        Map<String, AgentEvalIncident> out = new LinkedHashMap<>();
        if (runIds == null || runIds.isEmpty()) {
            return out;
        }
        List<AgentEvalIncident> rows = incidentMapper.selectList(new LambdaQueryWrapper<AgentEvalIncident>()
                .in(AgentEvalIncident::getRunId, runIds)
                .or()
                .in(AgentEvalIncident::getLastRunId, runIds)
                .orderByDesc(AgentEvalIncident::getLastSeenAt));
        for (AgentEvalIncident row : rows) {
            out.putIfAbsent(row.getRunId(), row);
            if (row.getLastRunId() != null) {
                out.putIfAbsent(row.getLastRunId(), row);
            }
        }
        return out;
    }

    /** 取未被关闭的事故（用于待办/汇总）。 */
    public List<AgentEvalIncident> openIncidents() {
        return incidentMapper.selectList(new LambdaQueryWrapper<AgentEvalIncident>()
                .in(AgentEvalIncident::getStatus,
                        List.of("OPEN", "TRIAGED", "REPRODUCED", "FIXED", "VERIFIED"))
                .orderByAsc(AgentEvalIncident::getFirstSeenAt));
    }

    /** 查询单条事故。 */
    public AgentEvalIncident require(String id) {        AgentEvalIncident row = incidentMapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("事故不存在: " + id);
        }
        return row;
    }

    /** 按 Run 查事故（包含被合并后的 last_run_id）；同指纹合并后仍能在诊断里看到事故。 */
    public AgentEvalIncident findByRunId(String runId) {
        List<AgentEvalIncident> rows = incidentMapper.selectList(new LambdaQueryWrapper<AgentEvalIncident>()
                .and(wrapper -> wrapper.eq(AgentEvalIncident::getRunId, runId)
                        .or()
                        .eq(AgentEvalIncident::getLastRunId, runId))
                .orderByDesc(AgentEvalIncident::getLastSeenAt)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 状态流转；非法跳转抛 IllegalArgumentException。
     *
     * @param operator 操作人（单用户默认 local）
     */
    public AgentEvalIncident transition(String id, String target, String note, String operator) {
        AgentEvalIncident row = require(id);
        String normalized = target == null ? "" : target.trim().toUpperCase();
        List<String> allowed = TRANSITIONS.getOrDefault(row.getStatus(), List.of());
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException("非法状态流转: " + row.getStatus() + " → " + normalized);
        }
        LocalDateTime now = LocalDateTime.now();
        row.setStatus(normalized);
        if (StringUtils.hasText(note)) {
            row.setFixNote(note.trim());
        }
        if ("VERIFIED".equals(normalized)) {
            row.setVerifiedAt(now);
            row.setVerifiedBy(StringUtils.hasText(operator) ? operator : "local");
        }
        if ("CLOSED".equals(normalized) || "WONTFIX".equals(normalized)) {
            row.setClosedAt(now);
        }
        if ("OPEN".equals(normalized)) {
            row.setClosedAt(null);
        }
        row.setUpdatedAt(now);
        incidentMapper.updateById(row);
        return row;
    }

    /**
     * 导出回归用例到 inbox 目录，并把事故推进到 REPRODUCED。
     *
     * @return {path, caseId, runnable}
     */
    public Map<String, Object> toCase(String id) {
        AgentEvalIncident row = require(id);
        AgentRun run = repository.require(row.getRunId());
        List<AgentRunStep> steps = repository.listSteps(row.getRunId());
        List<AgentApproval> approvals = repository.listApprovals(row.getRunId());
        RunDiagnosis diagnosis = diagnosisService.diagnose(run, steps, approvals);
        String rootCause = row.getRootCauseCode();
        Map<String, Object> evalCase = buildCase(row, diagnosis, steps);
        Path inbox = Path.of(properties.getInboxDir()).toAbsolutePath().normalize();
        String fileName = "incident-" + row.getId() + ".json";
        try {
            Files.createDirectories(inbox);
            Path file = inbox.resolve(fileName);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), evalCase);
            LocalDateTime now = LocalDateTime.now();
            row.setCaseRef(file.toString());
            if ("OPEN".equals(row.getStatus()) || "TRIAGED".equals(row.getStatus())) {
                row.setStatus("REPRODUCED");
            }
            row.setUpdatedAt(now);
            incidentMapper.updateById(row);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("path", file.toString());
            out.put("caseId", evalCase.get("id"));
            out.put("runnable", evalCase.get("runnable"));
            out.put("rootCauseCode", rootCause);
            return out;
        } catch (Exception exception) {
            throw new IllegalStateException("导出回归用例失败: " + exception.getMessage(), exception);
        }
    }

    /** 按根因生成可执行的 EvalCase 草稿；暂不能机制复现的根因标 runnable=false。 */
    private Map<String, Object> buildCase(AgentEvalIncident incident, RunDiagnosis diagnosis,
                                          List<AgentRunStep> steps) {
        String rootCause = incident.getRootCauseCode();
        String scenario = incident.getScenario();
        boolean runnable = true;
        List<String> actions = actionIds(steps);
        if (actions.isEmpty()) {
            actions = List.of("general");
        }
        int maxSteps = Math.max(2, actions.size() + 2);
        int maxToolCalls = Math.max(2, actions.size() + 2);
        String answerPolicy = "direct";
        List<Map<String, Object>> stubTurns = new ArrayList<>();
        Map<String, Object> expect = new LinkedHashMap<>();
        if ("ROLEPLAY_FINISH_REJECTED".equals(rootCause)) {
            scenario = "ROLEPLAY";
            actions = List.of("roleplay");
            maxSteps = 4;
            maxToolCalls = 1;
            answerPolicy = "roleplay";
            for (int i = 0; i < 4; i++) {
                stubTurns.add(stubTurn(null, Map.of(
                        "actionId", "", "instruction", "", "parameters", Map.of(),
                        "finish", true, "finalOutput", "已回复", "reason", "completed")));
            }
            expect.put("status", "FAILED");
            expect.put("failureCode", "DECISION_ERROR");
            expect.put("terminationReason", "DECISION_ERROR");
            expect.put("guardRule", "FINISH_REJECTED");
        } else if ("DECISION_PARSE".equals(rootCause)) {
            answerPolicy = "direct";
            stubTurns.add(stubTurn("not-json-output", null));
            stubTurns.add(stubTurn("not-json-output", null));
            expect.put("status", "FAILED");
            expect.put("failureCode", "DECISION_ERROR");
            expect.put("terminationReason", "DECISION_ERROR");
        } else if ("DECISION_EMPTY".equals(rootCause)) {
            // 空结果分支只在自定义 DecisionEngine 返回 null 时触发，暂不能经结构化引擎机制复现
            runnable = false;
            stubTurns.add(stubTurn("null", null));
            expect.put("status", "FAILED");
            expect.put("failureCode", "DECISION_ERROR");
        } else {
            runnable = false;
            stubTurns.add(stubTurn(null, Map.of(
                    "actionId", "", "instruction", "", "parameters", Map.of(),
                    "finish", true, "finalOutput", "done", "reason", "completed")));
            if (StringUtils.hasText(incident.getFailureCode())) {
                expect.put("failureCode", incident.getFailureCode());
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", "incident-" + incident.getId());
        out.put("scenario", scenario);
        out.put("layer", "incident");
        out.put("runnable", runnable);
        out.put("answerPolicy", answerPolicy);
        out.put("goal", "事故回归：" + incident.getRootCauseCode() + "（" + incident.getScenario() + "）");
        out.put("actions", actions);
        out.put("tools", List.of());
        out.put("maxSteps", maxSteps);
        out.put("maxToolCalls", maxToolCalls);
        out.put("parameters", Map.of());
        out.put("failingActions", List.of());
        out.put("askTools", List.of());
        out.put("actionToolGroups", Map.of());
        out.put("actionToolCalls", Map.of());
        out.put("actionObservations", Map.of());
        out.put("completedSteps", List.of());
        out.put("stubTurns", stubTurns);
        out.put("missingActions", List.of());
        out.put("blockedActions", List.of());
        out.put("actionDelayMs", 0);
        out.put("expect", expect);
        return out;
    }

    /** 构造一轮 stub：raw 优先（原始模型输出），否则 response 由 EvalHarness 序列化。 */
    private Map<String, Object> stubTurn(String raw, Map<String, Object> response) {
        Map<String, Object> turn = new LinkedHashMap<>();
        if (raw != null) {
            turn.put("raw", raw);
        } else {
            turn.put("response", response);
        }
        turn.put("promptTokens", 40);
        turn.put("completionTokens", 10);
        turn.put("model", "stub-model");
        return turn;
    }

    /** 从已执行动作提取 actionId 列表。 */
    private List<String> actionIds(List<AgentRunStep> steps) {
        List<String> out = new ArrayList<>();
        for (AgentRunStep step : steps) {
            if (step.getActionId() != null && !step.getActionId().isBlank()
                    && !out.contains(step.getActionId())) {
                out.add(step.getActionId());
            }
        }
        return out;
    }

    /** 指纹：场景 + 失败码 + 根因 + 归一化错误前缀，截断 160。 */
    public static String fingerprint(String scenario, String failureCode, String rootCause,
                                     String error) {
        String prefix = normalize(error);
        String raw = (scenario == null ? "" : scenario) + "|"
                + (StringUtils.hasText(failureCode) ? failureCode : "") + "|"
                + (rootCause == null ? "" : rootCause) + "|" + prefix;
        if (raw.length() <= 160) {
            return raw;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", hash[i]));
            }
            return raw.substring(0, 120) + "#" + sb;
        } catch (Exception exception) {
            return raw.substring(0, 160);
        }
    }

    /** 错误前缀归一化：首行/冒号前截断，避免整段 Prompt 入指纹。 */
    private static String normalize(String error) {
        if (error == null || error.isBlank()) {
            return "";
        }
        String text = error.trim();
        int cut = text.indexOf('\n');
        if (cut < 0) {
            cut = text.indexOf(':');
        }
        String prefix = cut > 0 ? text.substring(0, cut) : text;
        prefix = prefix.replaceAll("\\d+", "N");
        return prefix.length() <= 60 ? prefix : prefix.substring(0, 60);
    }

    /** 查找同指纹未关闭事故；用内存过滤避开部分唯一索引的查询方言差异。 */
    private AgentEvalIncident findOpenByFingerprint(String fingerprint) {
        List<AgentEvalIncident> rows = incidentMapper.selectList(
                new LambdaQueryWrapper<AgentEvalIncident>()
                        .eq(AgentEvalIncident::getFingerprint, fingerprint)
                        .in(AgentEvalIncident::getStatus,
                                List.of("OPEN", "TRIAGED", "REPRODUCED", "FIXED"))
                        .orderByDesc(AgentEvalIncident::getLastSeenAt)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }
}
