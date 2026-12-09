package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentRunStepMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 回读动作：句柄可解析、命中返回完整观察、缺失失败但不抛。 */
class RecallActionHandlerTest {

    private final AgentRunStepMapper mapper = mock(AgentRunStepMapper.class);
    private final RecallActionHandler handler = new RecallActionHandler(mapper);
    private final AgentRunRequest request = new AgentRunRequest("goal",
            new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                    null, null, null, null, Map.of()), Map.of());

    /** 命中 step 后返回完整正文。 */
    @Test
    void shouldRecallStepOutput() {
        AgentRunStep step = new AgentRunStep();
        step.setCheckpointIndex(3);
        step.setOutputSummary("完整观察正文");
        when(mapper.selectOne(any())).thenReturn(step);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s3#batch", Map.of()), 4);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation()).isEqualTo("完整观察正文");
        assertThat(result.metadata().get("recallHandle")).isEqualTo("art:s3#batch");
    }

    /** 句柄无法解析时返回失败观察，不抛异常。 */
    @Test
    void shouldFailOnMissingHandle() {
        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读一下", Map.of()), 4);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("handle");
    }

    /** 步骤不存在时失败。 */
    @Test
    void shouldFailWhenStepMissing() {
        when(mapper.selectOne(any())).thenReturn(null);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s9", Map.of()), 4);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("未找到");
    }
}
