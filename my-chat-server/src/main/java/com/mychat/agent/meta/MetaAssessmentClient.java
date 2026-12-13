package com.mychat.agent.meta;

import com.mychat.agent.api.AgentStepResult;
import com.mychat.config.AgentMetaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/** 调一次模型产出结构化自评或交付前评审；任何失败都降级，由调用方走确定性路径。 */
@Component
public class MetaAssessmentClient {

    private static final Logger log = LoggerFactory.getLogger(MetaAssessmentClient.class);
    /** 步骤摘要里单条观察的最大字符数。 */
    private static final int OBSERVATION_PREVIEW = 300;

    private final ChatClient chatClient;
    private final AgentMetaProperties properties;

    /** 注入无工具的工作流客户端与超时配置。 */
    public MetaAssessmentClient(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            AgentMetaProperties properties) {
        this.chatClient = chatClient;
        this.properties = properties;
    }

    /**
     * 运行期自评：给出模式、置信度、缺口与计划草案。
     *
     * @return 自评结果；失败返回 {@code null}
     */
    public Result assess(MetaContext ctx, String plannerHint) {
        String prompt = """
                你是单 Agent 的元认知评估器。只做判断，不执行动作，不输出推理过程。
                用户目标：%s
                当前第 %d 步，已完成步骤：
                %s
                %s
                只输出 JSON：mode（EXECUTE|EXPLORE|VERIFY|REPLAN|STOP）、confidence（0~1）、
                evidenceSufficiency（SUFFICIENT|PARTIAL|MISSING）、claimEvidenceIds（引用的证据句柄）、
                blockingGaps（未解决缺口，字符串数组）、planItems（3~6 项待办，每项含 no/title/
                acceptance/actionId/noTool）、budgetRequest（NONE|EXTEND|CUT）、publicSummary（一句话，不含推理）。
                置信度只反映"结论是否被证据支撑"，不要表达情绪或把握感。
                """.formatted(text(ctx.request().input()), ctx.nextStepIndex(),
                stepsDigest(ctx.steps()), blankAsNone(plannerHint));
        Invoked<MetaAssessment.Payload> invoked =
                call(prompt, MetaAssessment.Payload.class);
        if (invoked == null) {
            return null;
        }
        return new Result(MetaAssessment.from(invoked.payload()), invoked.usage());
    }

    /**
     * 交付前评审：按 rubric 判断候选交付能否放行。
     *
     * @return 评审结论；失败返回 {@code null}
     */
    public ReviewResult evaluate(String rubric, String subjectKind, String draft,
                                 String evidenceDigest) {
        String prompt = """
                你是交付前评审。只判断能否放行，不改写内容，不输出推理过程。
                交付类型：%s
                验收标准：%s
                证据摘要：
                %s
                候选交付：
                %s
                只输出 JSON：verdict（PASS|REVISE|BLOCK）、severity（LOW|HIGH|BLOCKER）、
                missingEvidence（缺失的证据句柄，数组）、rewriteHint（一句改进要求）、
                findings（问题清单，数组）。
                证据不足却断言为事实时必须给 REVISE；引用了不存在的证据句柄必须给 BLOCK。
                """.formatted(subjectKind, blankAsNone(rubric), blankAsNone(evidenceDigest),
                text(draft));
        Invoked<ReviewPayload> invoked = call(prompt, ReviewPayload.class);
        if (invoked == null) {
            return null;
        }
        return new ReviewResult(reviewFrom(invoked.payload()), invoked.usage());
    }

    /** 统一调用：超时、解析失败、空返回都降级为 null。 */
    private <T> Invoked<T> call(String prompt, Class<T> payloadType) {
        long timeout = Math.max(500L, properties.getTimeoutMs());
        try {
            // 超时兜底，避免单次自评把整轮卡死
            return CompletableFuture.supplyAsync(() -> invoke(prompt, payloadType))
                    .orTimeout(timeout, TimeUnit.MILLISECONDS)
                    .join();
        } catch (CompletionException | CancellationException exception) {
            log.warn("元认知调用失败或超时（{}ms）: {}", timeout, rootMessage(exception));
            return null;
        } catch (RuntimeException exception) {
            log.warn("元认知调用异常: {}", rootMessage(exception));
            return null;
        }
    }

    /** 真正发起一次结构化输出调用，并把 usage 一起带回来。 */
    private <T> Invoked<T> invoke(String prompt, Class<T> payloadType) {
        ResponseEntity<ChatResponse, T> response = chatClient.prompt()
                .user(prompt)
                .call()
                .responseEntity(payloadType);
        T payload = response.getEntity();
        if (payload == null) {
            return null;
        }
        Usage usage = usageOf(response.getResponse());
        return new Invoked<>(payload, new MetaUsage(
                usage == null ? 0 : number(usage.getPromptTokens()),
                usage == null ? 0 : number(usage.getCompletionTokens()),
                modelOf(response.getResponse())));
    }

    /** 最近几步的动作与观察摘要，避免把全部轨迹塞进提示。 */
    private String stepsDigest(List<AgentStepResult> steps) {
        if (steps.isEmpty()) {
            return "（无）";
        }
        StringBuilder builder = new StringBuilder();
        int from = Math.max(0, steps.size() - 4);
        for (int i = from; i < steps.size(); i++) {
            AgentStepResult step = steps.get(i);
            builder.append("- #").append(step.index()).append(' ').append(step.actionId())
                    .append(' ').append(step.status()).append(": ")
                    .append(truncate(step.observation())).append('\n');
        }
        return builder.toString();
    }

    /** 取 usage；无 metadata 时返回 null。 */
    private static Usage usageOf(ChatResponse response) {
        return response == null || response.getMetadata() == null
                ? null : response.getMetadata().getUsage();
    }

    /** 取模型名。 */
    private static String modelOf(ChatResponse response) {
        return response == null || response.getMetadata() == null
                || response.getMetadata().getModel() == null
                ? "" : response.getMetadata().getModel();
    }

    /** 整数兜底。 */
    private static int number(Integer value) {
        return value == null ? 0 : value;
    }

    /** 评审载荷转领域对象。 */
    private Review reviewFrom(ReviewPayload payload) {
        if (payload == null) {
            return null;
        }
        String verdict = payload.verdict() == null ? "REVISE" : payload.verdict().trim();
        if (!"PASS".equals(verdict) && !"BLOCK".equals(verdict)) {
            verdict = "REVISE";
        }
        return new Review(verdict,
                payload.severity() == null ? "LOW" : payload.severity(),
                payload.missingEvidence() == null ? List.of() : List.copyOf(payload.missingEvidence()),
                payload.rewriteHint() == null ? "" : payload.rewriteHint(),
                payload.findings() == null ? List.of() : List.copyOf(payload.findings()));
    }

    /** 文本兜底与截断。 */
    private static String truncate(String value) {
        String text = value == null ? "" : value.trim();
        return text.length() <= OBSERVATION_PREVIEW
                ? text : text.substring(0, OBSERVATION_PREVIEW) + "…";
    }

    /** 空提示串展示为"无"。 */
    private static String blankAsNone(String value) {
        return value == null || value.isBlank() ? "（无）" : value;
    }

    /** 文本兜底。 */
    private static String text(String value) {
        return value == null ? "" : value;
    }

    /** 取异常根因消息。 */
    private static String rootMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }

    /** 一次调用的载荷与 usage。 */
    private record Invoked<T>(T payload, MetaUsage usage) {
    }

    /** 一次自评的结果：领域对象 + usage。 */
    public record Result(MetaAssessment assessment, MetaUsage usage) {
    }

    /** 一次评审的结果：结论 + usage。 */
    public record ReviewResult(Review review, MetaUsage usage) {
    }

    /** 一次评审的结论。 */
    public record Review(String verdict, String severity, List<String> missingEvidence,
                         String rewriteHint, List<String> findings) {

        /** 是否放行。 */
        public boolean pass() {
            return "PASS".equals(verdict);
        }
    }

    /** 评审载荷。 */
    public record ReviewPayload(String verdict, String severity, List<String> missingEvidence,
                                String rewriteHint, List<String> findings) {
    }
}
