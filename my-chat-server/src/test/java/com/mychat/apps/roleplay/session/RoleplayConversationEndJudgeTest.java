package com.mychat.apps.roleplay.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.creation.workspace.RoleplayWorkspaceStructuredClient;
import com.mychat.apps.roleplay.entity.dto.RoleplayEndDecision;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 结束判定器：仅在高置信度且合法 ending 类型时接受；低置信度/非结束/非法类型一律不结束。 */
class RoleplayConversationEndJudgeTest {

    private RoleplaySession session() {
        RoleplaySession session = new RoleplaySession();
        session.setId("s1");
        session.setStatus("ACTIVE");
        session.setConversationMode(RoleplayConversationMode.COMPANION);
        session.setTurnCount(2);
        session.setCardSnapshot("{\"data\":{\"name\":\"菜月・昴\",\"description\":\"异世界少年\","
                + "\"personality\":\"嘴硬心软\",\"scenario\":\"王都\",\"system_prompt\":\"保持人设\"}}");
        return session;
    }

    @Test
    void shouldAcceptHighConfidenceNaturalExit() {
        RoleplayWorkspaceStructuredClient client = mock(RoleplayWorkspaceStructuredClient.class);
        RoleplaySessionEndProperties properties = new RoleplaySessionEndProperties();
        RoleplayConversationEndJudge judge =
                new RoleplayConversationEndJudge(client, properties, new ObjectMapper());
        when(client.callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REVIEW), anyString(),
                anyString(), eq(RoleplayEndDecision.class), anyString()))
                .thenReturn(new RoleplayEndDecision(true, "natural_exit",
                        "角色得到工作线索决定离开", "昴决定去酒馆找力工", 0.92));

        Optional<RoleplayEndDecision> result = judge.decide(session(), "酒馆老板在招力工",
                "（拍了拍裤子）那我先去看看，回头再聊。", "历史对话");

        assertThat(result).isPresent();
        assertThat(result.get().endType()).isEqualTo("NATURAL_EXIT");
        assertThat(result.get().summary()).isEqualTo("昴决定去酒馆找力工");
        verify(client).callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REVIEW), anyString(),
                anyString(), eq(RoleplayEndDecision.class), anyString());
    }

    @Test
    void shouldRejectLowConfidenceOrNoneOrUnknownType() {
        RoleplayWorkspaceStructuredClient client = mock(RoleplayWorkspaceStructuredClient.class);
        RoleplayConversationEndJudge judge = new RoleplayConversationEndJudge(
                client, new RoleplaySessionEndProperties(), new ObjectMapper());
        when(client.callAndParse(anyString(), anyString(), anyString(), eq(RoleplayEndDecision.class), anyString()))
                .thenReturn(
                        new RoleplayEndDecision(true, "NATURAL_EXIT", "r", "s", 0.5),
                        new RoleplayEndDecision(false, "NONE", "r", "s", 0.99),
                        new RoleplayEndDecision(true, "GOODBYE", "r", "s", 0.99));

        assertThat(judge.decide(session(), "u", "r", "")).isEmpty();
        assertThat(judge.decide(session(), "u", "r", "")).isEmpty();
        assertThat(judge.decide(session(), "u", "r", "")).isEmpty();
    }
}
