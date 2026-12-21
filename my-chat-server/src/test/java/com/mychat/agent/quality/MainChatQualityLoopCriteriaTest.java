package com.mychat.agent.quality;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 主聊天质量环默认 rubric：UI 未传 criteria 时由服务端默认值补齐，避免质量环空转。 */
class MainChatQualityLoopCriteriaTest {

    /** 默认 rubric 非空且写盘任务可触发质量环（修复 UI 链路 criteria 为空导致质量环永不运行）。 */
    @Test
    void shouldTriggerQualityLoopWithDefaultRubric() {
        MainChatQualityPolicy policy = new MainChatQualityPolicy();

        MainChatQualityPolicy.Decision withDefault = policy.decide(turn(
                MainChatQualityPolicy.DEFAULT_RUBRIC));
        MainChatQualityPolicy.Decision withBlank = policy.decide(turn(null));

        assertThat(MainChatQualityPolicy.DEFAULT_RUBRIC).isNotBlank().contains("交付物");
        assertThat(withDefault.run()).isTrue();
        assertThat(withDefault.maxIterations()).isEqualTo(2);
        assertThat(withDefault.rubric()).isEqualTo(MainChatQualityPolicy.DEFAULT_RUBRIC);
        assertThat(withBlank.run()).isFalse();
    }

    /** 构造写盘成功回合。 */
    private static ChatTurnContext turn(String criteria) {
        ChatTurnContext turn = ChatTurnContext.open("编写 README.md", "编写 README.md",
                "编写 README.md", "chat-1", null, true, criteria);
        List<AgentStepResult> steps = List.of(new AgentStepResult(1, "file",
                AgentStepResult.Status.SUCCEEDED, "written", null, Map.of()));
        turn.setAgentRunResult(new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "done",
                steps, null, Map.of("elapsedMs", 100L)));
        return turn;
    }
}
