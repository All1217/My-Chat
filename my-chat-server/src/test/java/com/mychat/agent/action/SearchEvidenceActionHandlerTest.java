package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.artifact.ArtifactStore;
import com.mychat.agent.runtime.AgentDecision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 证据检索动作：命中列表、无命中提示、缺关键词失败、默认 limit。 */
class SearchEvidenceActionHandlerTest {

    private final ArtifactStore store = mock(ArtifactStore.class);
    private final SearchEvidenceActionHandler handler = new SearchEvidenceActionHandler(store);
    private final AgentRunRequest request = new AgentRunRequest("goal",
            new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                    null, null, null, null, Map.of()), Map.of());

    /** 命中返回 id/snippet/tokens 列表与总数。 */
    @Test
    void shouldReturnHitList() {
        when(store.search("run-1", "关键词", 5)).thenReturn(List.of(
                new ArtifactStore.Hit("a1", "片段一", 10),
                new ArtifactStore.Hit("a2", "片段二", 20)));

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("search_evidence", "检索", Map.of("query", "关键词")), 2);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation())
                .startsWith("【证据检索 \"关键词\"｜命中 2 条】")
                .contains("id=a1｜tokens=10｜片段一")
                .contains("id=a2｜tokens=20｜片段二")
                .contains("read_artifact");
        assertThat(result.metadata())
                .containsEntry("searchQuery", "关键词")
                .containsEntry("searchHitCount", 2);
    }

    /** 无命中时明确提示，而不是静默空串。 */
    @Test
    void shouldReportNoHit() {
        when(store.search("run-1", "不存在", 5)).thenReturn(List.of());

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("search_evidence", "检索", Map.of("query", "不存在")), 2);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation()).contains("无命中").contains("不存在")
                .contains("不要用同一关键词重复检索");
    }

    /** 缺关键词时失败观察，不触碰存储层。 */
    @Test
    void shouldFailWhenQueryMissing() {
        AgentStepResult result = handler.handle(request,
                AgentDecision.action("search_evidence", "检索", Map.of()), 1);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("query");
        verifyNoInteractions(store);
    }

    /** limit 参数透传；未给时默认 5。 */
    @Test
    void shouldParseLimitWithDefault() {
        when(store.search("run-1", "关键词", 3)).thenReturn(List.of());

        handler.handle(request, AgentDecision.action("search_evidence", "检索",
                Map.of("query", "关键词", "limit", "3")), 2);

        verify(store).search("run-1", "关键词", 3);
    }

    /** 动作声明与要求一致：id/只读/artifact 输出。 */
    @Test
    void shouldDeclareReadOnlyArtifactAction() {
        assertThat(handler.action().id()).isEqualTo("search_evidence");
        assertThat(handler.action().outputType()).isEqualTo("artifact");
        assertThat(handler.action().sideEffectLevel())
                .isEqualTo(com.mychat.agent.api.AgentAction.SideEffectLevel.READ_ONLY);
    }
}
