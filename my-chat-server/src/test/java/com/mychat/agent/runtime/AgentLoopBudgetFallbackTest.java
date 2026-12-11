package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 预算耗尽时的兜底答复：不能只回「[未完成]」。 */
class AgentLoopBudgetFallbackTest {

    /** 取最实质的搜索观察，跳过回读类动作。 */
    @Test
    void shouldPickSubstantiveObservation() {
        AgentStepResult search = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "一、结论要点\n找到 A/B 两个项目", null, Map.of());
        AgentStepResult recall = new AgentStepResult(2, "read_artifact",
                AgentStepResult.Status.SUCCEEDED, "【证据 x｜共 100 字｜已返回全文】", null, Map.of());

        String answer = AgentLoop.bestObservation(List.of(search, recall));

        assertThat(answer).contains("结论要点").doesNotContain("【证据");
    }

    /** 跳过失败步骤；全为空时返回空串（由降级渲染兜底）。 */
    @Test
    void shouldIgnoreFailedSteps() {
        AgentStepResult failed = new AgentStepResult(1, "search",
                AgentStepResult.Status.FAILED, "超长失败输出", null, Map.of());
        assertThat(AgentLoop.bestObservation(List.of(failed))).isEmpty();
        assertThat(AgentLoop.bestObservation(List.of())).isEmpty();
    }

    /** 过长观察截断到 4000 字以内。 */
    @Test
    void shouldCapFallbackLength() {
        AgentStepResult huge = new AgentStepResult(1, "search",
                AgentStepResult.Status.SUCCEEDED, "x".repeat(10_000), null, Map.of());
        assertThat(AgentLoop.bestObservation(List.of(huge)).length()).isLessThanOrEqualTo(4_001);
    }
}
