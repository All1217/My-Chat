package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.ScenarioContextFactory;
import com.mychat.config.AgentBudgetProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Phase 5 多场景调用入口，不在 AgentRuntime 中增加场景分支。 */
@Service
public class ScenarioAgentService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioAgentService.class);

    private final AgentRuntime runtime;
    private final ScenarioProfileRegistry profiles;
    private final ScenarioContextFactory contextFactory;
    private final AgentBudgetProperties budget;
    private final ActionRegistry actionRegistry;

    /** 注入通用 Runtime、Profile 注册表、上下文工厂、预算配置与动作注册表。 */
    public ScenarioAgentService(
            AgentRuntime runtime,
            ScenarioProfileRegistry profiles,
            ScenarioContextFactory contextFactory,
            AgentBudgetProperties budget,
            ActionRegistry actionRegistry) {
        this.runtime = runtime;
        this.profiles = profiles;
        this.contextFactory = contextFactory;
        this.budget = budget;
        this.actionRegistry = actionRegistry;
    }

    /**
     * 根据 Profile 构建显式上下文并同步执行；按命令声明的策略做有界重试。
     * <p>
     * 重试只发生在「可重试失败 + 没有任何写动作成功」时，避免重复副作用。
     */
    public AgentRunResult run(ScenarioRunCommand command) {
        if (command == null || command.scenarioId() == null
                || !StringUtils.hasText(command.input())) {
            throw new IllegalArgumentException("scenarioId 和 input 不能为空");
        }
        AgentScenarioProfile profile = profiles.require(command.scenarioId());
        Retry retry = command.retry() == null ? Retry.NONE : command.retry();
        int attempts = Math.max(1, retry.maxAttempts());
        AgentRunResult last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            last = execute(command, profile, attempt);
            if (!shouldRetry(last, attempt, attempts)) {
                return withAttempts(last, attempt);
            }
            log.warn("场景 {} 第 {} 次失败，准备重试 businessRef={}", command.scenarioId(),
                    attempt, command.businessRef());
            if (!sleep(retry.backoffMs())) {
                return withAttempts(last, attempt);
            }
        }
        return withAttempts(last, attempts);
    }

    /** 单次执行：建上下文 → 调 Runtime；attempt 为任务级重试序号（1-based）。 */
    private AgentRunResult execute(ScenarioRunCommand command, AgentScenarioProfile profile,
                                   int attempt) {
        String runId = "run-" + UUID.randomUUID().toString().replace("-", "");
        String conversationId = StringUtils.hasText(command.conversationId())
                ? command.conversationId().trim() : runId;
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("contextText", contextFactory.render(
                profile, command.input(), command.rubric(), command.attributes()));
        parameters.put("maxDurationMs", budget.getMaxDurationMs());
        parameters.put("maxTokens", budget.getMaxTokens());
        parameters.put("enforceTokens", budget.isEnforceTokens());
        if (StringUtils.hasText(command.rubric())) {
            parameters.put("rubric", command.rubric().trim());
        }
        parameters.putAll(command.attributes() == null ? Map.of() : command.attributes());
        parameters.put("attemptNo", attempt);
        AgentRunContext context = new AgentRunContext(
                runId,
                command.scenarioId(),
                conversationId,
                command.userId(),
                null,
                command.workDir(),
                command.businessRef(),
                Map.of(
                        "memoryPolicy", profile.memoryPolicy(),
                        "contextPolicy", profile.contextPolicy(),
                        "qualityPolicy", profile.qualityPolicy()));
        AgentRunResult result = runtime.run(new AgentRunRequest(command.input(), context, parameters));
        Map<String, Object> metrics = new LinkedHashMap<>(result.metrics());
        metrics.put("runId", runId);
        metrics.put("businessRef", command.businessRef());
        return new AgentRunResult(result.status(), result.output(), result.steps(),
                result.errorMessage(), metrics);
    }

    /** 是否允许再试一次：失败码可重试，且本次 Run 没有任何写动作成功。 */
    private boolean shouldRetry(AgentRunResult result, int attempt, int attempts) {
        if (result == null || attempt >= attempts
                || result.status() != AgentRunResult.Status.FAILED) {
            return false;
        }
        AgentFailureCode code = AgentFailureCode.fromName(
                String.valueOf(result.metrics().get("failureCode")));
        if (code == null || !code.retryable()) {
            return false;
        }
        return !hasSideEffect(result);
    }

    /** 本次 Run 里是否有写类动作成功过；有则不能重试。 */
    private boolean hasSideEffect(AgentRunResult result) {
        for (AgentStepResult step : result.steps()) {
            if (step.status() != AgentStepResult.Status.SUCCEEDED
                    || !actionRegistry.contains(step.actionId())) {
                continue;
            }
            AgentAction action = actionRegistry.require(step.actionId()).action();
            if (action.sideEffectLevel() != AgentAction.SideEffectLevel.READ_ONLY) {
                return true;
            }
        }
        return false;
    }

    /** 把实际尝试次数写进指标，供业务 trace 与看板读取。 */
    private static AgentRunResult withAttempts(AgentRunResult result, int attempts) {
        if (result == null) {
            return null;
        }
        Map<String, Object> metrics = new LinkedHashMap<>(result.metrics());
        metrics.put("scenarioAttempts", attempts);
        return new AgentRunResult(result.status(), result.output(), result.steps(),
                result.errorMessage(), metrics);
    }

    /** 退避等待；被中断时恢复中断标记并放弃重试。 */
    private static boolean sleep(long millis) {
        if (millis <= 0) {
            return true;
        }
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log.warn("重试退避被中断，停止重试");
            return false;
        }
    }

    /** 重试策略：由调用方声明，runtime 执行。 */
    public record Retry(int maxAttempts, long backoffMs) {

        /** 不重试。 */
        public static final Retry NONE = new Retry(1, 0L);

        /** 规范化非法值。 */
        public Retry {
            maxAttempts = Math.max(1, maxAttempts);
            backoffMs = Math.max(0L, backoffMs);
        }
    }

    /** 多场景调用参数。 */
    public record ScenarioRunCommand(
            AgentScenarioId scenarioId,
            String input,
            String conversationId,
            String userId,
            String businessRef,
            String workDir,
            String rubric,
            Map<String, Object> attributes,
            Retry retry) {

        /** 固化可选属性。 */
        public ScenarioRunCommand {
            attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
            retry = retry == null ? Retry.NONE : retry;
        }

        /** 兼容 8 参调用：默认不重试。 */
        public ScenarioRunCommand(
                AgentScenarioId scenarioId,
                String input,
                String conversationId,
                String userId,
                String businessRef,
                String workDir,
                String rubric,
                Map<String, Object> attributes) {
            this(scenarioId, input, conversationId, userId, businessRef, workDir, rubric,
                    attributes, Retry.NONE);
        }
    }
}
