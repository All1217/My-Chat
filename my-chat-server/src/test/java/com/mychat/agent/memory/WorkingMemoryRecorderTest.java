package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.config.AgentMemoryProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 监听器写时治理：目标/意图/观察各写一次，异常不外溢。 */
class WorkingMemoryRecorderTest {

    private final WorkingMemoryStore store = mock(WorkingMemoryStore.class);
    private final WorkingMemoryRecorder recorder =
            new WorkingMemoryRecorder(store, new ObservationGovernor());

    /** Run 开始记录目标。 */
    @Test
    void shouldRecordGoal() {
        recorder.onRunStarted(request("run-1"), profile());

        verify(store).recordGoal("run-1", "目标");
    }

    /** Step 开始记录意图。 */
    @Test
    void shouldRecordPlan() {
        AgentDecision decision = new AgentDecision("general", "查资料", Map.of(),
                false, "", "缺少数据");

        recorder.onStepStarted(request("run-1"), decision, 2);

        verify(store).recordPlan("run-1", 2, "查资料", "缺少数据");
    }

    /** Step 完成治理并写入。 */
    @Test
    void shouldRecordDigest() {
        when(store.load("run-1")).thenReturn(new RunWorkingMemory("run-1"));
        AgentStepResult step = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "观察", null, Map.of());

        recorder.onStepCompleted(request("run-1"), step);

        verify(store).record(eq("run-1"), same(step), any(ObservationDigest.class));
    }

    /** 存储抛异常时监听器不得影响 Run。 */
    @Test
    void shouldFailOpenWhenStoreThrows() {
        doThrow(new IllegalStateException("db down")).when(store).load(any());
        AgentStepResult step = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "观察", null, Map.of());

        recorder.onStepCompleted(request("run-1"), step);

        verify(store).load("run-1");
    }

    /** legacy 默认关闭记账，避免默认配置新增 DB 写放大。 */
    @Test
    void shouldSkipLegacyWhenDisabled() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("legacy");
        WorkingMemoryRecorder disabled =
                new WorkingMemoryRecorder(store, new ObservationGovernor(), properties);

        disabled.onRunStarted(request("run-1"), profile());

        org.mockito.Mockito.verifyNoInteractions(store);
    }

    /** working-set 模式必须记账。 */
    @Test
    void shouldRecordWhenWorkingSet() {
        AgentMemoryProperties properties = new AgentMemoryProperties();
        properties.setMode("working-set");
        WorkingMemoryRecorder enabled =
                new WorkingMemoryRecorder(store, new ObservationGovernor(), properties);

        enabled.onRunStarted(request("run-1"), profile());

        verify(store).recordGoal("run-1", "目标");
    }

    /** 构造请求。 */
    private static AgentRunRequest request(String runId) {
        AgentRunContext context = new AgentRunContext(runId, AgentScenarioId.PAPER_RESEARCH,
                "conv", null, null, null, null, Map.of());
        return new AgentRunRequest("目标", context, Map.of());
    }

    /** 构造 Profile。 */
    private static AgentScenarioProfile profile() {
        return AgentScenarioProfile.builder(AgentScenarioId.PAPER_RESEARCH)
                .allowedActions(java.util.Set.of("general"))
                .build();
    }
}
