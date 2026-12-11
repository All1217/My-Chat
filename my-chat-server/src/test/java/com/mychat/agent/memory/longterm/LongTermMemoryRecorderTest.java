package com.mychat.agent.memory.longterm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Run 结束写长期记忆：表现分 + 场景状态；异常不影响主链路。 */
class LongTermMemoryRecorderTest {

    private final LongTermMemoryService service = mock(LongTermMemoryService.class);
    private final LongTermMemoryRecorder recorder =
            new LongTermMemoryRecorder(service, new ObjectMapper());

    /** 成功 Run 记 1 分并写场景状态。 */
    @Test
    void shouldRecordPerformanceAndStateOnSuccess() throws Exception {
        AgentRunResult result = new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "ok",
                List.of(new AgentStepResult(1, "search", AgentStepResult.Status.SUCCEEDED,
                        "obs", null, Map.of("toolCalls", 1))),
                null, Map.of("failureCode", "DECISION_FINISH", "tokenUsage", 120));

        recorder.onRunCompleted(request(), result);

        ArgumentCaptor<String> metrics = ArgumentCaptor.forClass(String.class);
        verify(service).recordPerformance(eq("default"), eq("MAIN_CHAT"), eq("run-1"),
                eq(BigDecimal.valueOf(1.0)), metrics.capture());
        assertThat(metrics.getValue()).contains("SUCCEEDED").contains("120");
        verify(service).upsertState(eq("default"), eq("MAIN_CHAT"), anyString());
    }

    /** 失败 Run 记 0 分。 */
    @Test
    void shouldRecordZeroOnFailure() {
        AgentRunResult result = new AgentRunResult(AgentRunResult.Status.FAILED, "",
                List.of(), "boom", Map.of("failureCode", "DECISION_ERROR"));

        recorder.onRunCompleted(request(), result);

        verify(service).recordPerformance(anyString(), anyString(), anyString(),
                eq(BigDecimal.valueOf(0.0)), anyString());
    }

    /** 写库异常只 WARN，不抛出。 */
    @Test
    void shouldFailOpenWhenServiceThrows() {
        doThrow(new IllegalStateException("db down")).when(service)
                .recordPerformance(anyString(), anyString(), anyString(), any(), anyString());

        recorder.onRunCompleted(request(), new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "ok", List.of(), null,
                Map.of("failureCode", "DECISION_FINISH")));
        // 不抛异常即通过
    }

    /** 构造请求。 */
    private static AgentRunRequest request() {
        return new AgentRunRequest("goal", new AgentRunContext("run-1",
                AgentScenarioId.MAIN_CHAT, "conv", null, null, null, null, Map.of()), Map.of());
    }
}
