package com.mychat.agent.persistence;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentApprovalMapper;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** AgentRunRepository 把 token 元数据落库的行为。 */
class AgentRunRepositoryTokenPersistTest {

    /** 步骤的 prompt/completion token 应写入 agent_run_step。 */
    @Test
    void shouldPersistStepTokensFromMetadata() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        when(stepMapper.selectById(anyString())).thenReturn(null);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new com.mychat.config.AgentApprovalProperties());
        AgentStepResult result = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "obs", null,
                Map.of("promptTokens", 120, "completionTokens", 30, "tokenUsage", 150));

        repository.completeStep(request(), result, List.of(result), 7L);

        ArgumentCaptor<AgentRunStep> captor = ArgumentCaptor.forClass(AgentRunStep.class);
        verify(stepMapper).updateById(captor.capture());
        assertThat(captor.getValue().getInputTokens()).isEqualTo(120L);
        assertThat(captor.getValue().getOutputTokens()).isEqualTo(30L);
        verify(runMapper).advanceCheckpoint(anyString(), anyInt(), anyInt(), any(), any());
    }

    /** 运行的 input/output/total/model 应写入 agent_run。 */
    @Test
    void shouldPersistRunTotalsOnCompleteRun() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new com.mychat.config.AgentApprovalProperties());
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "ok", List.of(), null,
                Map.of("promptTokens", 100, "completionTokens", 20,
                        "tokenUsage", 120, "modelName", "deepseek-flash"));

        repository.completeRun("run-1", result);

        ArgumentCaptor<AgentRun> captor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper).updateById(captor.capture());
        assertThat(captor.getValue().getInputTokens()).isEqualTo(100L);
        assertThat(captor.getValue().getOutputTokens()).isEqualTo(20L);
        assertThat(captor.getValue().getTotalTokens()).isEqualTo(120L);
        assertThat(captor.getValue().getModelName()).isEqualTo("deepseek-flash");
        assertThat(captor.getValue().getFailureCode()).isNull();
        assertThat(captor.getValue().getDegraded()).isFalse();
    }

    /** 非成功运行应把契约失败码与降级标记写入 agent_run。 */
    @Test
    void shouldPersistFailureCodeAndDegradedOnFailedRun() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new com.mychat.config.AgentApprovalProperties());
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.PAUSED, "", List.of(), "重复动作",
                Map.of("failureCode", "GUARD_PAUSED", "degraded", true));

        repository.completeRun("run-1", result);

        ArgumentCaptor<AgentRun> captor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper).updateById(captor.capture());
        assertThat(captor.getValue().getFailureCode()).isEqualTo("GUARD_PAUSED");
        assertThat(captor.getValue().getDegraded()).isTrue();
    }

    /** 主链路降级交付后补写 degraded 与用户可见摘要。 */
    @Test
    void shouldMarkDegradedWithVisibleOutput() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new com.mychat.config.AgentApprovalProperties());

        repository.markDegraded("run-1", "[未完成] 测试");

        ArgumentCaptor<AgentRun> captor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper).updateById(captor.capture());
        assertThat(captor.getValue().getDegraded()).isTrue();
        assertThat(captor.getValue().getOutputSummary()).isEqualTo("[未完成] 测试");
    }

    /** 创建最小运行请求。 */
    private AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT,
                "conversation", null, null, null, null, Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }
}
