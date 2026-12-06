package com.mychat.apps.papertrade.agent.action;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.papertrade.agent.PaperTradeDecisionCodec;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/** 交易员动作观察恒为 canonical 批次。 */
@ExtendWith(MockitoExtension.class)
class PaperTraderActionHandlerTest {

    @Mock
    private ProfileToolCapability capability;
    @Mock
    private ChatClient workflowChatClient;
    @Mock
    private PaperAiDecisionMapper decisionMapper;

    private PaperTraderActionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new PaperTraderActionHandler(capability, workflowChatClient,
                new ObjectMapper(), new PaperTradeDecisionCodec(new ObjectMapper()),
                decisionMapper);
    }

    /** 工具回执是 prose 时，raw 已含空批次则直接 canonical。 */
    @Test
    void shouldKeepEmptyBatchFromRaw() {
        when(capability.execute(any(), any(), any(), any(), anyInt())).thenReturn(
                new ProfileToolCapability.WorkerReply(
                        "{\"decisions\":[]}", 10, 5, "stub", 1, List.of("recordAiDecisions")));

        AgentStepResult step = handler.handle(request(), AgentDecision.action(
                "paper_trade_review", "review", Map.of()), 1);

        assertThat(step.observation()).contains("\"decisions\":[]");
        assertThat(step.metadata()).containsEntry("toolCalls", 1);
    }

    /** raw 是 prose 时从本轮 AI 落库行渲染 canonical 批次。 */
    @Test
    void shouldRenderStoredAiRows() {
        PaperAiDecision row = new PaperAiDecision();
        row.setAction("HOLD");
        row.setSymbol("600519");
        row.setQty(0);
        row.setConfidence(new BigDecimal("0.3"));
        row.setRationale("观望");
        row.setRisksJson("[]");
        row.setSource(PaperAiDecision.SOURCE_AI);
        when(capability.execute(any(), any(), any(), any(), anyInt())).thenReturn(
                new ProfileToolCapability.WorkerReply(
                        "落库成功（count=1）", 10, 5, "stub", 1, List.of("recordAiDecisions")));
        when(decisionMapper.selectList(any())).thenReturn(List.of(row));

        AgentStepResult step = handler.handle(request(), AgentDecision.action(
                "paper_trade_review", "review", Map.of()), 1);

        assertThat(step.observation()).contains("600519");
        assertThat(step.observation()).contains("\"decisions\"");
    }

    /** 构造交易员请求。 */
    private AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext(
                "run-1", AgentScenarioId.PAPER_TRADER, "chat", null, null, null,
                "run-1", Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }
}
