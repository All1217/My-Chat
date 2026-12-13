package com.mychat.apps.papertrade.agent.action;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 模拟炒股审单动作：只读工具取证据，产出审单结论。
 * <p>
 * 刻意不用 {@code ActionPromptSupport}：它要求「四段式执行器输出」，
 * 与审单需要的 JSON 结论冲突。
 */
@Component
public class PaperTradeGateActionHandler implements AgentActionHandler {

    private static final Logger log = LoggerFactory.getLogger(PaperTradeGateActionHandler.class);
    /** 审单可用的只读工具组。 */
    private static final Set<String> READ_TOOLS = Set.of(
            "paper-decision", "paper-research-feed", "paper-market", "paper-strategy");
    /** 模型 id 在 request.parameters 里的键名，由审单调用方注入。 */
    private static final String MODEL_PARAM = "reviewerModelId";

    private final ProfileToolCapability capability;

    /** 注入受限工具执行器。 */
    public PaperTradeGateActionHandler(ProfileToolCapability capability) {
        this.capability = capability;
    }

    /** 动作描述：只读。 */
    @Override
    public AgentAction action() {
        return new AgentAction(
                "paper_trade_gate",
                "只读核对本轮交易决策的证据与风险，产出审单结论",
                "{\"instruction\":\"string\"}",
                "trade_review_verdict",
                AgentAction.SideEffectLevel.READ_ONLY);
    }

    /** 动作挂载的只读工具组。 */
    @Override
    public Set<String> toolGroups() {
        return READ_TOOLS;
    }

    /** 执行审单：读证据 → 输出 verdict JSON。 */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String message = contextText(request) + """

                【审单范围】
                只审 action=BUY 的决策；SELL / HOLD 一律 PASS。
                【审核要点】
                1. 买入理由引用的证据是否存在于本轮研究卡或行情数据中；
                2. 研究卡 risks 里列出的风险是否被正面回应；
                3. 是否违反策略或仓位约束。
                【输出格式】
                只输出 JSON，不要散文：
                {"verdict":"PASS|REVISE|BLOCK","severity":"LOW|HIGH|BLOCKER",
                 "decisions":[{"symbol":"","verdict":"PASS|REVISE","reason":""}],
                 "findings":["..."],"requiredFixes":["..."]}
                证据不足必须 REVISE；编造证据必须 BLOCK。
                """;
        ProfileToolCapability.WorkerReply reply = capability.execute(
                request.context().scenarioId(),
                request,
                message,
                READ_TOOLS,
                stepIndex,
                modelId(request));
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("toolCalls", reply.toolCalls());
        metadata.put("toolName", "paper-review");
        metadata.put("toolNames", reply.toolNames());
        metadata.put("promptTokens", reply.promptTokens());
        metadata.put("completionTokens", reply.completionTokens());
        metadata.put("tokenUsage", reply.promptTokens() + reply.completionTokens());
        metadata.put("modelName", reply.modelName());
        log.info("审单完成 runId={} step={} tokens={}", request.context().runId(), stepIndex,
                reply.promptTokens() + reply.completionTokens());
        return new AgentStepResult(stepIndex, action().id(), AgentStepResult.Status.SUCCEEDED,
                reply.content() == null ? "" : reply.content(), null, metadata);
    }

    /** 取运行上下文文本；缺失时退回用户输入。 */
    private static String contextText(AgentRunRequest request) {
        Object context = request.parameters().get("contextText");
        String text = context == null ? "" : String.valueOf(context);
        return text.isBlank() ? String.valueOf(request.input()) : text;
    }

    /** 审单模型 id；空白表示沿用默认模型。 */
    private static String modelId(AgentRunRequest request) {
        Object value = request.parameters().get(MODEL_PARAM);
        return value == null ? "" : String.valueOf(value);
    }
}
