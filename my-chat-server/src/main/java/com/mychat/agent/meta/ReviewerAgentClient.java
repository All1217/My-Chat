package com.mychat.agent.meta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.ScenarioAgentService;
import com.mychat.config.AgentMetaProperties;
import com.mychat.utils.TurnStreamContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 以独立场景 Run 执行交付前评审。
 * <p>
 * 用 {@link ObjectProvider} 延迟取 {@code ScenarioAgentService}，避免
 * AgentRuntime → WorkflowRunner → AgentLoop → MetaCognition → 本类 → AgentRuntime 的构造环。
 */
@Component
public class ReviewerAgentClient {

    private static final Logger log = LoggerFactory.getLogger(ReviewerAgentClient.class);
    /** 审单结论所在的动作 id。 */
    private static final String GATE_ACTION = "paper_trade_gate";
    /** 注入给审单 Run 的模型参数键。 */
    private static final String MODEL_PARAM = "reviewerModelId";

    private final ObjectProvider<ScenarioAgentService> scenarioService;
    private final AgentMetaProperties properties;
    private final ObjectMapper objectMapper;

    /** 注入场景入口提供者、配置与 JSON 编解码器。 */
    public ReviewerAgentClient(ObjectProvider<ScenarioAgentService> scenarioService,
                               AgentMetaProperties properties,
                               ObjectMapper objectMapper) {
        this.scenarioService = scenarioService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * 跑一次审单。
     *
     * @return 评审结论；审单 Run 不可用或无法解析时返回 {@code null}，由调用方回落单次评审
     */
    public ReflectionOrchestrator.Outcome review(String scenarioName, String subjectJson,
                                                 String rubric, MetaContext ctx) {
        ScenarioAgentService service = scenarioService.getIfAvailable();
        if (service == null || !StringUtils.hasText(scenarioName) || !StringUtils.hasText(subjectJson)) {
            return null;
        }
        AgentScenarioId scenario;
        try {
            scenario = AgentScenarioId.valueOf(scenarioName.trim());
        } catch (IllegalArgumentException exception) {
            log.warn("审单场景未登记: {}", scenarioName);
            return null;
        }
        // 嵌套 Run 会清掉父级步号，前后保存/恢复，避免污染交易员的流式归属
        TurnStreamContext parent = TurnStreamContext.current();
        String parentStepId = parent == null ? null : parent.stepId();
        AgentRunResult result;
        try {
            result = service.run(new ScenarioAgentService.ScenarioRunCommand(
                    scenario,
                    subjectJson,
                    ctx.request().context().conversationId(),
                    ctx.request().context().userId(),
                    ctx.runId(),
                    null,
                    rubric,
                    attributes(),
                    ScenarioAgentService.Retry.NONE));
        } catch (RuntimeException exception) {
            log.warn("审单 Run 失败，回落单次评审 runId={}: {}", ctx.runId(),
                    exception.getMessage());
            return null;
        } finally {
            if (parentStepId != null) {
                TurnStreamContext.setStep(parentStepId);
            }
        }
        Verdict verdict = parseVerdict(result);
        if (verdict == null) {
            log.warn("审单结论不可解析，回落单次评审 runId={}", ctx.runId());
            return null;
        }
        return new ReflectionOrchestrator.Outcome(
                verdict.pass(),
                verdict.verdict(),
                verdict.severity(),
                verdict.hint(),
                "MODEL",
                verdict.findings(),
                usageOf(result),
                false);
    }

    /** 审单 Run 的附加参数：指定模型 id。 */
    private Map<String, Object> attributes() {
        Map<String, Object> attributes = new LinkedHashMap<>();
        if (StringUtils.hasText(properties.getReviewerModel())) {
            attributes.put(MODEL_PARAM, properties.getReviewerModel().trim());
        }
        return attributes;
    }

    /** 优先从审单动作观察解析；失败再试最终输出。 */
    private Verdict parseVerdict(AgentRunResult result) {
        for (int i = result.steps().size() - 1; i >= 0; i--) {
            AgentStepResult step = result.steps().get(i);
            if (GATE_ACTION.equals(step.actionId())
                    && step.status() == AgentStepResult.Status.SUCCEEDED) {
                Verdict parsed = parseJson(step.observation());
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return parseJson(result.output());
    }

    /** 从文本里截出第一个 JSON 对象并转成结论。 */
    private Verdict parseJson(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            VerdictPayload payload = objectMapper.readValue(
                    raw.substring(start, end + 1), VerdictPayload.class);
            return payload == null ? null : toVerdict(payload);
        } catch (Exception exception) {
            return null;
        }
    }

    /** 载荷转结论：PASS 才放行，其余都算否决。 */
    private static Verdict toVerdict(VerdictPayload payload) {
        String verdict = payload.verdict() == null ? "REVISE" : payload.verdict().trim();
        boolean pass = "PASS".equalsIgnoreCase(verdict);
        String severity = payload.severity() == null || payload.severity().isBlank()
                ? (pass ? "LOW" : "HIGH") : payload.severity().trim();
        List<String> findings = payload.findings() == null ? List.of() : payload.findings();
        List<String> fixes = payload.requiredFixes() == null ? List.of() : payload.requiredFixes();
        String hint = fixes.isEmpty()
                ? String.join("；", findings) : String.join("；", fixes);
        return new Verdict(pass, pass ? "PASS" : verdict, severity, hint, findings);
    }

    /** 审单 Run 的 token 计入本轮账本。 */
    private static MetaUsage usageOf(AgentRunResult result) {
        Object tokens = result.metrics().get("tokenUsage");
        int total = tokens instanceof Number number ? number.intValue() : 0;
        String model = String.valueOf(result.metrics().getOrDefault("modelName", ""));
        return new MetaUsage(0, total, model);
    }

    /** 审单结论。 */
    private record Verdict(boolean pass, String verdict, String severity, String hint,
                           List<String> findings) {
    }

    /** 审单输出载荷。 */
    public record VerdictPayload(String verdict, String severity, List<String> findings,
                                 List<String> requiredFixes, List<DecisionPayload> decisions) {
    }

    /** 单条决策的审单意见。 */
    public record DecisionPayload(String symbol, String verdict, String reason) {
    }
}
