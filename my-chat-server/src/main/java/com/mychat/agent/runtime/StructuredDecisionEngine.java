package com.mychat.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.CompletionRequest;
import com.mychat.agent.context.ContextBudgetPolicy;
import com.mychat.agent.memory.RunWorkingMemory;
import com.mychat.agent.memory.WorkingMemoryAssembler;
import com.mychat.agent.memory.WorkingMemoryStore;
import com.mychat.agent.memory.WorkingSet;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentMemoryProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 使用 Spring AI Structured Output 生成白名单内决策，并有限自修复。 */
@Component
public class StructuredDecisionEngine implements DecisionEngine {

    private static final Logger log = LoggerFactory.getLogger(StructuredDecisionEngine.class);
    private static final int MAX_ATTEMPTS = 2;
    /** recall 动作 id：只在场景开放该动作时才把回读参数说明写进提示。 */
    private static final String RECALL_ACTION = "recall";

    /** 证据回读动作 id：只在场景开放时注入说明。 */
    private static final String READ_ARTIFACT_ACTION = "read_artifact";
    /**
     * recall 参数说明：与可用动作一起渲染给 Planner，讲清 handle/offset 语义，
     * 避免模型猜 offset 越界或对已读全文反复回读。文案不放 JSON 花括号，避免模板占位符冲突。
     */
    private static final String RECALL_GUIDANCE = """
            回读动作 recall 的用法：
            - handle：工作集产物区给出的句柄（如 art:s3#batch），指向某一步的完整观察；
            - offset：可选起始字符下标，默认 0，单次最多返回 8000 字；
            - 观察超过 8000 字时按 offset 分页，返回头部会写明本次字符区间与「后续用 offset=N」；
            - 头部写明「本次已返回全文」表示该观察已读完，不要再用同一 offset 重试 recall。
            """;

    /**
     * 证据回读说明：工作集里只有压缩后的证据投影，需要细节时按 id 分页读取；
     * 只在场景开放 read_artifact 时注入。
     */
    private static final String ARTIFACT_GUIDANCE = """
            证据回读动作的用法：
            - 工作集里没有证据 id / art:sN 句柄时，不要调用 recall 或 read_artifact；直接回答，或先用 search/file/retrieve_kb 产生证据；
            - 同一关键词无命中后不要重复检索，直接说明无结果或换关键词；
            - recall：参数 handle（如 art:s1#search），可选 offset；返回头写明区间与是否末段；
            - read_artifact：参数 id（证据 id 或 art:sN）+ offset + limit，返回头会写明本次区间与是否末段；
            - search_evidence：参数 query + limit，按关键词在本次 Run 证据库定位 id，再用 read_artifact 读全文；
            - 头部写明「已返回全文 / 本次已返回末段」就不要再读同一段。
            """;

    private final ChatClient chatClient;
    private final AgentTracePublisher tracePublisher;
    private final ObjectMapper objectMapper;
    private final ScenarioCompletionPolicyRegistry completionPolicies;
    private final AgentMemoryProperties memoryProperties;
    private final WorkingMemoryStore memoryStore;
    private final WorkingMemoryAssembler memoryAssembler;

    /** 兼容既有测试/调用方：无完成契约时保持旧行为。 */
    public StructuredDecisionEngine(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            AgentTracePublisher tracePublisher,
            ObjectMapper objectMapper) {
        this(chatClient, tracePublisher, objectMapper,
                new ScenarioCompletionPolicyRegistry(List.of()));
    }

    /** 兼容既有测试/调用方：无运行工作记忆时走 legacy。 */
    public StructuredDecisionEngine(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            AgentTracePublisher tracePublisher,
            ObjectMapper objectMapper,
            ScenarioCompletionPolicyRegistry completionPolicies) {
        this(chatClient, tracePublisher, objectMapper, completionPolicies,
                null, null, null);
    }

    /** 生产装配：完成契约 + 运行工作记忆。 */
    @Autowired
    public StructuredDecisionEngine(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            AgentTracePublisher tracePublisher,
            ObjectMapper objectMapper,
            ScenarioCompletionPolicyRegistry completionPolicies,
            AgentMemoryProperties memoryProperties,
            WorkingMemoryStore memoryStore,
            WorkingMemoryAssembler memoryAssembler) {
        this.chatClient = chatClient;
        this.tracePublisher = tracePublisher;
        this.objectMapper = objectMapper;
        this.completionPolicies = completionPolicies;
        this.memoryProperties = memoryProperties;
        this.memoryStore = memoryStore;
        this.memoryAssembler = memoryAssembler;
    }

    /** 生成并验证下一步动作；格式错误时补充错误信息重试一次。 */
    @Override
    public AgentDecision decide(AgentDecisionContext context) {
        String validationError = "";
        RuntimeException lastFailure = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            long startedAt = System.currentTimeMillis();
            String traceId = context.request().context().runId() + "-model-"
                    + context.nextStepIndex() + "-" + attempt;
            publishTrace(context, traceId, AgentStepResult.Status.RUNNING,
                    "", "", 0, Map.of());
            try {
                PromptResult promptResult = requestDecision(context, validationError);
                AgentDecision decision = withWorkerBrief(
                        toDecision(promptResult.payload()), promptResult.workerBrief());
                validationError = validate(context, decision);
                if (validationError.isBlank()) {
                    publishTrace(context, traceId, AgentStepResult.Status.SUCCEEDED,
                            decision.finish() ? "finish" : decision.actionId(), "",
                            System.currentTimeMillis() - startedAt, promptResult.metadata());
                    return decision;
                }
            } catch (RuntimeException exception) {
                lastFailure = exception;
                validationError = "结构化输出解析失败: " + exception.getMessage();
            }
            publishTrace(context, traceId, AgentStepResult.Status.FAILED,
                    "", validationError, System.currentTimeMillis() - startedAt,
                    Map.of("attemptStep", context.nextStepIndex()));
        }
        throw new IllegalStateException("决策输出两次校验失败: " + validationError, lastFailure);
    }

    /** 调用模型生成结构化载荷；返回决策载荷与本次 prompt 的账本。 */
    private PromptResult requestDecision(AgentDecisionContext context, String validationError) {
        MemoryView view = memoryView(context);
        String prompt = """
                你是通用 Agent Planner。只决定下一步，不要自行调用工具。
                可用动作：{actions}
                {recallGuidance}
                {artifactGuidance}
                唯一上下文输入：
                {context}
                已完成步骤：{steps}
                当前第 {stepIndex} 步
                上次校验错误：{validationError}
                {budgetGuidance}
                {plannerGuidance}

                完成时设置 finish=true，并把完整答复放入 finalOutput；
                否则 finish=false，actionId 必须来自可用动作，instruction 要可独立执行。
                parameters 仅放动作必要参数。
                """;
        ResponseEntity<ChatResponse, DecisionPayload> response = chatClient.prompt()
                .user(user -> user.text(prompt)
                        .param("actions", context.profile().allowedActions().toString())
                        .param("recallGuidance", recallGuidance(context.profile()))
                        .param("artifactGuidance", artifactGuidance(context.profile()))
                        .param("context", view.context())
                        .param("steps", view.steps())
                        .param("stepIndex", String.valueOf(context.nextStepIndex()))
                        .param("validationError", validationError.isBlank() ? "无" : validationError)
                        .param("budgetGuidance", budgetGuidance(context, view))
                        .param("plannerGuidance", ScenarioPlanRules.guidance(context.profile())))
                .call()
                .responseEntity(DecisionPayload.class);
        recordUsage(context, response.getResponse());
        Map<String, Object> metadata = new LinkedHashMap<>(view.metadata());
        Usage usage = response.getResponse() == null || response.getResponse().getMetadata() == null
                ? null : response.getResponse().getMetadata().getUsage();
        if (usage != null) {
            // 与 jtokkit 的 plannerTokens 对照，量化 tokenizer 偏差（C7）
            metadata.put("promptUsage", usage.getPromptTokens() == null ? 0 : usage.getPromptTokens());
            metadata.put("completionUsage",
                    usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens());
            metadata.put("promptChars", prompt.length());
        }
        return new PromptResult(response.getEntity(), metadata, view.workerBrief());
    }

    /** 场景开放了 recall 时才注入回读参数说明，避免把未注册动作写进提示。 */
    private static String recallGuidance(AgentScenarioProfile profile) {
        return profile != null && profile.allowedActions().contains(RECALL_ACTION)
                ? RECALL_GUIDANCE : "";
    }

    /** 场景开放了 read_artifact 时才注入证据回读说明。 */
    private static String artifactGuidance(AgentScenarioProfile profile) {
        return profile != null && profile.allowedActions().contains(READ_ARTIFACT_ACTION)
                ? ARTIFACT_GUIDANCE : "";
    }

    /** 预算提示：剩余步数、token 占用与收尾要求，降低「拿到证据却耗尽预算」。 */
    private static String budgetGuidance(AgentDecisionContext context, MemoryView view) {
        int maxSteps = context.profile().maxSteps();
        int remaining = Math.max(0, maxSteps - (context.nextStepIndex() - 1));
        String tokenHint = tokenBudgetHint(
                number(view.metadata().get("plannerTokens")),
                number(view.metadata().get("plannerTokenBudget")));
        String stepHint;
        if (remaining > 2) {
            stepHint = "剩余步数：" + remaining + "。证据足够时尽早 finish。";
        } else {
            stepHint = "剩余步数：" + remaining
                    + "。预算紧张：不要再发起大范围检索，优先用已有证据 finish；"
                    + "确实无答案时直接说明缺什么。";
        }
        return tokenHint.isBlank() ? stepHint : stepHint + "\n" + tokenHint;
    }

    /** token 用量 ≥80% 时提示收尾；未知预算时返回空串。 */
    static String tokenBudgetHint(int tokens, int budget) {
        if (tokens <= 0 || budget <= 0) {
            return "";
        }
        int percent = (int) Math.round(tokens * 100.0 / budget);
        if (percent < 80) {
            return "";
        }
        return "上下文 token 预算已用 " + percent
                + "%，优先基于现有证据 finish；不要再扩大检索或继续读取长证据。";
    }

    /** 元数据里的数字转 int；缺失/非数字返回 0。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    /** 把工作集摘要挂到动作参数，供 Worker 侧替代完整 contextText。 */
    private static AgentDecision withWorkerBrief(AgentDecision decision, String workerBrief) {
        if (decision.finish() || workerBrief == null || workerBrief.isBlank()) {
            return decision;
        }
        Map<String, Object> parameters = new LinkedHashMap<>(decision.parameters());
        parameters.put("workerBrief", workerBrief);
        return new AgentDecision(decision.actionId(), decision.instruction(),
                parameters, false, decision.finalOutput(), decision.reason());
    }

    /** 按配置决定本次 prompt 用 legacy、shadow 还是工作集；异常一律 fail-open。 */
    private MemoryView memoryView(AgentDecisionContext context) {
        String legacyContext = modelContext(context);
        String legacySteps = LegacyStepFormatter.format(context.completedSteps());
        int legacyChars = legacyContext.length() + legacySteps.length();
        if (memoryProperties == null || memoryStore == null || memoryAssembler == null) {
            return legacyView(context, legacyContext, legacySteps, legacyChars);
        }
        boolean workingSet = memoryProperties.useWorkingSet(context.profile().scenarioId())
                && (!memoryProperties.isFirstStepFull() || context.nextStepIndex() > 1);
        boolean shadow = memoryProperties.useShadow(context.profile().scenarioId());
        if (!workingSet && !shadow) {
            return legacyView(context, legacyContext, legacySteps, legacyChars);
        }
        BuildResult built = buildWorkingSet(context);
        if (built.set() == null) {
            MemoryView legacy = legacyView(context, legacyContext, legacySteps, legacyChars);
            Map<String, Object> metadata = new LinkedHashMap<>(legacy.metadata());
            if (!built.degraded()) {
                metadata.put("memoryEmpty", true);
            }
            return new MemoryView(legacyContext, legacySteps, metadata, null);
        }
        WorkingSet working = built.set();
        if (workingSet) {
            String steps = "（步骤已并入运行工作集）";
            return new MemoryView(working.text(), steps,
                    metadata("working-set", working.text().length() + steps.length(),
                            working.text().length(), legacyChars, false, working),
                    working.text());
        }
        return new MemoryView(legacyContext, legacySteps,
                metadata("shadow", legacyChars, working.text().length(), legacyChars,
                        false, working), null);
    }

    /** 装配工作集；空记忆返回空结果（非降级），装配失败返回 degraded。 */
    private BuildResult buildWorkingSet(AgentDecisionContext context) {
        try {
            String runId = context.request().context().runId();
            RunWorkingMemory memory = memoryStore.load(runId);
            if (memory.size() == 0 && memory.recent().isEmpty()) {
                return new BuildResult(null, false);
            }
            if (memory.recent().isEmpty()) {
                rebuildRecent(memory, context.completedSteps(),
                        memoryProperties.getTailSteps());
            }
            WorkingSet set = memoryAssembler.assemble(
                    context.request().context(), context.profile(), memory,
                    context.nextStepIndex(),
                    ContextBudgetPolicy.workingMemory(
                            memoryProperties.budgetFor(context.profile().scenarioId())),
                    memoryProperties.getTailSteps());
            return new BuildResult(set, false);
        } catch (RuntimeException exception) {
            log.warn("装配运行工作集失败，回落 legacy: {}", exception.getMessage());
            return new BuildResult(null, true);
        }
    }

    /** 恢复/驱逐后用 completedSteps 重建最近窗口，避免 resume 后少一截。 */
    private static void rebuildRecent(RunWorkingMemory memory,
                                      List<AgentStepResult> completedSteps, int tailSteps) {
        if (completedSteps == null || completedSteps.isEmpty()) {
            return;
        }
        int limit = Math.max(1, tailSteps);
        int from = Math.max(0, completedSteps.size() - limit);
        for (int index = from; index < completedSteps.size(); index++) {
            AgentStepResult step = completedSteps.get(index);
            memory.addRecent(new RunWorkingMemory.RecentStep(step.index(), step.actionId(),
                    step.status().name(), step.observation()));
        }
    }

    /** legacy 视图 + 主聊天首步 token 账本（由 Assembly 通过 request.parameters 传入）。 */
    private MemoryView legacyView(AgentDecisionContext context, String ctx,
                                  String steps, int chars) {
        Map<String, Object> metadata = new LinkedHashMap<>(
                metadata("legacy", chars, 0, chars, false));
        Object tokens = context.request().parameters().get("contextTokens");
        Object budget = context.request().parameters().get("contextTokenBudget");
        if (tokens instanceof Number number) {
            metadata.put("plannerTokens", number.intValue());
        }
        if (budget instanceof Number number) {
            metadata.put("plannerTokenBudget", number.intValue());
        }
        return new MemoryView(ctx, steps, metadata, null);
    }

    /** 构造 legacy 视图。 */
    private static MemoryView legacy(String context, String steps, int chars) {
        return new MemoryView(context, steps,
                metadata("legacy", chars, 0, chars, false), null);
    }

    /** 账本只记长度、裁剪原因与指纹，不记正文。 */
    private static Map<String, Object> metadata(String mode, int plannerChars,
                                                int workingChars, int legacyChars,
                                                boolean degraded) {
        return metadata(mode, plannerChars, workingChars, legacyChars, degraded, null);
    }

    /** 带工作集诊断的账本。 */
    private static Map<String, Object> metadata(String mode, int plannerChars,
                                                int workingChars, int legacyChars,
                                                boolean degraded, WorkingSet working) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("memoryMode", mode);
        metadata.put("plannerChars", plannerChars);
        metadata.put("plannerWorkingChars", workingChars);
        metadata.put("plannerLegacyChars", legacyChars);
        if (working != null) {
            metadata.put("memoryFingerprint", working.fingerprint());
            metadata.put("memoryOriginalChars", working.budgetReport().originalChars());
            metadata.put("memoryRetainedChars", working.budgetReport().retainedChars());
            String truncated = working.budgetReport().entries().stream()
                    .filter(entry -> entry.truncated())
                    .map(entry -> entry.slot())
                    .distinct()
                    .collect(java.util.stream.Collectors.joining(","));
            if (!truncated.isBlank()) {
                metadata.put("memoryTruncatedSlots", truncated);
            }
            if (working.budgetReport().originalChars() > 0) {
                metadata.put("compressionRatio", Math.round(
                        (double) working.budgetReport().retainedChars()
                                / working.budgetReport().originalChars() * 1000.0) / 1000.0);
                metadata.put("compressionStrategy", "tail-aware");
            }
            // token 口径：字符字段保留兼容，新增 token 预算/占用便于监测
            if (working.tokens() > 0) {
                metadata.put("plannerTokens", working.tokens());
                metadata.put("plannerTokenBudget", working.tokenBudget());
            }
        }
        if (degraded) {
            metadata.put("memoryDegraded", true);
        }
        return metadata;
    }

    /** 把本次模型调用的 usage 与模型名回传给调用方；缺失时按 0 记录。 */
    private void recordUsage(AgentDecisionContext context, ChatResponse response) {
        ChatResponseMetadata metadata = response == null ? null : response.getMetadata();
        Usage usage = metadata == null ? null : metadata.getUsage();
        int promptTokens = usage == null || usage.getPromptTokens() == null
                ? 0 : usage.getPromptTokens();
        int completionTokens = usage == null || usage.getCompletionTokens() == null
                ? 0 : usage.getCompletionTokens();
        String modelName = metadata == null || metadata.getModel() == null
                ? "" : metadata.getModel();
        context.usageSink().record(promptTokens, completionTokens, modelName);
    }

    /** 将模型载荷转换为运行时决策。 */
    private AgentDecision toDecision(DecisionPayload payload) {
        if (payload == null) {
            throw new IllegalArgumentException("模型返回空载荷");
        }
        return new AgentDecision(payload.actionId(), payload.instruction(), payload.parameters(),
                payload.finish(), payload.finalOutput(), payload.reason());
    }

    /** 校验终止答复和动作白名单。 */
    private String validate(AgentDecisionContext context, AgentDecision decision) {
        if (decision.finish()) {
            if (decision.finalOutput().isBlank()) {
                return "finish=true 时 finalOutput 不能为空";
            }
            int outputLimit = ScenarioPlanRules.finalOutputLimit(context.profile());
            if (outputLimit > 0 && decision.finalOutput().length() > outputLimit) {
                return "场景 finish 时 finalOutput 不得超过 "
                        + outputLimit
                        + " 字；完整批次必须留在动作观察中，finalOutput 仅写 OK";
            }
            String contractReason = completionPolicies == null ? null
                    : completionPolicies.check(new CompletionRequest(
                    context.request(), context.profile(), context.completedSteps()));
            if (contractReason != null && !contractReason.isBlank()) {
                return contractReason;
            }
            return "";
        }
        if (decision.actionId().isBlank()) {
            return "actionId 不能为空";
        }
        if (!context.profile().allowedActions().contains(decision.actionId())) {
            return "actionId 不在白名单: " + decision.actionId();
        }
        return "";
    }

    /** 优先使用 ContextBundle 渲染文本，Demo 请求回退原始 input。 */
    private String modelContext(AgentDecisionContext context) {
        Object rendered = context.request().parameters().get("contextText");
        return rendered != null && !String.valueOf(rendered).isBlank()
                ? String.valueOf(rendered)
                : context.request().input();
    }

    /** 发布不含模型 reasoning 和系统提示的模型 Span。 */
    private void publishTrace(AgentDecisionContext context, String traceId,
                              AgentStepResult.Status status, String output,
                              String error, long elapsedMs, Map<String, Object> extra) {
        Map<String, Object> metadata = new LinkedHashMap<>(extra);
        metadata.put("attemptStep", context.nextStepIndex());
        metadata.put("scenario", context.profile().scenarioId().name());
        tracePublisher.publish(new AgentTraceEvent(
                context.request().context().runId(),
                traceId,
                null,
                AgentTraceEvent.Type.MODEL,
                status,
                "planner",
                "",
                output,
                List.of(),
                elapsedMs,
                error,
                metadata));
    }

    /** 一次 prompt 渲染结果：载荷 + 账本 + Worker 摘要。 */
    private record PromptResult(DecisionPayload payload, Map<String, Object> metadata,
                                String workerBrief) {
    }

    /** 装配结果：工作集或空/降级。 */
    private record BuildResult(WorkingSet set, boolean degraded) {
    }

    /** 本次发送的上下文/步骤文本；workerBrief 仅工作集模式非空。 */
    private record MemoryView(String context, String steps, Map<String, Object> metadata,
                              String workerBrief) {
    }

    /** Structured Output 载荷。 */
    public record DecisionPayload(String actionId, String instruction, Map<String, Object> parameters,
                                  boolean finish, String finalOutput, String reason) {
    }
}
