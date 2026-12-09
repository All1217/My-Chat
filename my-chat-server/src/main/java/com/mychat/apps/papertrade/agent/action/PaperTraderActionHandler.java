package com.mychat.apps.papertrade.agent.action;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.action.ActionPromptSupport;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.papertrade.agent.PaperTradeDecisionCodec;
import com.mychat.apps.papertrade.agent.TradeDecisionBatch;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** PAPER_TRADER：决策落库与下单写工具（风控在工具内）。 */
@Component
public class PaperTraderActionHandler implements AgentActionHandler {

    private static final Logger log = LoggerFactory.getLogger(PaperTraderActionHandler.class);
    private static final int TRANSCRIPT_TAIL = 8000;

    private final ProfileToolCapability capability;
    private final ChatClient workflowChatClient;
    private final ObjectMapper objectMapper;
    private final PaperTradeDecisionCodec codec;
    private final PaperAiDecisionMapper decisionMapper;

    /** 注入工具执行器、结构化客户端、决策编解码器与落库查询。 */
    public PaperTraderActionHandler(
            ProfileToolCapability capability,
            @Qualifier("agentWorkflowChatClient") ChatClient workflowChatClient,
            ObjectMapper objectMapper,
            PaperTradeDecisionCodec codec,
            PaperAiDecisionMapper decisionMapper) {
        this.capability = capability;
        this.workflowChatClient = workflowChatClient;
        this.objectMapper = objectMapper;
        this.codec = codec;
        this.decisionMapper = decisionMapper;
    }

    @Override
    public AgentAction action() {
        return new AgentAction(
                "paper_trade_review",
                "读取模拟交易上下文，落库决策并可执行下单",
                "{\"instruction\":\"string\"}",
                "trade_decision_batch",
                // 虚拟盘异步轮不可等人批；闸门在工具内，与搜集员 REVERSIBLE_WRITE 同级
                AgentAction.SideEffectLevel.REVERSIBLE_WRITE);
    }

    /** 动作挂载的工具组。 */
    @Override
    public Set<String> toolGroups() {
        return Set.of("paper-decision", "paper-decision-write", "paper-trade-exec",
                "paper-run", "paper-market", "paper-strategy");
    }

    @Override
    public AgentStepResult handle(
            AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String message = ActionPromptSupport.message(request, decision) + """

                【输出约束】
                优先 recordAiDecisions(runId, decisionsJson)，再对需下单的决策 placePaperOrder(decisionId)。
                同时可在观察中输出 TradeDecisionBatch JSON：{"decisions":[...]} 供兜底。
                没有决策时输出 {"decisions":[]}，不要输出散文。
                完整批次只出现在本动作结果/工具中，不要依赖 Planner finalOutput。
                """;
        ProfileToolCapability.WorkerReply reply = capability.execute(
                request.context().scenarioId(),
                request,
                message,
                Set.of("paper-decision", "paper-decision-write", "paper-trade-exec",
                        "paper-run", "paper-market", "paper-strategy"),
                stepIndex);
        String runId = request.context().businessRef();
        PaperTradeDecisionCodec.Batch batch = codec.parseRaw(reply.content());
        if (batch == null) {
            batch = codec.fromRows(aiDecisions(runId));
        }
        CoerceResult coerced = batch == null
                ? coerceBatch(runId, reply.content()) : new CoerceResult(batch, 0, 0, "");
        PaperTradeDecisionCodec.Batch canonical = coerced.batch() == null
                ? codec.empty() : coerced.batch();
        int promptTokens = reply.promptTokens() + coerced.promptTokens();
        int completionTokens = reply.completionTokens() + coerced.completionTokens();
        String modelName = reply.modelName().isBlank()
                ? coerced.modelName() : reply.modelName();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("toolCalls", reply.toolCalls());
        metadata.put("toolName", "paper-trader");
        metadata.put("toolNames", reply.toolNames());
        metadata.put("promptTokens", promptTokens);
        metadata.put("completionTokens", completionTokens);
        metadata.put("tokenUsage", promptTokens + completionTokens);
        metadata.put("modelName", modelName);
        metadata.put("memoryKey", "paper-trader");
        return new AgentStepResult(
                stepIndex, action().id(), AgentStepResult.Status.SUCCEEDED,
                canonical.json(), null, metadata);
    }

    /** 查询本轮 AI 已落库决策；出场扫描行不参与渲染。 */
    private List<PaperAiDecision> aiDecisions(String runId) {
        if (!StringUtils.hasText(runId) || decisionMapper == null) {
            return List.of();
        }
        return decisionMapper.selectList(new LambdaQueryWrapper<PaperAiDecision>()
                .eq(PaperAiDecision::getRunId, runId.trim())
                .eq(PaperAiDecision::getSource, PaperAiDecision.SOURCE_AI)
                .orderByAsc(PaperAiDecision::getCreatedAt));
    }

    /** 原始观察不是批次时，用无工具客户端再收一次；失败则返回空批次。 */
    private CoerceResult coerceBatch(String runId, String raw) {
        try {
            ResponseEntity<ChatResponse, TradeDecisionBatch> response = workflowChatClient.prompt()
                    .user(user -> user.text("""
                            把下面的工具对话收成 TradeDecisionBatch。
                            只保留对话里已经出现的决策，不新增标的、价格或数量。
                            没有可执行决策时，返回 {"decisions":[]}。

                            {transcript}
                            """)
                            .param("transcript", tail(raw)))
                    .call()
                    .responseEntity(TradeDecisionBatch.class);
            ChatResponse chatResponse = response.getResponse();
            Usage usage = chatResponse == null || chatResponse.getMetadata() == null
                    ? null : chatResponse.getMetadata().getUsage();
            int promptTokens = usage == null || usage.getPromptTokens() == null
                    ? 0 : usage.getPromptTokens();
            int completionTokens = usage == null || usage.getCompletionTokens() == null
                    ? 0 : usage.getCompletionTokens();
            String modelName = chatResponse == null || chatResponse.getMetadata() == null
                    || chatResponse.getMetadata().getModel() == null
                    ? "" : chatResponse.getMetadata().getModel();
            return new CoerceResult(codec.fromBatch(response.getEntity()),
                    promptTokens, completionTokens, modelName);
        } catch (RuntimeException exception) {
            log.warn("交易观察收成批次失败 runId={}: {}", runId, exception.getMessage());
            return new CoerceResult(null, 0, 0, "");
        }
    }

    /** 保留对话尾部，决策通常写在末尾。 */
    private static String tail(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return text.length() <= TRANSCRIPT_TAIL
                ? text
                : text.substring(text.length() - TRANSCRIPT_TAIL);
    }

    /** 收批结果：批次 + 本次收批调用的 usage。 */
    private record CoerceResult(PaperTradeDecisionCodec.Batch batch, int promptTokens,
                                int completionTokens, String modelName) {
    }
}
