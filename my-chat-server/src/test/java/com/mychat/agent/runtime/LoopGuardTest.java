package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** LoopGuard 两条规则的纯函数测试。 */
class LoopGuardTest {

    private final LoopGuard guard = new LoopGuard();

    /** 相同动作 + 相同指令命中重复动作。 */
    @Test
    void shouldDetectRepeatedActionAndInstruction() {
        AgentDecision decision = AgentDecision.action("read", "same", Map.of());

        LoopGuard.Detection detection = guard.detect(
                decision, List.of(AgentDecision.action("read", "same", Map.of())), List.of());

        assertThat(detection.hit()).isTrue();
        assertThat(detection.rule()).isEqualTo(LoopGuard.Rule.REPEAT_ACTION);
        assertThat(detection.message()).contains("重复动作");
    }

    /** 连续两步观察完全相同命中无新增信息。 */
    @Test
    void shouldDetectNoNewObservation() {
        AgentStepResult first = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "same", null, Map.of());
        AgentStepResult second = new AgentStepResult(
                2, "read", AgentStepResult.Status.SUCCEEDED, "same", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("write", "next", Map.of()), List.of(), List.of(first, second));

        assertThat(detection.hit()).isTrue();
        assertThat(detection.rule()).isEqualTo(LoopGuard.Rule.NO_NEW_OBSERVATION);
        assertThat(detection.message()).contains("新增信息");
    }

    /** 连续三次同动作成功命中硬空转，避免滑到步预算耗尽。 */
    @Test
    void shouldDetectThreeSuccessfulSameActions() {
        AgentStepResult first = new AgentStepResult(
                1, "paper_warehouse_analyze", AgentStepResult.Status.SUCCEEDED, "a", null, Map.of());
        AgentStepResult second = new AgentStepResult(
                2, "paper_warehouse_analyze", AgentStepResult.Status.SUCCEEDED, "b", null, Map.of());
        AgentStepResult third = new AgentStepResult(
                3, "paper_warehouse_analyze", AgentStepResult.Status.SUCCEEDED, "c", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("paper_warehouse_analyze", "again", Map.of()),
                List.of(), List.of(first, second, third));

        assertThat(detection.hit()).isTrue();
        assertThat(detection.rule()).isEqualTo(LoopGuard.Rule.REPEAT_ACTION);
    }

    /** 正常推进时不应误判。 */
    @Test
    void shouldNotTriggerOnProgress() {
        AgentStepResult first = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "a", null, Map.of());
        AgentStepResult second = new AgentStepResult(
                2, "read", AgentStepResult.Status.SUCCEEDED, "b", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("read", "next", Map.of()),
                List.of(AgentDecision.action("read", "first", Map.of())),
                List.of(first, second));

        assertThat(detection.hit()).isFalse();
        assertThat(detection.rule()).isNull();
    }
}
