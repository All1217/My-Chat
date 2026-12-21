package com.mychat.apps.roleplay.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.eval.StubChatModel;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.safety.RoleplayOutputGuard;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 角色扮演回复动作：Worker token 入 step metadata，接地事实转 step metadata。 */
class RoleplayReplyActionHandlerTest {

    /** 模型 usage 与接地事实写入 metadata，供评估/诊断使用。 */
    @Test
    void shouldRecordTokensAndGroundingFacts() {
        StubChatModel model = new StubChatModel(List.of(
                new StubChatModel.ScriptedTurn("角色回复正文", 30, 12, "rp-model")));
        RoleplayOutputGuard guard = mock(RoleplayOutputGuard.class);
        when(guard.sanitize(anyString()))
                .thenReturn(new RoleplayOutputGuard.GuardedText("角色回复正文", null));
        RoleplayReplyActionHandler handler = new RoleplayReplyActionHandler(
                ChatClient.builder(model).build(), guard, mock(RoleplayEventService.class),
                new ObjectMapper());
        String grounding = "{\"knowledgeHits\":2,\"loreHits\":1,\"filteredCount\":3,"
                + "\"citations\":[{\"filename\":\"a.md\",\"chunkId\":\"c1\"}]}";
        AgentRunRequest request = request(Map.of("roleplayGrounding", grounding));

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("roleplay", "继续", Map.of()), 1);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation()).isEqualTo("角色回复正文");
        assertThat(result.metadata())
                .containsEntry("promptTokens", 30)
                .containsEntry("completionTokens", 12)
                .containsEntry("tokenUsage", 42)
                .containsEntry("modelName", "rp-model")
                .containsEntry("groundingKnowledgeHits", 2)
                .containsEntry("groundingLoreHits", 1)
                .containsEntry("groundingFilteredCount", 3)
                .containsEntry("groundingCitationsCount", 1)
                .containsKey("citations")
                .doesNotContainKey("guardrailRule");
    }

    /** 接地事实 JSON 非法或缺失时不影响回复，只缺少接地字段。 */
    @Test
    void shouldIgnoreBrokenGroundingMetadata() {
        StubChatModel model = new StubChatModel(List.of(
                new StubChatModel.ScriptedTurn("回复", 10, 5, "rp-model")));
        RoleplayOutputGuard guard = mock(RoleplayOutputGuard.class);
        when(guard.sanitize(anyString()))
                .thenReturn(new RoleplayOutputGuard.GuardedText("回复", null));
        RoleplayReplyActionHandler handler = new RoleplayReplyActionHandler(
                ChatClient.builder(model).build(), guard, mock(RoleplayEventService.class),
                new ObjectMapper());

        AgentStepResult result = handler.handle(
                request(Map.of("roleplayGrounding", "not-json")),
                AgentDecision.action("roleplay", "继续", Map.of()), 1);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation()).isEqualTo("回复");
        assertThat(result.metadata()).doesNotContainKey("groundingKnowledgeHits")
                .containsEntry("tokenUsage", 15);
    }

    /** 构造带会话与 grounding metadata 的请求。 */
    private static AgentRunRequest request(Map<String, String> metadata) {
        AgentRunContext context = new AgentRunContext("run-rp", AgentScenarioId.ROLEPLAY,
                "conv-1", null, null, null, "sess-1", metadata);
        return new AgentRunRequest("你好", context, Map.of("contextText", "system"));
    }
}
