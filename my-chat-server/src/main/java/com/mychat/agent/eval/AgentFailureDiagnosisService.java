package com.mychat.agent.eval;

import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 失败根因诊断：纯确定性规则，从 Run/Step/Approval 与错误文本派生根因与证据。
 * <p>
 * 不调模型、不写表；历史 Run 缺 span 时按 errorMessage 已知文案兜底，推不出记 UNKNOWN。
 */
@Component
public class AgentFailureDiagnosisService {

    private static final Pattern MODEL_ID = Pattern.compile("-model-(\\d+)-(\\d+)$");
    private static final Pattern ACTION_ID = Pattern.compile("-step-(\\d+)$");
    private static final Pattern GUARD_ID = Pattern.compile("-guard-(\\d+)$");
    private static final Pattern FINISH_REJECT_ID = Pattern.compile("-finish-reject-(\\d+)$");

    /** 对一条非成功 Run 生成诊断；成功 Run 返回 null。 */
    public RunDiagnosis diagnose(AgentRun run, List<AgentRunStep> steps, List<AgentApproval> approvals) {
        if (run == null || "SUCCEEDED".equals(run.getStatus())) {
            return null;
        }
        List<AgentRunStep> safeSteps = steps == null ? List.of() : steps;
        List<AgentApproval> safeApprovals = approvals == null ? List.of() : approvals;
        String failureCode = resolveFailureCode(run, safeSteps, safeApprovals);
        List<RunDiagnosis.Attempt> attempts = attempts(safeSteps);
        List<AgentRunStep> finishRejects = finishRejects(safeSteps);
        String rootCause = resolveRootCause(run, failureCode, attempts, finishRejects,
                safeSteps, safeApprovals);
        FailurePlaybook.Entry entry = FailurePlaybook.get(rootCause);
        Origin origin = origin(rootCause, safeSteps, attempts, finishRejects, safeApprovals, run);
        List<RunDiagnosis.Evidence> evidence = evidence(run, safeSteps, attempts, finishRejects,
                safeApprovals, failureCode);
        boolean control = rootCause.startsWith("CONTROL_") || "APPROVAL_PENDING".equals(rootCause);
        boolean historicalLimited = historicalLimited(rootCause, attempts, finishRejects, safeSteps);
        List<String> reproduce = reproduce(rootCause, historicalLimited);
        return new RunDiagnosis(
                run.getId(), run.getScenario(), run.getStatus(), failureCode,
                Boolean.TRUE.equals(run.getDegraded()),
                AgentEvalSanitizer.errorSummary(run.getErrorMessage()),
                rootCause, entry.title(), entry.category(), entry.severity(),
                entry.explanation(), entry.suggestion(),
                origin.stepId(), origin.stepIndex(), origin.attempt(),
                attempts, evidence, reproduce, historicalLimited, FailurePlaybook.VERSION, control);
    }

    /** 是否应生成事故：控制类、等待审批不生成。 */
    public boolean incidentWorthy(RunDiagnosis diagnosis) {
        return diagnosis != null && !diagnosis.control();
    }

    /** 解析有效失败码：优先 failure_code，历史 Run 按状态/错误/审批兜底。 */
    private String resolveFailureCode(AgentRun run, List<AgentRunStep> steps,
                                      List<AgentApproval> approvals) {
        if (hasText(run.getFailureCode())) {
            return run.getFailureCode();
        }
        String status = run.getStatus();
        String error = text(run.getErrorMessage());
        if ("CANCELLED".equals(status)) {
            return "CANCELLED";
        }
        if ("PAUSED".equals(status)) {
            return error.contains("重复动作") || error.contains("新增信息")
                    ? "GUARD_PAUSED" : "PAUSED_BY_SIGNAL";
        }
        if ("WAITING_APPROVAL".equals(status)) {
            return "APPROVAL_WAIT";
        }
        if ("BUDGET_EXHAUSTED".equals(status)) {
            if (error.contains("步骤预算")) {
                return "STEP_BUDGET";
            }
            if (error.contains("工具") || error.contains("动作")) {
                return "TOOL_BUDGET";
            }
            if (error.contains("token")) {
                return "TOKEN_BUDGET";
            }
            if (error.contains("耗时")) {
                return "DURATION_BUDGET";
            }
            return "";
        }
        // FAILED 且 failure_code 为空：审批处置或历史错误文本兜底
        for (AgentApproval approval : approvals) {
            if ("REJECTED".equals(approval.getStatus())) {
                return "APPROVAL_REJECTED";
            }
            if ("EXPIRED".equals(approval.getStatus())) {
                return "APPROVAL_EXPIRED";
            }
        }
        if (error.contains("不允许动作")) {
            return "ACTION_NOT_ALLOWED";
        }
        if (error.contains("准备阶段")) {
            return "PREPARE_BLOCKED";
        }
        if (error.contains("决策")) {
            return "DECISION_ERROR";
        }
        return "";
    }

    /** 按失败码与证据推导根因码。 */
    private String resolveRootCause(AgentRun run, String failureCode,
                                    List<RunDiagnosis.Attempt> attempts,
                                    List<AgentRunStep> finishRejects,
                                    List<AgentRunStep> steps, List<AgentApproval> approvals) {
        String status = run.getStatus();
        String error = text(run.getErrorMessage());
        if ("CANCELLED".equals(status)) {
            return "CONTROL_CANCELLED";
        }
        if ("PAUSED".equals(status)) {
            if ("PAUSED_BY_SIGNAL".equals(failureCode)) {
                return "CONTROL_PAUSED";
            }
            return guardRoot(steps, error);
        }
        if ("WAITING_APPROVAL".equals(status)) {
            return "APPROVAL_PENDING";
        }
        if ("BUDGET_EXHAUSTED".equals(status)) {
            return switch (failureCode) {
                case "STEP_BUDGET" -> "BUDGET_STEP";
                case "TOOL_BUDGET" -> "BUDGET_TOOL";
                case "TOKEN_BUDGET" -> "BUDGET_TOKEN";
                case "DURATION_BUDGET" -> "BUDGET_DURATION";
                default -> "UNKNOWN";
            };
        }
        return switch (failureCode) {
            case "ACTION_NOT_ALLOWED" -> "ACTION_NOT_ALLOWED";
            case "PREPARE_BLOCKED" -> "PREPARE_BLOCKED";
            case "APPROVAL_REJECTED" -> "APPROVAL_REJECTED";
            case "APPROVAL_EXPIRED" -> "APPROVAL_EXPIRED";
            case "GUARD_PAUSED" -> guardRoot(steps, error);
            case "DECISION_ERROR", "" -> decisionRoot(error, attempts, finishRejects, approvals);
            default -> FailurePlaybook.known(failureCode) ? failureCode : "UNKNOWN";
        };
    }

    /** 决策类失败再分：finish 被拒 / 空结果 / 传输 / 解析校验。 */
    private String decisionRoot(String error, List<RunDiagnosis.Attempt> attempts,
                                List<AgentRunStep> finishRejects, List<AgentApproval> approvals) {
        if (!finishRejects.isEmpty() || error.contains("未调用 roleplay 动作")) {
            return "ROLEPLAY_FINISH_REJECTED";
        }
        if (error.contains("决策器返回空结果")) {
            return "DECISION_EMPTY";
        }
        for (AgentApproval approval : approvals) {
            if ("REJECTED".equals(approval.getStatus())) {
                return "APPROVAL_REJECTED";
            }
            if ("EXPIRED".equals(approval.getStatus())) {
                return "APPROVAL_EXPIRED";
            }
        }
        if (isTransport(error)) {
            return "MODEL_TRANSPORT";
        }
        if (error.contains("决策输出两次校验失败") || error.contains("决策失败")
                || !attempts.isEmpty()) {
            return "DECISION_PARSE";
        }
        return "UNKNOWN";
    }

    /** LoopGuard 根因。 */
    private String guardRoot(List<AgentRunStep> steps, String error) {
        for (int i = steps.size() - 1; i >= 0; i--) {
            AgentRunStep step = steps.get(i);
            if (!"GUARDRAIL".equals(step.getStepType())) {
                continue;
            }
            String rule = metadata(step).get("rule") == null
                    ? "" : String.valueOf(metadata(step).get("rule"));
            String name = step.getDisplayName() == null ? "" : step.getDisplayName();
            String value = (rule + " " + name).toUpperCase();
            if (value.contains("FINISH_REJECTED")) {
                return "ROLEPLAY_FINISH_REJECTED";
            }
            if (value.contains("REPEAT_ACTION")) {
                return "GUARD_REPEAT_ACTION";
            }
            if (value.contains("NO_NEW_OBSERVATION")) {
                return "GUARD_NO_NEW_OBSERVATION";
            }
        }
        if (error.contains("重复动作")) {
            return "GUARD_REPEAT_ACTION";
        }
        if (error.contains("新增信息")) {
            return "GUARD_NO_NEW_OBSERVATION";
        }
        return "UNKNOWN";
    }

    /** 解析 MODEL span 尝试列表，按 (stepIndex, attempt) 排序。 */
    List<RunDiagnosis.Attempt> attempts(List<AgentRunStep> steps) {
        List<RunDiagnosis.Attempt> out = new ArrayList<>();
        List<AgentRunStep> models = steps.stream()
                .filter(step -> "MODEL".equals(step.getStepType()))
                .sorted(Comparator.comparing(AgentRunStep::getCreatedAt,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AgentRunStep::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        int seq = 1;
        for (AgentRunStep step : models) {
            Map<String, Object> meta = metadata(step);
            Integer stepIndex = parseInt(meta.get("attemptStep"));
            Integer attempt = null;
            Matcher m = MODEL_ID.matcher(step.getId() == null ? "" : step.getId());
            if (m.find()) {
                if (stepIndex == null) {
                    stepIndex = parseInt(m.group(1));
                }
                attempt = parseInt(m.group(2));
            }
            if (attempt == null) {
                attempt = seq;
            }
            seq = Math.max(seq, attempt) + 1;
            Long prompt = longValue(step.getInputTokens(), meta.get("promptUsage"));
            Long completion = longValue(step.getOutputTokens(), meta.get("completionUsage"));
            out.add(new RunDiagnosis.Attempt(
                    attempt, step.getId(), step.getStatus(),
                    AgentEvalSanitizer.errorSummary(step.getErrorMessage()),
                    str(meta.get("failureKind")),
                    AgentEvalSanitizer.preview(str(meta.get("rawOutputPreview")), 500),
                    prompt, completion, step.getElapsedMs(), str(meta.get("modelName"))));
        }
        out.sort(Comparator.comparingInt(RunDiagnosis.Attempt::attempt));
        return out;
    }

    /** finish 被拒的 GUARDRAIL span。 */
    private List<AgentRunStep> finishRejects(List<AgentRunStep> steps) {
        List<AgentRunStep> out = new ArrayList<>();
        for (AgentRunStep step : steps) {
            if (!"GUARDRAIL".equals(step.getStepType())) {
                continue;
            }
            Map<String, Object> meta = metadata(step);
            String rule = str(meta.get("rule"));
            String name = step.getDisplayName() == null ? "" : step.getDisplayName();
            if ("FINISH_REJECTED".equals(rule) || "FINISH_REJECTED".equals(name)
                    || (step.getId() != null && step.getId().contains("-finish-reject-"))) {
                out.add(step);
            }
        }
        return out;
    }

    /** 定位出错位置：优先失败 attempt / guardrail，其次最后一个动作步。 */
    private Origin origin(String rootCause, List<AgentRunStep> steps,
                          List<RunDiagnosis.Attempt> attempts, List<AgentRunStep> finishRejects,
                          List<AgentApproval> approvals, AgentRun run) {
        if ("ROLEPLAY_FINISH_REJECTED".equals(rootCause) && !finishRejects.isEmpty()) {
            AgentRunStep last = finishRejects.get(finishRejects.size() - 1);
            Integer idx = parseInt(metadata(last).get("attemptStep"));
            if (idx == null) {
                idx = run.getCurrentStep();
            }
            return new Origin(last.getId(), idx, finishRejects.size());
        }
        if (isDecisionRoot(rootCause) && !attempts.isEmpty()) {
            RunDiagnosis.Attempt pick = attempts.get(attempts.size() - 1);
            for (int i = attempts.size() - 1; i >= 0; i--) {
                if ("FAILED".equals(attempts.get(i).status())) {
                    pick = attempts.get(i);
                    break;
                }
            }
            Integer idx = null;
            Integer attempt = pick.attempt();
            for (AgentRunStep step : steps) {
                if (pick.stepId() != null && pick.stepId().equals(step.getId())) {
                    idx = parseInt(metadata(step).get("attemptStep"));
                    break;
                }
            }
            return new Origin(pick.stepId(), idx, attempt);
        }
        if (rootCause.startsWith("GUARD_") || "ROLEPLAY_FINISH_REJECTED".equals(rootCause)) {
            for (int i = steps.size() - 1; i >= 0; i--) {
                AgentRunStep step = steps.get(i);
                if ("GUARDRAIL".equals(step.getStepType())) {
                    Integer idx = parseInt(metadata(step).get("attemptStep"));
                    if (idx == null && step.getId() != null) {
                        Matcher m = GUARD_ID.matcher(step.getId());
                        if (m.find()) {
                            idx = parseInt(m.group(1));
                        }
                    }
                    return new Origin(step.getId(), idx, null);
                }
            }
        }
        if (!approvals.isEmpty()) {
            AgentApproval approval = approvals.get(approvals.size() - 1);
            Integer idx = null;
            if (approval.getStepId() != null) {
                Matcher m = ACTION_ID.matcher(approval.getStepId());
                if (m.find()) {
                    idx = parseInt(m.group(1));
                }
            }
            return new Origin(approval.getStepId() == null ? approval.getId()
                    : approval.getStepId(), idx, null);
        }
        for (int i = steps.size() - 1; i >= 0; i--) {
            AgentRunStep step = steps.get(i);
            if (step.getId() != null && ACTION_ID.matcher(step.getId()).find()) {
                Matcher m = ACTION_ID.matcher(step.getId());
                m.find();
                return new Origin(step.getId(), parseInt(m.group(1)), null);
            }
        }
        return new Origin(null, run.getCurrentStep(), null);
    }

    /** 组装证据列表（脱敏、截断、最多 8 条）。 */
    private List<RunDiagnosis.Evidence> evidence(AgentRun run, List<AgentRunStep> steps,
                                                 List<RunDiagnosis.Attempt> attempts,
                                                 List<AgentRunStep> finishRejects,
                                                 List<AgentApproval> approvals,
                                                 String failureCode) {
        List<RunDiagnosis.Evidence> out = new ArrayList<>();
        if (hasText(run.getErrorMessage())) {
            out.add(new RunDiagnosis.Evidence("ERROR", run.getId(),
                    AgentEvalSanitizer.errorSummary(run.getErrorMessage())));
        }
        for (RunDiagnosis.Attempt attempt : attempts) {
            if ("FAILED".equals(attempt.status()) || hasText(attempt.error())) {
                String summary = hasText(attempt.error()) ? attempt.error()
                        : "模型调用失败（无错误文本）";
                if (hasText(attempt.rawOutputPreview())) {
                    summary = summary + " | 原始输出预览: " + attempt.rawOutputPreview();
                }
                out.add(new RunDiagnosis.Evidence("MODEL_SPAN", attempt.stepId(), summary));
            }
        }
        for (AgentRunStep step : finishRejects) {
            Map<String, Object> meta = metadata(step);
            out.add(new RunDiagnosis.Evidence("GUARDRAIL", step.getId(),
                    "FINISH_REJECTED × " + str(meta.getOrDefault("rejections",
                            meta.getOrDefault("attemptStep", "")))
                            + "（未调用 roleplay 动作就 finish）"));
        }
        for (AgentRunStep step : steps) {
            if (!"GUARDRAIL".equals(step.getStepType()) || finishRejects.contains(step)) {
                continue;
            }
            String rule = str(metadata(step).get("rule"));
            if (hasText(rule)) {
                out.add(new RunDiagnosis.Evidence("GUARDRAIL", step.getId(),
                        rule + "：" + AgentEvalSanitizer.errorSummary(
                                step.getErrorMessage() == null ? step.getOutputSummary()
                                        : step.getErrorMessage())));
            }
        }
        for (AgentApproval approval : approvals) {
            if (approval == null) {
                continue;
            }
            out.add(new RunDiagnosis.Evidence("APPROVAL",
                    approval.getId() == null ? approval.getStepId() : approval.getId(),
                    approval.getStatus() + (hasText(approval.getDecisionNote())
                            ? "：" + AgentEvalSanitizer.errorSummary(approval.getDecisionNote())
                            : (hasText(approval.getRequestSummary())
                            ? "：" + AgentEvalSanitizer.errorSummary(approval.getRequestSummary())
                            : ""))));
        }
        return out.size() <= 8 ? List.copyOf(out) : List.copyOf(out.subList(0, 8));
    }

    /** 历史 Run 缺诊断所需证据时为 true。 */
    private boolean historicalLimited(String rootCause, List<RunDiagnosis.Attempt> attempts,
                                      List<AgentRunStep> finishRejects, List<AgentRunStep> steps) {
        if ("DECISION_PARSE".equals(rootCause) || "DECISION_EMPTY".equals(rootCause)
                || "MODEL_TRANSPORT".equals(rootCause)) {
            return attempts.isEmpty();
        }
        if ("ROLEPLAY_FINISH_REJECTED".equals(rootCause)) {
            return finishRejects.isEmpty();
        }
        if (rootCause.startsWith("GUARD_")) {
            return steps.stream().noneMatch(step -> "GUARDRAIL".equals(step.getStepType()));
        }
        return false;
    }

    /** 复现入口提示（只给操作建议，不自动执行）。 */
    private List<String> reproduce(String rootCause, boolean historicalLimited) {
        List<String> out = new ArrayList<>();
        if (rootCause.startsWith("CONTROL_") || "APPROVAL_PENDING".equals(rootCause)) {
            out.add("控制类/等待审批无需回归；处理后重跑或恢复即可");
            return out;
        }
        if ("DECISION_PARSE".equals(rootCause) || "DECISION_EMPTY".equals(rootCause)
                || "MODEL_TRANSPORT".equals(rootCause)
                || "ROLEPLAY_FINISH_REJECTED".equals(rootCause)
                || rootCause.startsWith("GUARD_") || rootCause.startsWith("BUDGET_")
                || "ACTION_NOT_ALLOWED".equals(rootCause) || "PREPARE_BLOCKED".equals(rootCause)) {
            out.add("先「转用例」导出到 target/agent-eval/inbox/incident-<id>.json");
            out.add("运行 .\\mvnw.cmd -Dtest=AgentEvalIncidentRegressionTest test 复现并回归");
        }
        if (historicalLimited) {
            out.add("历史 Run 缺原始输出/span：仅按错误文本归因，无法精确重放原始 Prompt");
        } else {
            out.add("诊断视图仅展示脱敏摘要；原始 Prompt/完整工具结果不保存、不返回");
        }
        return out;
    }

    /** 是否属于决策类根因。 */
    private static boolean isDecisionRoot(String code) {
        return "DECISION_PARSE".equals(code) || "DECISION_EMPTY".equals(code)
                || "MODEL_TRANSPORT".equals(code);
    }

    /** 传输类错误关键词。 */
    private static boolean isTransport(String error) {
        String lower = error == null ? "" : error.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("超时") || lower.contains("连接")
                || lower.contains("connection") || lower.contains("rate limit")
                || lower.contains("限流") || lower.contains("429")
                || lower.contains("500") || lower.contains("502")
                || lower.contains("503") || lower.contains("504");
    }

    /** 读取步骤 metadata，空安全。 */
    private static Map<String, Object> metadata(AgentRunStep step) {
        return step.getMetadata() == null ? Map.of() : step.getMetadata();
    }

    /** 字符串安全转换。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 字符串安全转换。 */
    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 是否非空文本。 */
    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** 数字解析，失败返回 null。 */
    private static Integer parseInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /** 取 token 值：优先列值，其次 metadata 数值。 */
    private static Long longValue(Long column, Object meta) {
        if (column != null) {
            return column;
        }
        if (meta instanceof Number number) {
            return number.longValue();
        }
        try {
            return meta == null ? null : Long.parseLong(String.valueOf(meta).trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /** 出错位置。 */
    private record Origin(String stepId, Integer stepIndex, Integer attempt) {
    }
}
