package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.config.ChatClientRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** L1 Map 调用与输出清洗：空值/超长/条目上限，不编造。 */
class RoleplayWorkspaceMapServiceTest {

    @Test
    void shouldCallModelParseAndSanitizeMapPayload() {
        ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("{}");
        StructuredOutputRepairService repair = mock(StructuredOutputRepairService.class);
        RoleplayWorkspaceMapPayload raw = new RoleplayWorkspaceMapPayload(
                "摘".repeat(1200),
                List.of(new RoleplayWorkspaceMapPayload.MapCharacter("菜月昴", List.of("昴", " "),
                        List.of("逞强"), "状态".repeat(100), true)),
                List.of(new RoleplayWorkspaceMapPayload.MapEvent("事件", List.of("菜月昴"),
                        "经".repeat(800), true)),
                List.of(new RoleplayWorkspaceMapPayload.MapWorldFact("地点", "赃物库",
                        "贫民窟的赃物库", List.of("赃物库"))),
                List.of(), List.of(), List.of());
        when(repair.parseOrRepair(eq("{}"), eq(RoleplayWorkspaceMapPayload.class), anyString()))
                .thenReturn(raw);
        RoleplayWorkspaceMapService service = new RoleplayWorkspaceMapService(
                client, mock(ChatClientRegistry.class), repair, new RoleplayWorkspaceProperties());
        RoleplayWorkspaceTextService.Chunk chunk = new RoleplayWorkspaceTextService.Chunk(
                "chapter010", "chapter010", "第一章", 1, 1, 0, 0, 10, "菜月昴在贫民窟。");

        RoleplayWorkspaceMapPayload result = service.summarize(chunk);

        assertThat(result.summary()).hasSize(600);
        assertThat(result.characters()).hasSize(1);
        assertThat(result.characters().get(0).aliases()).containsExactly("昴");
        assertThat(result.characters().get(0).state()).hasSize(200);
        assertThat(result.events().get(0).summary()).hasSize(600);
        verify(repair).parseOrRepair(eq("{}"), eq(RoleplayWorkspaceMapPayload.class), anyString());
    }
}
