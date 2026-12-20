package com.mychat.apps.roleplay.session;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.apps.roleplay.entity.dto.RoleplayEndDecision;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.common.ChatStreamEvent;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 回合结束 stage：命中则锁定会话并发 roleplay_end；失败/低轮数 fail-open。 */
class RoleplayEndDecisionStageTest {

    private ChatTurnContext context(String userPrompt) {
        ChatTurnContext ctx = ChatTurnContext.openFor(
                AgentScenarioId.ROLEPLAY, userPrompt, userPrompt, userPrompt, "s1", null, false, null);
        ctx.setAgentRunResult(new AgentRunResult(AgentRunResult.Status.SUCCEEDED,
                "（转身）那我先走了。", List.of(), null, null));
        ctx.setDialogueHistory("用户：酒馆老板招力工。");
        return ctx;
    }

    private RoleplaySession session(int turns) {
        RoleplaySession session = new RoleplaySession();
        session.setId("s1");
        session.setStatus("ACTIVE");
        session.setConversationMode(RoleplayConversationMode.COMPANION);
        session.setTurnCount(turns);
        return session;
    }

    @Test
    void shouldEndSessionAndEmitRoleplayEndOnAcceptedDecision() {
        RoleplayConversationEndJudge judge = mock(RoleplayConversationEndJudge.class);
        RoleplaySessionService sessionService = mock(RoleplaySessionService.class);
        RoleplaySessionEndProperties properties = new RoleplaySessionEndProperties();
        RoleplayEndDecisionStage stage = new RoleplayEndDecisionStage(judge, sessionService, properties);
        RoleplaySession session = session(1);
        when(sessionService.require("s1")).thenReturn(session);
        when(judge.decide(eq(session), anyString(), anyString(), any()))
                .thenReturn(Optional.of(new RoleplayEndDecision(true, "NATURAL_EXIT",
                        "角色决定离开", "昴决定去酒馆找力工", 0.95)));
        when(sessionService.endByCharacter("s1", "NATURAL_EXIT", "昴决定去酒馆找力工"))
                .thenReturn(true);
        ChatTurnContext ctx = context("酒馆老板在招力工，你去看看？");

        stage.execute(ctx).block();

        verify(sessionService).endByCharacter("s1", "NATURAL_EXIT", "昴决定去酒馆找力工");
        List<ChatStreamEvent> events = ctx.getAccumulated();
        assertThat(events).anyMatch(event -> ChatStreamEvent.TYPE_ROLEPLAY_END.equals(event.type()));
        ChatStreamEvent endEvent = events.stream()
                .filter(event -> ChatStreamEvent.TYPE_ROLEPLAY_END.equals(event.type()))
                .findFirst().orElseThrow();
        assertThat(endEvent.args()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> args = (Map<String, Object>) endEvent.args();
        assertThat(args).containsEntry("endType", "NATURAL_EXIT")
                .containsEntry("summary", "昴决定去酒馆找力工");
    }

    @Test
    void shouldFailOpenWhenJudgeErrors() {
        RoleplayConversationEndJudge judge = mock(RoleplayConversationEndJudge.class);
        RoleplaySessionService sessionService = mock(RoleplaySessionService.class);
        RoleplayEndDecisionStage stage = new RoleplayEndDecisionStage(
                judge, sessionService, new RoleplaySessionEndProperties());
        when(sessionService.require("s1")).thenReturn(session(2));
        when(judge.decide(any(), anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("judge down"));

        ChatTurnContext ctx = context("你好");
        stage.execute(ctx).block();

        verify(sessionService, never()).endByCharacter(anyString(), anyString(), anyString());
        assertThat(ctx.getAccumulated()).isEmpty();
    }

    @Test
    void shouldRespectMinimumTurnsUnlessExplicitFarewell() {
        RoleplayConversationEndJudge judge = mock(RoleplayConversationEndJudge.class);
        RoleplaySessionService sessionService = mock(RoleplaySessionService.class);
        RoleplayEndDecisionStage stage = new RoleplayEndDecisionStage(
                judge, sessionService, new RoleplaySessionEndProperties());
        RoleplaySession first = session(0);
        when(sessionService.require("s1")).thenReturn(first);

        stage.execute(context("酒馆可以找工作")).block();

        verify(judge, never()).decide(any(), anyString(), anyString(), any());

        when(judge.decide(any(), anyString(), anyString(), any())).thenReturn(Optional.empty());
        stage.execute(context("再见，我先走了")).block();
        verify(judge).decide(eq(first), eq("再见，我先走了"), anyString(), any());
    }
}
