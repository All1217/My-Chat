package com.mychat.service.agent.pipeline.stage;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.trace.AgentRuntimeMetricsListener;
import com.mychat.service.agent.DegradedAnswerRenderer;
import com.mychat.service.agent.MainChatRuntimeService;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 主聊天正式 Runtime 编排阶段测试。 */
class OrchestrateStageTest {

    /** Runtime 成功结果会写入回合上下文。 */
    @Test
    void storesMainChatRuntimeResult() {
        MainChatRuntimeService runtime = mock(MainChatRuntimeService.class);
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "new", List.of(), null, Map.of());
        ChatTurnContext turn = turn();
        when(runtime.run(turn)).thenReturn(result);

        new OrchestrateStage(runtime).execute(turn).block();

        assertSame(result, turn.getAgentRunResult());
    }

    /** 可降级失败不再抛错，而是写入带 [未完成] 前缀的答复。 */
    @Test
    void deliversDegradedAnswerForDegradableFailure() {
        MainChatRuntimeService runtime = mock(MainChatRuntimeService.class);
        AgentStepResult step = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "观察内容", null, Map.of());
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.PAUSED, "", List.of(step), "重复动作",
                Map.of("failureCode", "GUARD_PAUSED", "runId", "run-1"));
        ChatTurnContext turn = turn();
        when(runtime.run(turn)).thenReturn(result);

        new OrchestrateStage(runtime).execute(turn).block();

        assertThat(turn.getAgentRunResult().output())
                .startsWith("[未完成]")
                .contains("观察内容")
                .contains("run-1");
        assertThat(turn.getAgentRunResult().metrics()).containsEntry("degraded", true);
        assertThat(turn.getAgentRunResult().status()).isEqualTo(AgentRunResult.Status.PAUSED);
    }

    /** 降级交付后应补记指标（Runtime 落库时还看不到 degraded）。 */
    @Test
    void recordsDegradedMetricAfterDelivery() {
        MainChatRuntimeService runtime = mock(MainChatRuntimeService.class);
        AgentRuntimeMetricsListener metrics = mock(AgentRuntimeMetricsListener.class);
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.PAUSED, "", List.of(), "重复动作",
                Map.of("failureCode", "GUARD_PAUSED", "runId", "run-1", "scenario", "MAIN_CHAT"));
        ChatTurnContext turn = turn();
        when(runtime.run(turn)).thenReturn(result);

        new OrchestrateStage(runtime, new DegradedAnswerRenderer(), null, metrics)
                .execute(turn).block();

        verify(metrics).recordDegraded("MAIN_CHAT", "GUARD_PAUSED");
    }

    /** 审批等待不可降级，仍按原行为报错。 */
    @Test
    void stillFailsForApprovalWait() {
        MainChatRuntimeService runtime = mock(MainChatRuntimeService.class);
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.WAITING_APPROVAL, "", List.of(), "等待批准",
                Map.of("failureCode", "APPROVAL_WAIT", "runId", "run-2"));
        ChatTurnContext turn = turn();
        when(runtime.run(turn)).thenReturn(result);

        assertThatThrownBy(() -> new OrchestrateStage(runtime).execute(turn).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WAITING_APPROVAL");
    }

    /** 创建主聊天回合。 */
    private ChatTurnContext turn() {
        return ChatTurnContext.open(
                "goal", "goal", "goal", "chat-1", null, false, null);
    }
}
