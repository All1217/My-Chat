package com.mychat.agent.action;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.papertrade.agent.PaperTradeDecisionCodec;
import com.mychat.apps.papertrade.agent.action.PaperTraderActionHandler;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 工具型动作必须按请求场景取 Profile，而不是写死某个场景。 */
class ActionScenarioBindingTest {

    /** 文件动作使用请求场景。 */
    @Test
    void fileActionShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        assertBinding(new FileActionHandler(capability), capability,
                AgentScenarioId.MARKET_ANALYSIS);
    }

    /** 搜索动作使用请求场景。 */
    @Test
    void searchActionShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        assertBinding(new SearchActionHandler(capability), capability,
                AgentScenarioId.PAPER_RESEARCH);
    }

    /** Shell 动作使用请求场景。 */
    @Test
    void shellActionShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        assertBinding(new ShellActionHandler(capability), capability,
                AgentScenarioId.PAPER_TRADER);
    }

    /** 研究动作使用请求场景。 */
    @Test
    void paperResearchShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        assertBinding(new PaperResearchActionHandler(capability), capability,
                AgentScenarioId.MAIN_CHAT);
    }

    /** 票仓分析动作使用请求场景。 */
    @Test
    void paperWarehouseAnalyzeShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        assertBinding(new PaperWarehouseAnalyzeActionHandler(capability), capability,
                AgentScenarioId.MAIN_CHAT);
    }

    /** 阶段评估动作使用请求场景。 */
    @Test
    void paperTradeEvaluateShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        assertBinding(new PaperTradeEvaluateActionHandler(capability), capability,
                AgentScenarioId.MAIN_CHAT);
    }

    /** 交易员动作使用请求场景。 */
    @Test
    void paperTraderShouldUseRequestScenario() {
        ProfileToolCapability capability = capability();
        PaperTradeDecisionCodec codec = mock(PaperTradeDecisionCodec.class);
        when(codec.parseRaw(any())).thenReturn(
                new PaperTradeDecisionCodec.Batch("{\"decisions\":[]}", 0));
        PaperTraderActionHandler handler = new PaperTraderActionHandler(
                capability,
                new com.mychat.agent.runtime.StructuredOutputRepairService(
                        new ObjectMapper(), mock(ChatClient.class)),
                new ObjectMapper(), codec,
                mock(PaperAiDecisionMapper.class));

        assertBinding(handler, capability, AgentScenarioId.MARKET_ANALYSIS);
    }

    /** 执行一次动作并断言 capability 收到的是请求场景。 */
    private static void assertBinding(AgentActionHandler handler,
                                      ProfileToolCapability capability,
                                      AgentScenarioId requestScenario) {
        AgentRunRequest request = request(requestScenario);
        AgentDecision decision = new AgentDecision(
                handler.action().id(), "do it", Map.of(), false, "", "test");

        handler.handle(request, decision, 1);

        verify(capability).execute(
                eq(requestScenario), same(request), any(), any(), anyInt());
    }

    /** 创建 capability mock，返回固定 WorkerReply。 */
    private static ProfileToolCapability capability() {
        ProfileToolCapability capability = mock(ProfileToolCapability.class);
        when(capability.execute(any(), any(), any(), any(), anyInt()))
                .thenReturn(new ProfileToolCapability.WorkerReply(
                        "ok", 1, 1, "stub", 0, List.of()));
        return capability;
    }

    /** 构造最小运行请求。 */
    private static AgentRunRequest request(AgentScenarioId scenarioId) {
        AgentRunContext context = new AgentRunContext(
                "run-" + scenarioId.name(), scenarioId, "conv", null, null, null, null, Map.of());
        return new AgentRunRequest("input", context, Map.of());
    }
}
