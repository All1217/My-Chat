package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.artifact.ArtifactStore;
import com.mychat.agent.runtime.AgentDecision;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 证据读取动作：参数解析、header + 正文、未命中失败观察。 */
class ReadArtifactActionHandlerTest {

    private final ArtifactStore store = mock(ArtifactStore.class);
    private final ReadArtifactActionHandler handler = new ReadArtifactActionHandler(store);
    private final AgentRunRequest request = new AgentRunRequest("goal",
            new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                    null, null, null, null, Map.of()), Map.of());

    /** 正常返回 header + 空行 + 正文。 */
    @Test
    void shouldReturnHeaderAndContent() {
        when(store.read("a1", 0, ArtifactStore.DEFAULT_LIMIT_CHARS)).thenReturn(
                new ArtifactStore.Slice(true, "证据正文", 0, 4, 4, false,
                        "【证据 a1｜共 4 字｜已返回全文】"));

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("read_artifact", "读证据", Map.of("id", "a1")), 2);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation())
                .isEqualTo("【证据 a1｜共 4 字｜已返回全文】\n\n证据正文");
        assertThat(result.metadata())
                .containsEntry("artifactId", "a1")
                .containsEntry("artifactFound", true)
                .containsEntry("artifactTotal", 4);
    }

    /** offset/limit 支持字符串参数并原样传给存储层。 */
    @Test
    void shouldParseOffsetAndLimit() {
        when(store.read("a2", 100, 500)).thenReturn(
                new ArtifactStore.Slice(true, "下一页", 100, 103, 600, false,
                        "【证据 a2｜字符 100-103 / 共 600｜本次已返回末段】"));

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("read_artifact", "翻页",
                        Map.of("id", "a2", "offset", "100", "limit", "500")), 3);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation()).startsWith("【证据 a2｜字符 100-103");
        verify(store).read("a2", 100, 500);
    }

    /** 缺少 id 时失败观察，不触碰存储层。 */
    @Test
    void shouldFailWhenIdMissing() {
        AgentStepResult result = handler.handle(request,
                AgentDecision.action("read_artifact", "读一下", Map.of()), 1);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("id");
        verifyNoInteractions(store);
    }

    /** 存储层未命中时返回失败观察，observation/error 都带 header 原因。 */
    @Test
    void shouldFailWhenArtifactNotFound() {
        when(store.read("missing", 0, ArtifactStore.DEFAULT_LIMIT_CHARS)).thenReturn(
                new ArtifactStore.Slice(false, "", 0, 0, 0, false,
                        "【证据 missing｜未找到该证据】"));

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("read_artifact", "读证据", Map.of("id", "missing")), 1);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("未找到该证据");
        assertThat(result.errorMessage()).contains("未找到该证据");
        assertThat(result.metadata()).containsEntry("artifactFound", false);
    }

    /** 动作声明与要求一致：id/只读/artifact 输出。 */
    @Test
    void shouldDeclareReadOnlyArtifactAction() {
        assertThat(handler.action().id()).isEqualTo("read_artifact");
        assertThat(handler.action().outputType()).isEqualTo("artifact");
        assertThat(handler.action().sideEffectLevel())
                .isEqualTo(com.mychat.agent.api.AgentAction.SideEffectLevel.READ_ONLY);
    }

    /** 工作集句柄 art:sN 解析到对应步骤的证据 id 后读取。 */
    @Test
    void shouldResolveArtHandleToArtifactId() {
        when(store.findIdByRunStep("run-1", 3)).thenReturn("uuid-3");
        when(store.read("uuid-3", 0, ArtifactStore.DEFAULT_LIMIT_CHARS)).thenReturn(
                new ArtifactStore.Slice(true, "正文", 0, 2, 2, false,
                        "【证据 uuid-3｜共 2 字｜已返回全文】"));

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("read_artifact", "读证据", Map.of("id", "art:s3")), 2);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        verify(store).findIdByRunStep("run-1", 3);
        verify(store).read("uuid-3", 0, ArtifactStore.DEFAULT_LIMIT_CHARS);
    }

    /** art:sN 对应步骤没有入库证据时，给出明确失败而不是 NPE。 */
    @Test
    void shouldFailWhenArtHandleUnresolved() {
        when(store.findIdByRunStep("run-1", 9)).thenReturn(null);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("read_artifact", "读证据", Map.of("id", "art:s9")), 2);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("未找到 art:s9");
    }
}
