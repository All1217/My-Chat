package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.config.ChatModelFactory;
import com.mychat.mapper.LlmModelMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 结构化客户端：截断/空正文识别为不可盲目重试的专用异常；正常 JSON 交给修复器。 */
class RoleplayWorkspaceStructuredClientTest {

    private ChatClient mockClient(ChatResponse response) {
        ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(anyString()).call().chatResponse())
                .thenReturn(response);
        return client;
    }

    private ChatResponse response(String text, String finishReason, int completionTokens) {
        ChatResponse response = mock(ChatResponse.class);
        Generation generation = mock(Generation.class);
        ChatGenerationMetadata generationMetadata = mock(ChatGenerationMetadata.class);
        ChatResponseMetadata responseMetadata = mock(ChatResponseMetadata.class);
        Usage usage = mock(Usage.class);
        when(response.getResult()).thenReturn(generation);
        when(generation.getOutput()).thenReturn(new AssistantMessage(text));
        when(generation.getMetadata()).thenReturn(generationMetadata);
        when(generationMetadata.getFinishReason()).thenReturn(finishReason);
        when(response.getMetadata()).thenReturn(responseMetadata);
        when(responseMetadata.getUsage()).thenReturn(usage);
        when(responseMetadata.getModel()).thenReturn("deepseek-flash");
        when(usage.getPromptTokens()).thenReturn(1000);
        when(usage.getCompletionTokens()).thenReturn(completionTokens);
        return response;
    }

    private RoleplayWorkspaceStructuredClient clientWith(ChatClient client,
                                                         StructuredOutputRepairService repair) {
        RoleplayWorkspaceProperties properties = new RoleplayWorkspaceProperties();
        return new RoleplayWorkspaceStructuredClient(mock(LlmModelMapper.class),
                mock(ChatModelFactory.class), repair, properties) {
            @Override
            ChatClient clientFor(String role) {
                return client;
            }
        };
    }

    @Test
    void shouldThrowTruncatedExceptionForLengthFinishWithoutCallingRepair() {
        StructuredOutputRepairService repair = mock(StructuredOutputRepairService.class);
        RoleplayWorkspaceStructuredClient client = clientWith(
                mockClient(response("", "LENGTH", 8192)), repair);

        assertThatThrownBy(() -> client.callAndParse(RoleplayWorkspaceStructuredClient.ROLE_REDUCE,
                "system", "user", RoleplayWorkspaceMapPayload.class, "{}"))
                .isInstanceOf(RoleplayWorkspaceModelOutputException.class)
                .hasMessageContaining("finishReason=LENGTH")
                .satisfies(error -> {
                    RoleplayWorkspaceModelOutputException output =
                            (RoleplayWorkspaceModelOutputException) error;
                    assertThat(output.isTruncated()).isTrue();
                    assertThat(output.getCompletionTokens()).isEqualTo(8192);
                    assertThat(output.getFinishReason()).isEqualTo("LENGTH");
                });
    }

    @Test
    void shouldParseRepairedJsonWithSameClient() {
        StructuredOutputRepairService repair = mock(StructuredOutputRepairService.class);
        ChatClient chatClient = mockClient(response("{}", "STOP", 100));
        RoleplayWorkspaceMapPayload payload = new RoleplayWorkspaceMapPayload(
                "摘要", java.util.List.of(), java.util.List.of(), java.util.List.of(),
                java.util.List.of(), java.util.List.of(), java.util.List.of());
        when(repair.parseOrRepair(eq("{}"), eq(RoleplayWorkspaceMapPayload.class), anyString(), eq(chatClient)))
                .thenReturn(payload);
        RoleplayWorkspaceStructuredClient client = clientWith(chatClient, repair);

        RoleplayWorkspaceMapPayload result = client.callAndParse(
                RoleplayWorkspaceStructuredClient.ROLE_MAP, "system", "user",
                RoleplayWorkspaceMapPayload.class, "{}");

        assertThat(result.summary()).isEqualTo("摘要");
    }
}
