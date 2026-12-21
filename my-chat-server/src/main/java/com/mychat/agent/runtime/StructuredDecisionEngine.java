package com.mychat.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.CompletionRequest;
import com.mychat.agent.context.ContextPlanner;
import com.mychat.agent.eval.AgentEvalSanitizer;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentMemoryProperties;
import com.mychat.agent.memory.WorkingMemoryAssembler;
import com.mychat.agent.memory.WorkingMemoryStore;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.core.Ordered;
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

    /** 原始 Planner 提示词常量：未启用元认知时逐字节使用，保证旧行为不变。 */
    private static final String PLANNER_PROMPT = """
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

    /** 元认知启用时追加的两行；未启用时不拼接，避免旧提示词多出空行。 */
    private static final String META_SECTION = """
            元认知提示：{metaHint}
            上一轮评审要求：{metaFeedback}
            """;

    private final ChatClient chatClient;
    private final AgentTracePublisher tracePublisher;
    private final ObjectMapper objectMapper;
    private final ScenarioCompletionPolicyRegistry completionPolicies;
    private final ContextPlanner contextPlanner;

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
        this.contextPlanner = new ContextPlanner(memoryProperties, memoryStore, memoryAssembler);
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
            PlannerRawCapture capture = new PlannerRawCapture();
            String failureKind;
            try {
                PromptResult promptResult = requestDecision(context, validationError, capture);
                AgentDecision decision = withWorkerBrief(
                        toDecision(promptResult.payload()), promptResult.workerBrief());
                validationError = validate(context, decision);
                if (validationError.isBlank()) {
                    publishTrace(context, traceId, AgentStepResult.Status.SUCCEEDED,
                            decision.finish() ? "finish" : decision.actionId(), "",
                            System.currentTimeMillis() - startedAt, promptResult.metadata());
                    return decision;
                }
                failureKind = "PLANNER_VALIDATION";
            } catch (RuntimeException exception) {
                lastFailure = exception;
                validationError = "结构化输出解析失败: " + exception.getMessage();
                failureKind = isTransport(exception.getMessage())
                        ? "MODEL_TRANSPORT" : "PLANNER_PARSE";
            }
            // 失败 attempt 才落失败细分与原始输出预览（脱敏、≤500 字），只进内部 span metadata
            Map<String, Object> failedMeta = new LinkedHashMap<>();
            failedMeta.put("attemptStep", context.nextStepIndex());
            failedMeta.put("failureKind", failureKind);
            if (capture.raw() != null && !capture.raw().isBlank()) {
                failedMeta.put("rawOutputPreview",
                        AgentEvalSanitizer.preview(capture.raw(), 500));
            }
            publishTrace(context, traceId, AgentStepResult.Status.FAILED,
                    "", validationError, System.currentTimeMillis() - startedAt, failedMeta);
        }
        throw new IllegalStateException("决策输出两次校验失败: " + validationError, lastFailure);
    }

    /** 调用模型生成结构化载荷；返回决策载荷与本次 prompt 的账本。 */
    private PromptResult requestDecision(AgentDecisionContext context, String validationError,
                                         PlannerRawCapture capture) {
        ContextPlanner.Plan view = contextPlanner.plan(context);
        // 未启用元认知时用原始 prompt，保证提示词字节级不变
        String prompt = context.hasMetaHint() ? PLANNER_PROMPT + META_SECTION : PLANNER_PROMPT;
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
                        .param("plannerGuidance", ScenarioPlanRules.guidance(context.profile()))
                        .param("metaHint", context.metaHint().isBlank() ? "无" : context.metaHint())
                        .param("metaFeedback", context.metaFeedback().isBlank()
                                ? "无" : context.metaFeedback()))
                .advisors(capture)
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
        if (response.getResponse() != null && response.getResponse().getMetadata() != null
                && response.getResponse().getMetadata().getModel() != null) {
            metadata.put("modelName", response.getResponse().getMetadata().getModel());
        }
        return new PromptResult(response.getEntity(), metadata, view.workerBrief());
    }

    /** 异常文本是否更像模型传输/限流问题。 */
    private static boolean isTransport(String message) {
        String lower = message == null ? "" : message.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("超时") || lower.contains("连接")
                || lower.contains("connection") || lower.contains("rate limit")
                || lower.contains("限流") || lower.contains("429")
                || lower.contains("500") || lower.contains("502")
                || lower.contains("503") || lower.contains("504");
    }

    /**
     * 抓取 Planner 本次原始模型输出（只用于失败 attempt 的诊断预览）。
     * 透传调用链，不改变请求/响应；原始输出不落公开时间线、不进日志。
     */
    private static final class PlannerRawCapture implements CallAdvisor {

        private String raw;

        /** 透传调用并抓取 AssistantMessage 文本。 */
        @Override
        public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
            ChatClientResponse response = chain.nextCall(request);
            if (response != null && response.chatResponse() != null
                    && response.chatResponse().getResult() != null
                    && response.chatResponse().getResult().getOutput() != null) {
                raw = response.chatResponse().getResult().getOutput().getText();
            }
            return response;
        }

        /** 顾问名。 */
        @Override
        public String getName() {
            return "plannerRawOutputCapture";
        }

        /** 排在内置模型调用顾问（LOWEST_PRECEDENCE）之前执行。 */
        @Override
        public int getOrder() {
            return 0;
        }

        /** 抓取到的原始文本。 */
        private String raw() {
            return raw;
        }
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
    private static String budgetGuidance(AgentDecisionContext context,
                                         ContextPlanner.Plan view) {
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

    /** Structured Output 载荷。 */
    public record DecisionPayload(String actionId, String instruction, Map<String, Object> parameters,
                                  boolean finish, String finalOutput, String reason) {
    }
}
