package com.mychat.agent.artifact;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** 证据入库：只读元动作不入库，避免检索结果自我命中。 */
class AgentArtifactRecorderTest {

    private final ArtifactStore store = mock(ArtifactStore.class);
    private final AgentArtifactRecorder recorder = new AgentArtifactRecorder(store);
    private final AgentRunRequest request = new AgentRunRequest("goal",
            new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                    null, null, null, null, Map.of()), Map.of());

    /** search_evidence/recall/read_artifact 的观察不写证据库。 */
    @Test
    void shouldSkipMetaActions() {
        for (String action : new String[]{"search_evidence", "recall", "read_artifact"}) {
            recorder.onStepCompleted(request, new AgentStepResult(1, action,
                    AgentStepResult.Status.SUCCEEDED, "【证据检索｜无命中】", null, Map.of()));
        }
        verifyNoInteractions(store);
    }

    /** 普通动作观察照常入库。 */
    @Test
    void shouldSaveNormalObservation() {
        recorder.onStepCompleted(request, new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "搜索结果正文", null, Map.of()));

        verify(store).save(eq("run-1"), eq(1), eq("search"), eq("搜索结果正文"), anyMap());
    }
}
