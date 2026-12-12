package com.mychat.service.agent.pipeline;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.agent.quality.MainChatQualityPolicy;
import com.mychat.service.agent.MainChatRuntimeService;
import com.mychat.service.agent.OrchestrateDialogueContextService;
import com.mychat.service.agent.context.MainChatContextAssembler;
import com.mychat.service.agent.pipeline.stage.AssembleContextStage;
import com.mychat.service.agent.pipeline.stage.EmitRouteStage;
import com.mychat.service.agent.pipeline.stage.LoadDialogueContextStage;
import com.mychat.service.agent.pipeline.stage.OrchestrateStage;
import com.mychat.service.agent.pipeline.stage.QualityLoopStage;
import com.mychat.service.agent.pipeline.stage.StreamFinalAnswerStage;
import com.mychat.service.agent.quality.AgentEvaluatorOptimizerService;
import com.mychat.service.chat.ChatAssistantTurnService;
import com.mychat.utils.ChatStreamEventWriter;
import com.mychat.utils.TurnStreamContext;
import com.mychat.utils.WorkspaceUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.SessionService;
import reactor.core.publisher.Hooks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 执行链路验收：回合上下文必须能跨 {@code boundedElastic()} 传到编排线程，
 * 否则 Planner 里的思考采集 Advisor 读不到 sink，整条思考链路失效。
 * <p>
 * 这里用假的 Runtime 直接扮演 Advisor：在编排线程上读上下文、发思考事件，
 * 再从 NDJSON 里核对事件类型、步骤归属与顺序。
 */
class TurnStreamContextPropagationTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeAll
    static void enablePropagation() {
        // 与 ContextPropagationConfiguration 等效：注册访问器 + 打开自动传播
        TurnStreamContext.registerAccessor();
        Hooks.enableAutomaticContextPropagation();
    }

    @AfterAll
    static void resetPropagation() {
        Hooks.disableAutomaticContextPropagation();
    }

    /** 编排线程能读到上下文，思考事件按 stepId 出现在 NDJSON 里。 */
    @Test
    void thinkingReachesOrchestrateThreadAndFlowsToNdjson() throws Exception {
        OrchestrateDialogueContextService dialogue = mock(OrchestrateDialogueContextService.class);
        MainChatRuntimeService runtime = mock(MainChatRuntimeService.class);
        SessionService sessions = mock(SessionService.class);
        ChatAssistantTurnService turns = mock(ChatAssistantTurnService.class);

        when(dialogue.buildForOrchestrate("chat-1")).thenReturn(null);
        // 假 Runtime：模拟 ReasoningStreamAdvisor 在编排线程上的行为
        when(runtime.run(any())).thenAnswer(invocation -> {
            TurnStreamContext context = TurnStreamContext.current();
            assertNotNull(context, "编排线程上读不到回合上下文，思考链路会静默失效");
            context.emitThinking("先看声明。");
            TurnStreamContext.setStep("run-step-1");
            context.emitThinking("再看循环条件。");
            return new AgentRunResult(
                    AgentRunResult.Status.SUCCEEDED, "答复正文", List.of(), null, Map.of());
        });

        ChatTurnPipeline pipeline = new ChatTurnPipeline(
                new EmitRouteStage(),
                new LoadDialogueContextStage(dialogue),
                new AssembleContextStage(
                        new MainChatContextAssembler(new DefaultContextAssembler())),
                new OrchestrateStage(runtime),
                new StreamFinalAnswerStage(),
                new QualityLoopStage(
                        mock(AgentEvaluatorOptimizerService.class),
                        mock(WorkspaceUtil.class),
                        new MainChatQualityPolicy(),
                        mock(com.mychat.agent.tool.ChatClientProfileFactory.class),
                        mock(com.mychat.agent.runtime.ScenarioProfileRegistry.class)),
                new ChatTurnFinalizer(new OrchestrateTurnPersistence(sessions), turns),
                new ChatStreamEventWriter());

        List<String> lines = pipeline
                .streamOrchestrate("agent-in", "短问", "短问", "chat-1", null, false, null)
                .collectList()
                .block();

        List<String> types = new ArrayList<>();
        List<JsonNode> thinkingEvents = new ArrayList<>();
        for (String line : lines) {
            JsonNode node = mapper.readTree(line);
            types.add(node.get("type").asText());
            if ("thinking_delta".equals(node.get("type").asText())) {
                thinkingEvents.add(node);
            }
        }

        assertEquals(List.of("route", "thinking_delta", "thinking_delta", "text_delta", "done"), types);
        assertEquals("先看声明。", thinkingEvents.get(0).get("text").asText());
        // 第一条无步骤归属，第二条挂到 step-1
        assertEquals(true, thinkingEvents.get(0).get("stepId") == null
                || thinkingEvents.get(0).get("stepId").isNull());
        assertEquals("run-step-1", thinkingEvents.get(1).get("stepId").asText());
    }
}
